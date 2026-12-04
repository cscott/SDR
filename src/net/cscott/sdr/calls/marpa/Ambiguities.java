package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.marpa.Forest.Parse;

/**
 * A bounded check that the call grammar is unambiguous: that no sample
 * call has two parses with different values which the rules' priorities
 * don't choose between.  (Whether a context-free grammar is ambiguous
 * can't be decided in general, but ours is shallow.)
 * <p>
 * The samples, for each program, are built from <i>templates</i>: the
 * words of each call rule, with its {@code <anything>} slots left open
 * ({@code tandem %s}, {@code %s and roll}, {@code lines %s thru}).
 * </p><ol>
 * <li>Each template, with "trade" in its slots.  A template with no
 *     slots is a call's name: "hinge and trade".</li>
 * <li>Each of those inside the wrappers {@link #WRAPS}, which test
 *     precedence: "tandem %s and roll", "%s twice", "tandem , %s".</li>
 * <li>Each template with a slot, with each of the samples of (1) in its
 *     first slot: compositions two deep, such as "lines swing thru
 *     thru".</li>
 * </ol><p>
 * Usage: {@code Ambiguities [-v] [program...]}.  It prints each
 * ambiguity with its tied parses; with {@code -v}, also the number of
 * samples of each program.  The {@link #noAmbiguities} test fails if
 * there is any.
 * </p>
 */
public final class Ambiguities {
    /** Contexts which test precedence. */
    static final List<String> WRAPS = List.of
        ("%s", "%s and roll", "tandem %s", "as couples %s",
         "do half of a %s", "%s twice", "centers %s",
         "%s and individually roll", "left %s",
         "do half of a %s and roll", "tandem %s twice",
         "centers %s while the ends trade", "%s ; trade", "( %s )",
         "tandem , %s", "%s , and roll");

    /** The symbols for a call slot: {@code <anything>}, and the loops and
     *  bases of {@link CallGrammar}. */
    private static final Pattern SLOT = Pattern.compile
        ("anything(_([0-9]+|base)(_no[a-z_]+)?)?(@\\w+)?");

    /** An ambiguous sample, and its tied parses. */
    public record Ambiguity(Program program, String words,
                            List<Parse> parses) {
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append('[').append(program).append("] ").append(words);
            for (Parse p : parses)
                sb.append("\n      ").append(show(p));
            return sb.toString();
        }
    }

    private Ambiguities() { }

    /** The templates of {@code program}'s call rules, with {@code %s} for
     *  each call slot. */
    static Set<String> templates(Program program) {
        Grammar g = CallGrammar.forProgram(program);
        Map<Grammar.Symbol,String> shortest = shortest(g);
        Set<String> result = new LinkedHashSet<>();
        for (Grammar.Rule r : g.rules()) {
            if (!r.source.startsWith("call ")) continue;
            String lhs = r.lhs.name;
            List<String> words = new ArrayList<>();
            if (lhs.equals("leftable_anything")) words.add("left");
            if (lhs.equals("reversable_anything")) words.add("reverse");
            if (lhs.contains("_suffix")) words.add("%s");
            for (Grammar.Symbol s : r.rhs)
                words.add(SLOT.matcher(s.name).matches() ? "%s"
                          : word(s, shortest));
            if (lhs.equals("concept")) words.add("%s");
            if (lhs.equals("metaconcept")) words.add("tandem %s");
            result.add(String.join(" ", words));
        }
        return result;
    }

    /** The sample calls of {@code program}; see the class comment. */
    static Set<String> samples(Program program) {
        Set<String> templates = templates(program);
        Set<String> one = new LinkedHashSet<>();
        for (String t : templates)
            one.add(fill(t, "trade"));
        Set<String> result = new LinkedHashSet<>();
        for (String s : one)
            for (String w : WRAPS)
                result.add(String.format(w, s));
        for (String t : templates)
            if (t.contains("%s"))
                for (String s : one)
                    result.add(fill(t.replaceFirst("%s", s), "trade"));
        return result;
    }
    private static String fill(String template, String call) {
        return template.replace("%s", call);
    }

    /** The ambiguous samples of {@code program}. */
    public static List<Ambiguity> check(Program program, Set<String> samples) {
        List<Ambiguity> result = new ArrayList<>();
        for (String s : samples) {
            List<Parse> parses = MarpaParser.parses(program, s);
            if (parses.size() < 2 ||
                parses.get(1).cost() != parses.get(0).cost())
                continue;
            List<Parse> tied = new ArrayList<>();
            for (Parse p : parses)
                if (p.cost() == parses.get(0).cost()) tied.add(p);
            result.add(new Ambiguity(program, s, tied));
        }
        return result;
    }
    public static List<Ambiguity> check(Program program) {
        return check(program, samples(program));
    }

    @Test
    public void noAmbiguities() {
        List<Ambiguity> all = new ArrayList<>();
        for (Program p : Program.values())
            all.addAll(check(p));
        StringBuilder sb = new StringBuilder();
        for (Ambiguity a : all) sb.append(a).append('\n');
        Assertions.assertTrue(all.isEmpty(),
                              all.size()+" ambiguous calls:\n"+sb);
    }

    public static void main(String[] args) {
        boolean verbose = false;
        List<Program> programs = new ArrayList<>();
        for (String a : args) {
            if (a.equals("-v")) verbose = true;
            else programs.add(Program.valueOf(a.toUpperCase()));
        }
        if (programs.isEmpty()) programs = List.of(Program.values());
        int total = 0;
        for (Program p : programs) {
            Set<String> samples = samples(p);
            long start = System.currentTimeMillis();
            List<Ambiguity> found = check(p, samples);
            if (verbose)
                System.out.println("["+p+"] "+samples.size()+" samples, "+
                                   found.size()+" ambiguous, "+
                                   (System.currentTimeMillis()-start)+" ms");
            for (Ambiguity a : found) System.out.println(a);
            total += found.size();
        }
        System.out.println(total+" ambiguous calls");
    }

    /** The shortest words each symbol matches. */
    static Map<Grammar.Symbol,String> shortest(Grammar g) {
        Map<Grammar.Symbol,String> best = new HashMap<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Grammar.Rule r : g.rules()) {
                StringBuilder sb = new StringBuilder();
                boolean ok = true;
                for (Grammar.Symbol s : r.rhs) {
                    String w = word(s, best);
                    if (w == null) { ok = false; break; }
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(w);
                }
                if (!ok) continue;
                String old = best.get(r.lhs);
                if (old == null || sb.length() < old.length()) {
                    best.put(r.lhs, sb.toString());
                    changed = true;
                }
            }
        }
        return best;
    }
    /** The shortest words {@code s} matches: itself, for a word. */
    static String word(Grammar.Symbol s, Map<Grammar.Symbol,String> shortest) {
        if (!s.terminal) return shortest.get(s);
        return s.name.equals(Token.INT) ? "3" : s.name;
    }
    private static String show(Parse p) {
        return ((Expr) p.value()).simplify().toShortString();
    }
}
