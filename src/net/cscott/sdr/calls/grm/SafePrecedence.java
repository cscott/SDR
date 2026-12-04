package net.cscott.sdr.calls.grm;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import net.cscott.sdr.calls.grm.Grm.Mult;
import net.cscott.sdr.calls.grm.Grm.Nonterminal;
import net.cscott.sdr.calls.grm.Grm.Terminal;
import net.cscott.sdr.util.Fraction;

/**
 * Rewrites the {@code <anything>} rules of a call grammar to implement
 * <i>safe</i> precedence (Afroozeh et al., "Safe Specification of
 * Operator Precedence Rules", SLE 2013): a precedence level rejects a
 * parse only when another parse of the same words exists.
 * <p>
 * A call rule for {@code <anything>} is a <i>prefix</i> if it ends with
 * {@code <anything>} ({@code tandem <c>}), a <i>suffix</i> if it begins
 * with one ({@code <c> and roll}), and <i>closed</i> otherwise.  A
 * reference to {@code <anything>} anywhere else is delimited on both
 * sides, and accepts any call.  Higher levels bind tighter.
 * <ul>
 * <li>A prefix inside a prefix is always allowed, whatever their levels:
 *     {@code do half of a tandem trade} has only one reading.
 * <li>A suffix at level {@code s} attaches above every prefix whose level
 *     is at least {@code s}, and inside the nearest one whose level is
 *     lower.  Ties attach outside.  So {@code do half of a tandem trade
 *     and roll} is {@code _half(tandem(and roll(trade)))}: {@code and
 *     roll} binds tighter than {@code tandem} but not than {@code _half}.
 * <li>Two suffixes in a row are always allowed: {@code trade and roll
 *     twice}.
 * <li>A rule with an optional tail after its last {@code <anything>}
 *     ({@code <sel> <c> (while the others <c>)?}, {@code spin the
 *     windmill <c> (but ends circulate <n>)?}) gives the tail to the
 *     <i>outermost</i> rule that can take it: {@code heads boys run while
 *     the sides girls run} is {@code heads(boys run) while the sides(girls
 *     run)}.
 * </ul>
 * <p>
 * These rules make the tree a function of the words, so the grammar
 * below is unambiguous apart from the greedy suffix loops and the tails:
 * <pre>
 * anything_i_F ::= anything_base_F (anything_i_suffix)*
 * anything_i_suffix ::= the tail of every suffix of level i or more
 * anything_base_F ::= every prefix P, whose last &lt;anything&gt; is
 *                       anything_(p+1)_F
 *                   | every closed rule
 * </pre>
 * A suffix loop is greedy: a suffix goes to the innermost loop which
 * accepts it.  This is the nearest enclosing prefix of lower level, as
 * the rule above wants.  {@code F} is the set of tails which may not be
 * taken on the right edge, because an enclosing rule would take them
 * instead.  A rule with a tail appears in {@code anything_base_F} with its
 * optional tail if the tail is not in {@code F}, and without it if it is;
 * the {@code <anything>} before the tail adds the tail to {@code F}.
 * Since an optional tail is always taken when it can be, this gives it to
 * the outermost rule, and the choice needs only one word of lookahead.
 * <p>
 * The {@code <anything>} before a tail is on the right edge of the rule
 * whether or not the tail is there, so a suffix which binds no tighter
 * than the rule can't come before the tail.  In the call lists today the
 * only such suffix is {@code and individually roll}, at the level of
 * {@code <sel> <c> (while the others <c>)?}, and it is meant to follow
 * a concept.  An ANTLR grammar which allows it needs a syntactic predicate
 * which looks past the {@code <anything>}, and ANTLR's analysis of that
 * doesn't finish.
 * <p>
 * Where precedence leaves two parses, the {@link Rule#priority} chooses:
 * ANTLR takes the first alternative which matches, so the alternatives
 * of {@code anything_base_F} and of the suffix rules are in order of
 * priority.  A rule with a priority isn't a closed call in
 * {@code anything_atom}, but an alternative of its own.
 */
public class SafePrecedence {
    /** The nonterminal for closed calls. */
    public static final String ATOM = "anything_atom";
    private static final String ANYTHING = "anything";

    /** Where an {@code <anything>} sits in a rule. */
    private enum Pos { LEFT, MIDDLE, RIGHT, TAIL, TAIL_RIGHT }

    /** A tail which an enclosing rule could take; see the class comment. */
    private record Family(String tag) { }

    /** What {@link #expand} learned about one form of a rule: the tail it
     *  may have, and whether this form keeps it, as an optional part at
     *  its end. */
    private record Form(Family family, boolean tailed) { }

    private final Map<Rule,Form> forms = new IdentityHashMap<>();
    private final Map<String,Family> families = new LinkedHashMap<>();

    /**
     * Split a rule for {@code <anything>} into forms in which each
     * {@code <anything>} has a fixed position: an optional part which
     * holds an {@code <anything>}, or which sits next to one at the edge
     * of the rule, becomes two forms, one with it and one without.  An
     * optional tail after the last {@code <anything>} also gives two
     * forms, but the one with the tail keeps it optional.
     */
    public List<Rule> expand(Rule r) {
        List<Rule> result = new ArrayList<>();
        expand(r, seq(r.rhs), null, false, result);
        return result;
    }
    private void expand(Rule r, List<Grm> seq, Family family, boolean tailed,
                        List<Rule> result) {
        for (int k=0; k<seq.size(); k++) {
            if (!(seq.get(k) instanceof Mult m) ||
                m.type != Mult.Type.QUESTION)
                continue;
            boolean last = (k == seq.size()-1);
            boolean afterRef = k > 0 && isAnything(seq.get(k-1));
            boolean beforeRef = k == 0 && seq.size() > 1 &&
                isAnything(seq.get(1));
            if (last && (afterRef || !hasAnything(m.operand))) {
                // a tail: a closed rule may have one too, as
                // spin the windmill left (but ends circulate <n>)?
                if (family != null) continue; // a rule has only one tail
                List<Grm> without = new ArrayList<>(seq.subList(0, k));
                Family f = family(m.operand);
                expand(r, seq, f, true, result);
                expand(r, without, f, false, result);
                return;
            }
            if (!(hasAnything(m.operand) || beforeRef))
                continue;
            List<Grm> with = new ArrayList<>(seq.subList(0, k));
            with.addAll(seq(m.operand));
            with.addAll(seq.subList(k+1, seq.size()));
            List<Grm> without = new ArrayList<>(seq.subList(0, k));
            without.addAll(seq.subList(k+1, seq.size()));
            expand(r, with, family, tailed, result);
            expand(r, without, family, tailed, result);
            return;
        }
        Rule nr = r.with(r.lhs, concat(seq));
        forms.put(nr, new Form(family, tailed));
        result.add(nr);
    }
    private Family family(Grm tail) {
        String key = key(tail);
        Family f = families.get(key);
        if (f != null) return f;
        String tag = "tail";
        for (Grm g : seq(tail))
            if (g instanceof Terminal t) {
                tag = t.literal.replaceAll("[^A-Za-z0-9]", "");
                break;
            }
        String base = tag;
        for (int i=2; !uniqueTag(tag); i++)
            tag = base + i;
        f = new Family(tag);
        families.put(key, f);
        return f;
    }
    /** The words of a tail, without its parameter numbers. */
    private static String key(Grm g) {
        return g.accept(new GrmVisitor<String>() {
            @Override
            public String visit(Grm.Alt alt) {
                StringBuilder sb = new StringBuilder("(");
                for (Grm a : alt.alternates)
                    sb.append(a.accept(this)).append('|');
                return sb.append(')').toString();
            }
            @Override
            public String visit(Grm.Concat c) {
                StringBuilder sb = new StringBuilder("(");
                for (Grm a : c.sequence)
                    sb.append(a.accept(this)).append(' ');
                return sb.append(')').toString();
            }
            @Override
            public String visit(Mult m) {
                return m.operand.accept(this) + m.type;
            }
            @Override
            public String visit(Nonterminal nt) { return "<"+nt.ruleName+">"; }
            @Override
            public String visit(Terminal t) { return t.literal; }
        });
    }
    private boolean uniqueTag(String tag) {
        for (Family f : families.values())
            if (f.tag.equals(tag)) return false;
        return true;
    }

    /** The precedence level of each rule: its {@link Rule#prec}, numbered
     *  from 0 in increasing order. */
    public static Map<RuleAndAction,Integer> levels(List<RuleAndAction> rules) {
        SortedSet<Fraction> precs = new TreeSet<>();
        for (RuleAndAction ra : rules)
            precs.add(ra.rule.prec);
        Map<Fraction,Integer> number = new HashMap<>();
        for (Fraction f : precs)
            number.put(f, number.size());
        Map<RuleAndAction,Integer> level = new IdentityHashMap<>();
        for (RuleAndAction ra : rules)
            level.put(ra, number.get(ra.rule.prec));
        return level;
    }

    /** The rules with their {@link Rule#prec} set to the level. */
    private record Leveled(RuleAndAction ra, int level) { }

    /**
     * Rewrite the rules for {@code <anything>}, which {@link #expand} made,
     * into the grammar in the class comment.  {@code level} gives each
     * rule's precedence level; other rules pass through, except that a
     * reference to {@code <anything>} in them becomes the start symbol.
     */
    public List<RuleAndAction> rewrite(List<RuleAndAction> rules,
                                Map<RuleAndAction,Integer> level) {
        List<RuleAndAction> result = new ArrayList<>();
        List<Leveled> suffixes = new ArrayList<>();
        List<Leveled> prefixes = new ArrayList<>();
        List<RuleAndAction> closed = new ArrayList<>();
        SortedSet<Integer> suffixLevels = new TreeSet<>();
        for (RuleAndAction ra : rules) {
            if (!ra.rule.lhs.equals(ANYTHING)) {
                result.add(ra);
                continue;
            }
            List<Grm> seq = seq(ra.rule.rhs);
            if (seq.size() == 1 && isAnything(seq.get(0))) {
                System.err.println("WARNING: rule is only <anything>: "+ra);
                continue;
            }
            Form f = forms.get(ra.rule);
            boolean left = seq.size() > 1 && isAnything(seq.get(0));
            boolean right = seq.size() > 1 &&
                isAnything(seq.get(seq.size() - (isTailed(f) ? 2 : 1)));
            if (left && right)
                System.err.println("WARNING: infix rule treated as suffix, "+
                                   "with its right <anything> delimited: "+ra);
            int lvl = level.get(ra);
            if (left) {
                suffixes.add(new Leveled(ra, lvl));
                suffixLevels.add(lvl);
            } else if (right)
                prefixes.add(new Leveled(ra, lvl));
            else
                closed.add(ra);
        }
        Ctx ctx = new Ctx(suffixLevels);
        // the start symbol
        String start = ctx.need(0, Set.of());
        result.add(new RuleAndAction
            (new Rule(ANYTHING, new Nonterminal(start, null, 0), null), "r=a;"));
        // rules for anything outside the <anything> rules
        for (int i=0; i<result.size()-1; i++) {
            RuleAndAction ra = result.get(i);
            if (hasAnything(ra.rule.rhs))
                ra.rule = ra.rule.with(ra.rule.lhs,
                                       refs(ra.rule.rhs, -1, Pos.MIDDLE,
                                            null, null, ctx));
        }
        // the tails which a prefix has: a closed rule with one of these
        // depends on F, as a prefix does
        Set<Family> prefixTails = new LinkedHashSet<>();
        for (Leveled l : prefixes) {
            Form f = forms.get(l.ra.rule);
            if (f != null && f.family != null) prefixTails.add(f.family);
        }
        List<Leveled> dependent = new ArrayList<>();
        for (RuleAndAction ra : closed) {
            Form f = forms.get(ra.rule);
            if ((f != null && prefixTails.contains(f.family)) ||
                ra.rule.priority != 0)
                // ordered by priority among the prefixes
                dependent.add(new Leveled(ra, -1));
            else if (f == null || f.family == null || f.tailed)
                // the form without the tail is the same, less its tail
                result.add(rewrite(ra, ATOM, -1, Set.of(), ctx));
        }
        dependent.addAll(prefixes);
        // ANTLR resolves an ambiguity in favor of the first alternative,
        // so a higher priority goes first.  At the same priority a prefix
        // comes before a closed rule, so that a rule with a priority
        // takes all the words it can: heads down the middle and roll is
        // down the middle(heads, roll), not (heads down the middle) and
        // roll.
        dependent.sort(Comparator.<Leveled>comparingInt
                       (l -> -l.ra.rule.priority)
                       .thenComparing(l -> l.level < 0));
        suffixes.sort(Comparator.comparingInt(l -> -l.ra.rule.priority));
        // the levels, as they are asked for
        Set<String> done = new LinkedHashSet<>();
        while (!ctx.work.isEmpty()) {
            Ctx.Need n = ctx.work.pop();
            String name = ctx.name(n.index, n.forbid);
            if (!done.add(name)) continue;
            String base = ctx.name(Ctx.TOP, n.forbid);
            if (n.index != Ctx.TOP) {
                // anything_i_F ::= anything_base_F (anything_i_suffix)*
                Grm g = new Grm.Concat(List.of
                    (new Nonterminal(base, null, 0),
                     new Mult(new Nonterminal(suffixName(n.index), null, -1),
                              Mult.Type.STAR)));
                result.add(new RuleAndAction(new Rule(name, g, null), "r=a;"));
                ctx.need(Ctx.TOP, n.forbid);
                continue;
            }
            // anything_base_F, by priority.  The closed calls, of priority
            // 0, come before the other rules of priority 0.
            boolean atom = false;
            for (Leveled l : dependent) {
                if (!atom && l.ra.rule.priority <= 0) {
                    result.add(new RuleAndAction(new Rule(name,
                        new Nonterminal(ATOM, null, 0), null), "r=a;"));
                    atom = true;
                }
                Form f = forms.get(l.ra.rule);
                if (f != null && f.family != null &&
                    f.tailed == n.forbid.contains(f.family.tag))
                    continue; // the other form of this rule is the one here
                result.add(rewrite(l.ra, name, l.level, n.forbid, ctx));
            }
            if (!atom)
                result.add(new RuleAndAction(new Rule(name,
                    new Nonterminal(ATOM, null, 0), null), "r=a;"));
        }
        // suffix rules: their tails, which take the left <anything> as 'a'
        for (int i : suffixLevels)
            for (Leveled l : suffixes)
                if (l.level >= i) {
                    List<Grm> seq = seq(l.ra.rule.rhs);
                    Grm tail = refs(concat(seq.subList(1, seq.size())),
                                    -1, Pos.MIDDLE, null, null, ctx);
                    result.add(new RuleAndAction
                               (new Rule(suffixName(i), tail, null,
                                         l.ra.rule.priority, null),
                                l.ra.action));
                }
        return result;
    }
    private static String suffixName(int i) {
        return ANYTHING+"_"+i+"_suffix";
    }
    private RuleAndAction rewrite(RuleAndAction ra, String lhs, int level,
                                  Set<String> forbid, Ctx ctx) {
        Form f = forms.get(ra.rule);
        return new RuleAndAction(new Rule(lhs,
            refs(ra.rule.rhs, level, null, forbid, f, ctx), null,
            ra.rule.priority, null), ra.action);
    }
    private static boolean isTailed(Form f) {
        return f != null && f.tailed;
    }

    /** Rename the {@code <anything>} references in {@code g}, which is a
     *  whole rule (if {@code only} is null) or else a part of one in which
     *  every reference has position {@code only}. */
    private Grm refs(Grm g, int level, Pos only, Set<String> forbid, Form f,
                     Ctx ctx) {
        List<Grm> seq = seq(g);
        List<Grm> out = new ArrayList<>(seq.size());
        int right = seq.size() - (only == null && isTailed(f) ? 2 : 1);
        for (int k=0; k<seq.size(); k++) {
            Pos pos = only != null ? only :
                k == 0 ? Pos.LEFT :
                k == right ? Pos.RIGHT :
                k > right ? Pos.TAIL : Pos.MIDDLE;
            out.add(refs1(seq.get(k), level, pos, forbid, f, ctx));
        }
        return concat(out);
    }
    private Grm refs1(Grm g, int level, Pos pos, Set<String> forbid, Form f,
                      Ctx ctx) {
        return g.accept(new GrmVisitor<Grm>() {
            @Override
            public Grm visit(Grm.Alt alt) {
                List<Grm> l = new ArrayList<>();
                for (Grm a : alt.alternates)
                    l.add(refs(a, level, Pos.MIDDLE, forbid, f, ctx));
                return new Grm.Alt(l);
            }
            @Override
            public Grm visit(Grm.Concat c) {
                return refs(c, level, Pos.MIDDLE, forbid, f, ctx);
            }
            @Override
            public Grm visit(Mult m) {
                if (pos == Pos.TAIL) {
                    // the tail's own last <anything> is on the right edge
                    List<Grm> seq = seq(m.operand);
                    List<Grm> out = new ArrayList<>();
                    for (int k=0; k<seq.size(); k++)
                        out.add(refs1(seq.get(k), level,
                                      k == seq.size()-1 ? Pos.TAIL_RIGHT :
                                      Pos.MIDDLE, forbid, f, ctx));
                    return new Mult(concat(out), m.type);
                }
                return new Mult(refs(m.operand, level, Pos.MIDDLE, forbid, f,
                                     ctx), m.type);
            }
            @Override
            public Grm visit(Terminal t) { return t; }
            @Override
            public Grm visit(Nonterminal nt) {
                if (!nt.ruleName.equals(ANYTHING)) return nt;
                String name;
                if (pos == Pos.RIGHT) {
                    // the tail, if this rule has one, is not for the
                    // rules on its right edge
                    Set<String> fb = new TreeSet<>(forbid);
                    if (f != null && f.family != null)
                        fb.add(f.family.tag);
                    name = ctx.need(level+1, fb);
                } else if (pos == Pos.TAIL_RIGHT) {
                    name = ctx.need(level+1, forbid);
                } else {
                    name = ctx.need(0, Set.of());
                }
                return new Nonterminal(name, ANYTHING, nt.param);
            }
        });
    }

    /** The nonterminals {@code anything_i_F}, made as they are asked for. */
    private static class Ctx {
        static final int TOP = Integer.MAX_VALUE;
        record Need(int index, Set<String> forbid) { }
        final SortedSet<Integer> suffixLevels;
        final Deque<Need> work = new ArrayDeque<>();
        Ctx(SortedSet<Integer> suffixLevels) {
            this.suffixLevels = suffixLevels;
        }
        /** The context which accepts suffixes of level {@code i} or more:
         *  the lowest suffix level at least {@code i}, or {@link #TOP}. */
        int index(int i) {
            SortedSet<Integer> s = suffixLevels.tailSet(Math.max(i, 0));
            return s.isEmpty() ? TOP : s.first();
        }
        String name(int i, Set<String> forbid) {
            int idx = (i == TOP) ? TOP : index(i);
            StringBuilder sb = new StringBuilder(ANYTHING);
            sb.append('_').append(idx == TOP ? "base" : Integer.toString(idx));
            for (String t : new TreeSet<>(forbid))
                sb.append("_no").append(t);
            return sb.toString();
        }
        String need(int i, Set<String> forbid) {
            int idx = (i == TOP) ? TOP : index(i);
            work.push(new Need(idx, Set.copyOf(forbid)));
            return name(idx, forbid);
        }
    }

    private static boolean isAnything(Grm g) {
        return g instanceof Nonterminal nt && nt.ruleName.equals(ANYTHING);
    }
    private static boolean hasAnything(Grm g) {
        return g.accept(new GrmVisitor<Boolean>() {
            @Override
            public Boolean visit(Grm.Alt alt) {
                for (Grm a : alt.alternates)
                    if (a.accept(this)) return true;
                return false;
            }
            @Override
            public Boolean visit(Grm.Concat c) {
                for (Grm a : c.sequence)
                    if (a.accept(this)) return true;
                return false;
            }
            @Override
            public Boolean visit(Mult m) { return m.operand.accept(this); }
            @Override
            public Boolean visit(Nonterminal nt) { return isAnything(nt); }
            @Override
            public Boolean visit(Terminal t) { return false; }
        });
    }
    private static List<Grm> seq(Grm g) {
        if (g instanceof Grm.Concat c) {
            List<Grm> l = new ArrayList<>();
            for (Grm gg : c.sequence) l.addAll(seq(gg));
            return l;
        }
        return List.of(g);
    }
    private static Grm concat(List<Grm> l) {
        return l.size() == 1 ? l.get(0) : new Grm.Concat(new ArrayList<>(l));
    }
}
