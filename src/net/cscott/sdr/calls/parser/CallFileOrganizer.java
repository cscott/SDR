package net.cscott.sdr.calls.parser;

import static net.cscott.sdr.calls.parser.CallFileLexer.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.antlr.runtime.CommonToken;
import org.antlr.runtime.RecognitionException;
import org.antlr.runtime.tree.Tree;

import net.cscott.jdoctest.Doctests;

/**
 * Reorganizes the call definition files: decides which file each
 * definition belongs in, puts the definitions in a standard order, and
 * writes the files with {@link CallFilePrinter}.
 * <p>
 * Each program file except <code>basic.calls</code> has a manifest
 * (<code>mainstream.list</code>, ...) which transcribes its call list; see
 * the comments at the top of a manifest for its syntax.  A public
 * definition (one with a spoken form) belongs to the manifest heading
 * which names it, and so to that manifest's program file.  Public
 * definitions on no list stay in the file they are in.
 * <p>
 * An internal definition (a helper) is owned by the public definitions
 * which use it, directly or through other helpers.  A helper with one
 * owner follows its owner; one whose owners are all under one list item
 * goes at the end of that item; one whose owners are all in one program
 * goes at the end of that program's file; and the rest (including helpers
 * used by calls on no list) go in <code>basic.calls</code>, which has no
 * list of its own.  Within each group, a definition comes before the
 * helpers it uses, which are otherwise in the order they are first used.
 * Helpers used by no public definition stay in their file, at the end.
 * <p>
 * Each list item gets a generated header comment, which starts with
 * "<code>/* ==</code>"; such comments are regenerated on every run.
 * Legacy item headers (<code>// callerlab #N: ...</code> lines, the
 * <code>/* ... *&#47;</code> separators, and block comments listing only
 * manifest headings) are dropped.  All other comments travel with the
 * definition they are attached to.
 *
 * @doc.test A helper used by one call follows it, in order of use; a call
 *  on no list goes at the end of its file; a helper used by a call on no
 *  list goes in basic.calls:
 *  js> files = new java.util.LinkedHashMap(); lists = new java.util.LinkedHashMap(); undefined
 *  js> files.put("basic", "program: basic\n"+
 *    >   "def: _shared helper\n"+
 *    >   "  prim: 0, 1, none\n"); undefined
 *  js> files.put("mainstream", "program: mainstream\n"+
 *    >   "// callerlab #1: ZOOM\n"+
 *    >   "def: _foo part 2\n"+
 *    >   "  prim: 0, 1, none\n"+
 *    >   "def: zoom // Zoom!\n"+
 *    >   "  call: _zoom helper\n"+
 *    >   "def: _zoom helper\n"+
 *    >   "  call: _shared helper\n"+
 *    >   "def: foo\n"+
 *    >   "  call: _foo part 1, _foo part 2\n"+
 *    >   "def: _foo part 1\n"+
 *    >   "  call: _shared helper\n"+
 *    >   "def: bar\n"+
 *    >   "  call: _shared helper\n"+
 *    >   "def: _unused\n"+
 *    >   "  prim: 0, 0, none\n"); undefined
 *  js> lists.put("mainstream", java.util.Arrays.asList(
 *    >   "1. Foo", "2. Zoom / Zoom Twice", "    a. Double Zoom")); undefined
 *  js> out = new CallFileOrganizer(files, lists).organize(); undefined
 *  js> function show(s) { // mark blank lines; write the comment end as "* /"
 *    >   print(String(s).replace(/^$/mg, '(blank)').replace(/\*\//g, '* /'))
 *    > }
 *  js> show(out.get("mainstream"))
 *  program: mainstream
 *  (blank)
 *  (blank)
 *  /* == 1. Foo == * /
 *  def: foo
 *    call: _foo part 1, _foo part 2
 *  (blank)
 *  def: _foo part 1
 *    call: _shared helper
 *  (blank)
 *  def: _foo part 2
 *    prim: 0, 1, none
 *  (blank)
 *  (blank)
 *  /* == 2. Zoom / Zoom Twice ==
 *   *    a. Double Zoom
 *   * /
 *  def: zoom // Zoom!
 *    call: _zoom helper
 *  (blank)
 *  def: _zoom helper
 *    call: _shared helper
 *  (blank)
 *  (blank)
 *  /* == Calls which aren't on the mainstream list == * /
 *  def: bar
 *    call: _shared helper
 *  (blank)
 *  (blank)
 *  /* == Helpers which aren't used by any call in the call files == * /
 *  def: _unused
 *    prim: 0, 0, none
 *  (blank)
 *  js> show(out.get("basic"))
 *  program: basic
 *  (blank)
 *  (blank)
 *  /* == Helpers used in several programs, or by calls on no list == * /
 *  def: _shared helper
 *    prim: 0, 1, none
 *  (blank)
 */
@Doctests
public class CallFileOrganizer {
    /** The program files, in program order. */
    public static final List<String> PROGRAMS = List.of(
        "basic", "mainstream", "plus", "a1", "a2", "c1", "c2", "c3a", "c3b",
        "c4");
    /** The program file for shared helpers and for calls on no list. */
    public static final String SHARED = "basic";
    /** Generated comments start with this. */
    public static final String GENERATED = "/* ==";

    // ---------------------------------------------------------------
    // Manifests

    /** A heading in a manifest: a list item or a sub-item. */
    static final class Heading {
        final String program, text, section;
        final int item;          // index of the list item in its manifest
        final boolean sub;       // true for a sub-item
        final List<String> explicit = new ArrayList<>();
        final List<String> defaults;
        Heading(String program, int item, boolean sub, String text,
                String section) {
            this.program = program; this.item = item; this.sub = sub;
            this.text = text; this.section = section;
            this.defaults = defaultNames(text);
        }
        String key() { return program + "#" + item; }
    }

    /** The default definition names for a heading: ignore numbering,
     *  parenthesized text, and a trailing "Family", "Concept" or
     *  "Formation / Concept"; split at " / "; and compare
     *  case-insensitively, reading "&amp;" as "and".  Headings containing
     *  "&lt;" or "|" have no default names. */
    static List<String> defaultNames(String heading) {
        String h = heading.trim().replaceFirst("^([0-9]+|[a-z])\\.\\s+", "");
        if (h.contains("<") || h.contains("|")) return List.of();
        h = h.replaceAll("\\s*\\([^)]*\\)\\s*", " ");
        h = h.replaceAll("^[ ,.:]+|[ ,.:]+$", "");
        h = h.replaceAll("(?i)\\s+(family|concept|formation\\s*/\\s*concept)$",
                         "");
        List<String> result = new ArrayList<>();
        for (String a : h.split("\\s+/\\s+")) {
            String n = String.join(" ",
                a.toLowerCase().replace("&", "and").trim().split("\\s+"));
            if (!n.isEmpty()) result.add(n);
        }
        return result;
    }

    /** Read a manifest. */
    static List<Heading> readManifest(String program, List<String> lines) {
        List<Heading> result = new ArrayList<>();
        Heading current = null;
        String section = null;
        int item = -1;
        for (String line : lines) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.startsWith("[")) { section = t; continue; }
            if (t.startsWith("= ")) {
                if (current == null)
                    throw new IllegalArgumentException(
                        program + ".list: \"" + t + "\" before any heading");
                String name = t.substring(2);
                int hash = name.indexOf('#');
                if (hash >= 0) name = name.substring(0, hash);
                current.explicit.add(name.trim());
                continue;
            }
            boolean sub = Character.isWhitespace(line.charAt(0));
            if (!sub) item++;
            if (item < 0)
                throw new IllegalArgumentException(
                    program + ".list: sub-item before any item: " + t);
            current = new Heading(program, item, sub, t, section);
            result.add(current);
        }
        return result;
    }

    // ---------------------------------------------------------------
    // Definitions and the call graph

    static final class Def {
        final String name, file;
        final int index;
        final Tree node;
        final boolean isPublic;
        final List<String> refs = new ArrayList<>();
        Heading heading;                 // for a listed public def
        final Set<Def> owners = new LinkedHashSet<>();
        Def(String name, String file, int index, Tree node, boolean isPublic) {
            this.name = name; this.file = file; this.index = index;
            this.node = node; this.isPublic = isPublic;
        }
        @Override public String toString() { return name; }
    }

    static String words(Tree item) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < item.getChildCount(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(item.getChild(i).getText());
        }
        return sb.toString();
    }
    private static boolean hasSpoken(Tree def) {
        for (int i = 0; i < def.getChildCount(); i++)
            if (def.getChild(i).getType() == SPOKEN) return true;
        return false;
    }
    private static void collectRefs(Tree t, Collection<String> refs) {
        if (t.getType() == EXPR && t.getChildCount() > 0 &&
            t.getChild(0).getType() == ITEM)
            refs.add(words(t.getChild(0)));
        for (int i = 0; i < t.getChildCount(); i++)
            collectRefs(t.getChild(i), refs);
    }

    // ---------------------------------------------------------------
    // State

    private final Map<String, Tree> roots = new LinkedHashMap<>();
    private final Map<String, Tree> programs = new LinkedHashMap<>();
    private final Map<String, Def> defs = new LinkedHashMap<>();
    private final Map<String, List<Heading>> manifests = new LinkedHashMap<>();
    /** Messages for the report. */
    public final List<String> notes = new ArrayList<>();
    /** Comments which were dropped as legacy headers. */
    public final List<Comment> dropped = new ArrayList<>();
    private final Set<String> manifestHeadings = new HashSet<>();

    /** Read the call files and manifests.
     *  @param files the text of each call file, by program name
     *  @param lists the lines of each manifest, by program name */
    public CallFileOrganizer(Map<String, String> files,
                             Map<String, List<String>> lists)
        throws RecognitionException {
        for (String p : PROGRAMS) {
            if (!files.containsKey(p)) continue;
            CallFileParser parser = new CallFileParser(files.get(p));
            Tree root = CommentAttacher.parseCalllist(parser);
            if (parser.getNumberOfSyntaxErrors() != 0)
                throw new IllegalArgumentException(p + ".calls: syntax errors");
            if (root.getChildCount() != 1)
                throw new IllegalArgumentException(
                    p + ".calls: expected exactly one program");
            Tree prog = root.getChild(0);
            if (!prog.getChild(0).getText().equals(p))
                throw new IllegalArgumentException(
                    p + ".calls: program is " + prog.getChild(0).getText());
            roots.put(p, root);
            programs.put(p, prog);
            for (int i = 1; i < prog.getChildCount(); i++) {
                Tree d = prog.getChild(i);
                String name = words(d.getChild(0));
                if (defs.containsKey(name))
                    throw new IllegalArgumentException(
                        "\"" + name + "\" is defined in both " +
                        defs.get(name).file + ".calls and " + p + ".calls");
                Def def = new Def(name, p, i, d,
                                  hasSpoken(d) || !name.startsWith("_"));
                defs.put(name, def);
            }
        }
        for (Def d : defs.values()) {
            Set<String> refs = new LinkedHashSet<>();
            for (int i = 1; i < d.node.getChildCount(); i++)
                collectRefs(d.node.getChild(i), refs);
            for (String r : refs)
                if (defs.containsKey(r) && !r.equals(d.name)) d.refs.add(r);
        }
        for (String p : PROGRAMS) {
            if (!lists.containsKey(p)) continue;
            List<Heading> hs = readManifest(p, lists.get(p));
            manifests.put(p, hs);
            for (Heading h : hs)
                manifestHeadings.add(h.text.replaceFirst("^([0-9]+|[a-z])\\.\\s+", ""));
            for (String l : lists.get(p))
                if (l.trim().startsWith("[")) manifestHeadings.add(
                    l.trim().substring(1, l.trim().length() - 1));
        }
        assign();
        computeOwners();
    }

    /** Assign each public definition to a manifest heading. */
    private void assign() {
        for (List<Heading> hs : manifests.values())
            for (Heading h : hs)
                for (String n : h.explicit) {
                    Def d = defs.get(n);
                    if (d == null) {
                        notes.add(h.program + ".list: \"" + n +
                                  "\" isn't defined in any call file");
                    } else if (d.heading != null) {
                        throw new IllegalArgumentException(
                            "\"" + n + "\" is listed in both " +
                            d.heading.program + ".list and " + h.program + ".list");
                    } else {
                        if (!d.isPublic) notes.add(h.program + ".list: \"" + n +
                            "\" is an internal definition (no spoken form)");
                        d.heading = h;
                    }
                }
        Map<String, Heading> byName = new HashMap<>();
        for (String p : PROGRAMS)
            for (Heading h : manifests.getOrDefault(p, List.of()))
                for (String n : h.defaults) byName.putIfAbsent(n, h);
        for (Def d : defs.values()) {
            if (!d.isPublic || d.heading != null) continue;
            String key = d.name.startsWith("_") ? d.name.substring(1) : d.name;
            d.heading = byName.get(key);
        }
    }

    private void computeOwners() {
        for (Def r : defs.values()) {
            if (!r.isPublic) continue;
            Deque<String> stack = new ArrayDeque<>(r.refs);
            Set<String> seen = new HashSet<>();
            while (!stack.isEmpty()) {
                Def h = defs.get(stack.pop());
                if (h.isPublic || !seen.add(h.name)) continue;
                h.owners.add(r);
                stack.addAll(h.refs);
            }
        }
    }

    /** The program file a public definition belongs in. */
    private String programOf(Def d) {
        return d.heading != null ? d.heading.program : d.file;
    }
    private boolean listed(Def d) { return d.heading != null; }

    // ---------------------------------------------------------------
    // Layout

    /** Where an internal definition goes. */
    private enum Place { WITH_OWNER, ITEM, PROGRAM, SHARED, ORPHAN }
    private Place place(Def h) {
        if (h.owners.isEmpty()) return Place.ORPHAN;
        if (h.owners.size() == 1) return Place.WITH_OWNER;
        Set<String> items = new HashSet<>(), progs = new HashSet<>();
        boolean unlisted = false;
        for (Def o : h.owners) {
            if (!listed(o)) unlisted = true;
            else items.add(o.heading.key());
            progs.add(programOf(o));
        }
        if (unlisted) return Place.SHARED;
        if (items.size() == 1) return Place.ITEM;
        if (progs.size() == 1) return Place.PROGRAM;
        return Place.SHARED;
    }

    /** Order <code>members</code> so that each comes before the members it
     *  uses, otherwise in order of first use in a depth-first walk from
     *  <code>roots</code> (and then from the remaining members, in
     *  alphabetical order). */
    private List<Def> topo(Collection<Def> members, List<Def> roots) {
        Set<Def> set = new LinkedHashSet<>(members);
        Map<Def, Integer> pre = new IdentityHashMap<>();
        List<Def> starts = new ArrayList<>(roots);
        List<Def> alpha = new ArrayList<>(set);
        alpha.sort((a, b) -> a.name.compareTo(b.name));
        starts.addAll(alpha);
        for (Def s : starts) dfs(s, set, pre);
        Map<Def, Integer> indegree = new IdentityHashMap<>();
        for (Def m : set) indegree.put(m, 0);
        for (Def m : set)
            for (String r : m.refs) {
                Def t = defs.get(r);
                if (set.contains(t)) indegree.merge(t, 1, Integer::sum);
            }
        PriorityQueue<Def> ready =
            new PriorityQueue<>((a, b) -> pre.get(a) - pre.get(b));
        for (Def m : set) if (indegree.get(m) == 0) ready.add(m);
        List<Def> result = new ArrayList<>();
        Set<Def> done = new HashSet<>();
        while (result.size() < set.size()) {
            Def next = ready.poll();
            if (next == null) { // a cycle: take the earliest remaining
                for (Def m : set)
                    if (!done.contains(m) &&
                        (next == null || pre.get(m) < pre.get(next))) next = m;
            }
            if (!done.add(next)) continue;
            result.add(next);
            for (String r : next.refs) {
                Def t = defs.get(r);
                if (set.contains(t) && !done.contains(t) &&
                    indegree.merge(t, -1, Integer::sum) == 0) ready.add(t);
            }
        }
        return result;
    }
    private void dfs(Def d, Set<Def> members, Map<Def, Integer> pre) {
        if (members.contains(d)) {
            if (pre.containsKey(d)) return;
            pre.put(d, pre.size());
        }
        for (String r : d.refs) {
            Def t = defs.get(r);
            if (members.contains(t) && !pre.containsKey(t)) dfs(t, members, pre);
        }
    }

    /** One entry in an output file: a definition, with the comment (if
     *  any) to put in front of it. */
    private static final class Entry {
        final Def def;
        final List<String> headers = new ArrayList<>();
        Entry(Def def) { this.def = def; }
    }

    /** Compute the layout: the ordered definitions of each file. */
    private Map<String, List<Entry>> layout() {
        Map<String, List<Def>> withOwner = new HashMap<>();
        Map<String, List<Def>> itemShared = new HashMap<>();
        Map<String, List<Def>> progShared = new HashMap<>();
        List<Def> shared = new ArrayList<>();
        Map<String, List<Def>> orphans = new HashMap<>();
        for (Def d : defs.values()) {
            if (d.isPublic) continue;
            switch (place(d)) {
            case WITH_OWNER:
                withOwner.computeIfAbsent(d.owners.iterator().next().name,
                                          k -> new ArrayList<>()).add(d);
                break;
            case ITEM:
                itemShared.computeIfAbsent(
                    d.owners.iterator().next().heading.key(),
                    k -> new ArrayList<>()).add(d);
                break;
            case PROGRAM:
                progShared.computeIfAbsent(programOf(d.owners.iterator().next()),
                                           k -> new ArrayList<>()).add(d);
                break;
            case SHARED: shared.add(d); break;
            case ORPHAN:
                orphans.computeIfAbsent(d.file, k -> new ArrayList<>()).add(d);
                break;
            }
        }
        // public defs, by heading and by file (for unlisted ones)
        Map<Heading, List<Def>> byHeading = new IdentityHashMap<>();
        Map<String, List<Def>> unlisted = new HashMap<>();
        for (Def d : defs.values()) {
            if (!d.isPublic) continue;
            if (d.heading != null)
                byHeading.computeIfAbsent(d.heading, k -> new ArrayList<>()).add(d);
            else unlisted.computeIfAbsent(d.file, k -> new ArrayList<>()).add(d);
        }
        Map<String, List<Entry>> result = new LinkedHashMap<>();
        for (String p : PROGRAMS) {
            if (!programs.containsKey(p)) continue;
            List<Entry> out = new ArrayList<>();
            String section = null;
            List<Heading> hs = manifests.getOrDefault(p, List.of());
            for (int i = 0; i < hs.size(); ) {
                // one list item: its heading and sub-item headings
                int j = i + 1;
                while (j < hs.size() && hs.get(j).sub) j++;
                List<Heading> item = hs.subList(i, j);
                List<Def> pubs = new ArrayList<>();
                for (Heading h : item)
                    pubs.addAll(sortedForHeading(h, byHeading.get(h)));
                List<Def> group = new ArrayList<>();
                for (Def d : pubs) group.addAll(withHelpers(d, withOwner));
                List<Def> ish = itemShared.get(item.get(0).key());
                if (ish != null) group.addAll(topo(ish, pubs));
                if (!group.isEmpty()) {
                    Entry e = new Entry(group.get(0));
                    Heading first = item.get(0);
                    if (first.section != null && !first.section.equals(section)) {
                        section = first.section;
                        e.headers.add(GENERATED + "== " +
                            section.substring(1, section.length() - 1) + " ==== */");
                    }
                    e.headers.add(itemHeader(item));
                    out.add(e);
                    for (Def d : group.subList(1, group.size()))
                        out.add(new Entry(d));
                }
                i = j;
            }
            List<Def> unl = new ArrayList<>(unlisted.getOrDefault(p, List.of()));
            unl.sort((a, b) -> a.name.compareTo(b.name));
            List<Def> group = new ArrayList<>();
            for (Def d : unl) group.addAll(withHelpers(d, withOwner));
            addSection(out, group, p.equals(SHARED)
                ? "Calls which aren't on any list"
                : "Calls which aren't on the " + p + " list");
            if (progShared.containsKey(p))
                addSection(out, topo(progShared.get(p), List.of()),
                           "Helpers used by several calls in this program");
            if (p.equals(SHARED))
                addSection(out, topo(shared, List.of()),
                           "Helpers used in several programs, or by calls on no list");
            List<Def> orph = orphans.getOrDefault(p, new ArrayList<>());
            orph.sort((a, b) -> a.name.compareTo(b.name));
            addSection(out, orph,
                       "Helpers which aren't used by any call in the call files");
            result.put(p, out);
        }
        return result;
    }
    private void addSection(List<Entry> out, List<Def> group, String title) {
        if (group.isEmpty()) return;
        Entry e = new Entry(group.get(0));
        e.headers.add(GENERATED + " " + title + " == */");
        out.add(e);
        for (Def d : group.subList(1, group.size())) out.add(new Entry(d));
    }
    /** A public definition followed by the helpers only it uses. */
    private List<Def> withHelpers(Def d, Map<String, List<Def>> withOwner) {
        List<Def> result = new ArrayList<>();
        result.add(d);
        List<Def> hs = withOwner.get(d.name);
        if (hs != null) result.addAll(topo(hs, List.of(d)));
        return result;
    }
    /** The public definitions under a heading: those matching the
     *  heading's names, in that order; then the explicit entries, in
     *  manifest order; then any others in their current order. */
    private List<Def> sortedForHeading(Heading h, List<Def> ds) {
        if (ds == null) return List.of();
        List<Def> result = new ArrayList<>(ds);
        result.sort((a, b) -> {
            int na = rank(h.defaults.indexOf(stripUnderscore(a.name)));
            int nb = rank(h.defaults.indexOf(stripUnderscore(b.name)));
            if (na != nb) return na - nb;
            int ea = rank(h.explicit.indexOf(a.name));
            int eb = rank(h.explicit.indexOf(b.name));
            if (ea != eb) return ea - eb;
            int fa = PROGRAMS.indexOf(a.file), fb = PROGRAMS.indexOf(b.file);
            if (fa != fb) return fa - fb;
            return a.index - b.index;
        });
        return result;
    }
    private static int rank(int index) {
        return index < 0 ? Integer.MAX_VALUE : index;
    }
    private static String stripUnderscore(String n) {
        return n.startsWith("_") ? n.substring(1) : n;
    }
    private static String itemHeader(List<Heading> item) {
        if (item.size() == 1)
            return GENERATED + " " + item.get(0).text + " == */";
        StringBuilder sb = new StringBuilder(GENERATED + " " + item.get(0).text + " ==");
        for (Heading h : item.subList(1, item.size()))
            sb.append("\n *    ").append(h.text);
        return sb.append("\n */").toString();
    }

    // ---------------------------------------------------------------
    // Output

    private static final Pattern CALLERLAB =
        Pattern.compile("^//\\s*callerlab\\s*#\\d+:.*", Pattern.CASE_INSENSITIVE);
    private static final Pattern SEPARATOR =
        Pattern.compile("^/\\*\\s*(\\.+|concepts)\\s*\\*/$");

    /** Is this a legacy header which should be dropped? */
    private boolean isLegacyHeader(Comment c) {
        String t = c.getText().trim();
        if (t.startsWith(GENERATED)) return true;
        if (CALLERLAB.matcher(t).matches() || SEPARATOR.matcher(t).matches())
            return true;
        if (t.startsWith("/*") && t.endsWith("*/") && t.contains("\n")) {
            boolean any = false;
            for (String l : t.substring(2, t.length() - 2).split("\n")) {
                String s = l.trim();
                if (s.isEmpty()) continue;
                if (!manifestHeadings.contains(s) && !s.matches("[0-9]+\\.[0-9]+"))
                    return false;
                any = true;
            }
            return any;
        }
        return false;
    }
    /** Drop legacy headers, along with any "XXX DEFINE ME" notes which
     *  directly follow one: the manifest records which items have no
     *  definition. */
    private void dropLegacy(List<Comment> cs) {
        boolean afterHeader = false;
        for (int i = 0; i < cs.size(); i++) {
            Comment c = cs.get(i);
            if (c.isBlank()) { afterHeader = false; continue; }
            boolean todo = afterHeader &&
                c.getText().startsWith("// XXX DEFINE ME");
            if (todo || isLegacyHeader(c)) {
                boolean generated = c.getText().startsWith(GENERATED);
                if (!generated) dropped.add(c);
                cs.remove(i--);
                afterHeader = !generated;
            } else afterHeader = false;
        }
    }

    /** Make a generated comment. */
    private static Comment generated(String text) {
        CommonToken t = new CommonToken(COMMENT, text);
        t.setLine(0);
        t.setCharPositionInLine(0);
        return new Comment(t, false, 0);
    }

    /** Lay out and print every call file.
     *  @return the new text of each call file, by program name */
    public Map<String, String> organize() {
        Map<String, List<Entry>> layout = layout();
        Map<String, String> result = new LinkedHashMap<>();
        for (Map.Entry<String, List<Entry>> fe : layout.entrySet()) {
            String p = fe.getKey();
            Tree oldRoot = roots.get(p), oldProg = programs.get(p);
            CommentedTree root = copy(oldRoot);
            CommentedTree prog = copy(oldProg);
            root.addChild(prog);
            prog.addChild(oldProg.getChild(0));
            for (Entry e : fe.getValue()) {
                CommentedTree d = CommentedTree.commentsOf(e.def.node);
                dropLegacy(d.leading);
                dropLegacy(d.trailing);
                dropLegacy(d.dangling);
                if (!e.headers.isEmpty()) {
                    while (!d.leading.isEmpty() && d.leading.get(0).isBlank())
                        d.leading.remove(0);
                    List<Comment> hs = new ArrayList<>();
                    for (String h : e.headers) hs.add(generated(h));
                    d.leading.addAll(0, hs);
                }
                prog.addChild(e.def.node);
            }
            result.put(p, CallFilePrinter.print(root));
        }
        return result;
    }
    private static CommentedTree copy(Tree t) {
        CommentedTree old = CommentedTree.commentsOf(t);
        CommentedTree c = new CommentedTree(((CommentedTree) t));
        c.leading.addAll(old.leading);
        c.trailing.addAll(old.trailing);
        c.dangling.addAll(old.dangling);
        return c;
    }

    /** Describe what {@link #organize()} will do. */
    public List<String> report() {
        List<String> r = new ArrayList<>(notes);
        Map<Place, Integer> counts = new java.util.EnumMap<>(Place.class);
        Map<String, List<Entry>> layout = layout();
        Map<Def, String> newFile = new IdentityHashMap<>();
        for (Map.Entry<String, List<Entry>> fe : layout.entrySet())
            for (Entry e : fe.getValue()) newFile.put(e.def, fe.getKey());
        for (Def d : defs.values()) {
            if (!d.isPublic) counts.merge(place(d), 1, Integer::sum);
            String nf = newFile.get(d);
            if (!nf.equals(d.file))
                r.add("move " + (d.isPublic ? "call" : "helper") + " \"" +
                      d.name + "\": " + d.file + ".calls -> " + nf + ".calls");
        }
        for (Def d : defs.values())
            if (!d.isPublic && d.owners.isEmpty())
                r.add("helper \"" + d.name + "\" (" + d.file +
                      ".calls) isn't used by any call");
        r.add("helpers: " + counts);
        return r;
    }

    // ---------------------------------------------------------------
    // Command line

    /**
     * Command-line interface: <code>CallFileOrganizer [--check | --write
     * | --report] directory</code>.  The directory holds the call files
     * and their manifests.  <code>--report</code> describes the changes;
     * <code>--write</code> rewrites the files; <code>--check</code>
     * exits with status 1 if any file would change.
     */
    public static void main(String[] args) throws Exception {
        String mode = "--report";
        Path dir = null;
        for (String a : args) {
            if (a.startsWith("--")) mode = a;
            else dir = Paths.get(a);
        }
        if (dir == null) {
            System.err.println("usage: CallFileOrganizer " +
                "[--check | --write | --report] directory");
            System.exit(2);
        }
        Map<String, String> files = new LinkedHashMap<>();
        Map<String, List<String>> lists = new LinkedHashMap<>();
        for (String p : PROGRAMS) {
            Path f = dir.resolve(p + ".calls"), l = dir.resolve(p + ".list");
            if (Files.exists(f))
                files.put(p, new String(Files.readAllBytes(f), StandardCharsets.UTF_8));
            if (Files.exists(l))
                lists.put(p, Files.readAllLines(l, StandardCharsets.UTF_8));
        }
        CallFileOrganizer org = new CallFileOrganizer(files, lists);
        if (mode.equals("--report")) {
            for (String s : org.report()) System.out.println(s);
        }
        Map<String, String> out = org.organize();
        if (mode.equals("--report")) {
            for (Comment c : org.dropped)
                System.out.println("drop legacy header: " +
                    c.getText().replace("\n", " / "));
            return;
        }
        boolean dirty = false;
        for (Map.Entry<String, String> e : out.entrySet()) {
            if (e.getValue().equals(files.get(e.getKey()))) continue;
            dirty = true;
            Path f = dir.resolve(e.getKey() + ".calls");
            if (mode.equals("--write"))
                Files.write(f, e.getValue().getBytes(StandardCharsets.UTF_8));
            else
                System.out.println(f);
        }
        if (mode.equals("--check") && dirty) System.exit(1);
    }
}
