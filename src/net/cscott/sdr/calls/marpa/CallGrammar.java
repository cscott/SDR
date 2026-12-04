package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Deque;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.ExprFunc.EvaluationException;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.grm.Grm;
import net.cscott.sdr.calls.grm.Rule;
import net.cscott.sdr.calls.grm.RuleAndAction;
import net.cscott.sdr.calls.grm.SafePrecedence;
import net.cscott.sdr.calls.grm.SimplifyGrm;
import net.cscott.sdr.calls.marpa.Grammar.Symbol;
import net.cscott.sdr.util.Fraction;

/**
 * Builds the {@link Grammar} for a {@link Program} from the
 * {@code spoken:} rules in the call lists, and the hand-written rules for
 * selectors, numbers, sequences and parentheses (which the ANTLR grammars
 * took from {@code antlr-v3.skel}).
 * <p>
 * The call rules are the ones {@code BuildGrammars} gives ANTLR:
 * concepts, supercalls and metaconcepts are moved into the
 * {@code <concept>} and {@code <metaconcept>} symbols, calls marked
 * {@code LEFT} or {@code REVERSE} into {@code <leftable_anything>} and
 * {@code <reversable_anything>}, and the rules for {@code <anything>} are
 * rewritten by {@link SafePrecedence}, so that precedence is in the
 * grammar.  The parses have the same values as the ANTLR parser's.
 * </p><p>
 * <b>Suffix loops.</b>  {@link SafePrecedence} writes
 * {@code anything_i_F ::= anything_base_F (anything_i_suffix)*}, and ANTLR
 * gives a suffix to the innermost loop which accepts it: in "do half of a
 * tandem trade and roll", the loop after "trade", inside both prefixes.
 * An Earley parser would find the outer loops too, so here each loop and
 * base has a variant {@code X@m} for the lowest level {@code m} of a
 * loop left open on its right edge ({@code top} if none is), and a
 * suffix of level {@code L} may follow only an {@code X@m} with
 * {@code L < m}.  So the loop
 * <pre>
 * anything_i_F ::= anything_base_F (anything_i_suffix)*
 * </pre>
 * becomes, for each {@code m}, with {@code seq@m} for the loop's words so
 * far and {@code suffix<u@m} for its suffixes of level less than
 * {@code u}:
 * <pre>
 * anything_i_F@min(i,m) ::= seq@m
 * seq@m ::= anything_base_F@m
 *         | seq@u anything_i_suffix&lt;u@m        (for each u &gt; i)
 * </pre>
 * and a base or suffix alternative whose last symbol is a loop or base
 * {@code Y} has a variant ending in each {@code Y@m}.  The symbols are
 * made as the rules ask for them.
 * A suffix's value is a {@link Suffix}, which the loop applies to the
 * value on its left.  What precedence leaves ambiguous, the rules'
 * priorities rank: see {@link Forest}.
 * </p>
 */
public final class CallGrammar {
    public static final String ANYTHING = "anything";
    public static final String START = "start";

    private static final Map<Program,Grammar> cache =
        Collections.synchronizedMap(new EnumMap<>(Program.class));

    /** The grammar for {@code program}, from the calls in
     *  {@link CallDB#INSTANCE}. */
    public static Grammar forProgram(Program program) {
        return cache.computeIfAbsent(program, p -> {
            try {
                return new CallGrammar(p).g;
            } catch (EvaluationException e) {
                throw new IllegalStateException(e);
            }
        });
    }
    /** Forget the grammars, after the call lists are reloaded. */
    public static void reset() { cache.clear(); }

    private static final int TOP = Integer.MAX_VALUE;
    private static final Pattern LOOP =
        Pattern.compile("anything_([0-9]+)(_no\\w+)?");
    /** The prefix of an action which names a call rule in {@link #calls}. */
    private static final String CALL = "call#";

    private final Grammar g = new Grammar();
    private final List<CallInfo> calls = new ArrayList<>();
    private int helpers = 0;

    private CallGrammar(Program program) throws EvaluationException {
        // The spoken: rules of the calls in this program, as BuildGrammars
        // makes them.
        SafePrecedence sp = new SafePrecedence();
        List<RuleAndAction> rules = new ArrayList<>();
        for (Call c : CallDB.INSTANCE.allCalls) {
            if (c.getRule() == null || !program.includes(c.getProgram()))
                continue;
            for (Rule r : splitTopLevelAlt(c.getRule())) {
                r = transform(r);
                if (!r.lhs.equals(ANYTHING)) {
                    rules.add(callRule(c, r, r));
                    continue;
                }
                for (Rule form : sp.expand(r))
                    rules.add(callRule(c, form, r));
            }
        }
        Map<RuleAndAction,Integer> level = SafePrecedence.levels(rules);
        for (RuleAndAction ra : rules)
            info(ra).level = level.get(ra);
        rules = sp.rewrite(rules, level);
        // The suffix loops, and the alternatives of their bases and
        // suffixes.
        for (RuleAndAction ra : rules)
            if (isLoop(ra.rule)) {
                Matcher m = LOOP.matcher(ra.rule.lhs);
                m.matches();
                loops.put(ra.rule.lhs, new Loop(Integer.parseInt(m.group(1)),
                                                loopBase(ra.rule),
                                                loopSuffix(ra.rule)));
                spines.add(Integer.parseInt(m.group(1)));
            }
        for (Loop l : loops.values()) {
            alts.put(l.base(), new ArrayList<>());
            alts.put(l.suffix(), new ArrayList<>());
        }
        for (RuleAndAction ra : rules) {
            if (isLoop(ra.rule)) continue;
            List<Alt> l = alts.get(ra.rule.lhs);
            for (List<Elem> seq : expand(ra.rule.rhs))
                if (l != null) l.add(new Alt(seq, ra));
                else addRule(ra.rule.lhs, seq, ra);
        }
        // The loops and bases as a whole, for where they aren't last.
        Set<String> open = new LinkedHashSet<>(loops.keySet());
        for (Loop l : loops.values()) open.add(l.base());
        for (String x : open)
            for (int m : spines)
                if (m <= maxSpine(x))
                    g.addRule(g.nonterminal(x), List.of(at(x, m)),
                              kids -> kids[0], 0, x);
        while (!todo.isEmpty())
            todo.remove().run();
        addSkeleton();
        g.setStart(g.nonterminal(START));
    }

    /** A call rule, and what its action needs. */
    private static final class CallInfo {
        final String name;
        final int numArgs;
        final Expr[] defaults;
        final boolean superCall;
        /** For a suffix, the parameter of the {@code <anything>} on its
         *  left, else -1. */
        final int left;
        int level;
        CallInfo(String name, int numArgs, Expr[] defaults,
                 boolean superCall, int left) {
            this.name = name;
            this.numArgs = numArgs;
            this.defaults = defaults;
            this.superCall = superCall;
            this.left = left;
        }
        /** The call, from the values of its parameters: {@code kids[i]}
         *  is parameter {@code params[i]}, or nothing if that is -1. */
        Expr make(int[] params, Object[] kids, Expr leftValue) {
            if (numArgs == 0) return Expr.literal(name);
            Expr[] args = new Expr[numArgs];
            for (int i = 0; i < kids.length; i++)
                if (params[i] >= 0) args[params[i]] = (Expr) kids[i];
            if (left >= 0) args[left] = leftValue;
            for (int i = 0; i < numArgs; i++)
                if (args[i] == null) args[i] = defaults[i];
            if (!superCall) return new Expr(name, args);
            List<Expr> l = new ArrayList<>(numArgs + 2);
            l.add(Expr.literal(name));
            l.addAll(Arrays.asList(args));
            l.add(new Expr("_arg", Expr.literal("0")));
            return new Expr("_curry", l);
        }
    }

    /** The value of a suffix, before the loop gives it the call on its
     *  left. */
    record Suffix(CallInfo info, int[] params, List<Object> kids) {
        Expr apply(Expr left) {
            return info.make(params, kids.toArray(), left);
        }
        @Override
        public String toString() {
            return info.name+kids;
        }
    }

    private RuleAndAction callRule(Call c, Rule form, Rule orig)
        throws EvaluationException {
        int numArgs = highestParam(orig.rhs) + 1;
        Expr[] defaults = new Expr[numArgs];
        List<Expr> defaultArgs = c.getDefaultArguments();
        for (int i = 0; i < numArgs && i < defaultArgs.size(); i++)
            if (defaultArgs.get(i) != null)
                defaults[i] = Expr.literal
                    (defaultArgs.get(i).evaluate(String.class, null));
        int left = -1;
        List<Grm> seq = seq(form.rhs);
        if (form.lhs.equals(ANYTHING) && seq.size() > 1 &&
            seq.get(0) instanceof Grm.Nonterminal nt &&
            nt.ruleName.equals(ANYTHING))
            left = nt.param;
        boolean superCall = form.options.contains(Rule.Option.SUPERCALL) ||
            form.options.contains(Rule.Option.CONCEPT);
        calls.add(new CallInfo(c.getName(), numArgs, defaults, superCall,
                               left));
        return new RuleAndAction(form, CALL+(calls.size()-1));
    }
    private CallInfo info(RuleAndAction ra) {
        return ra.action.startsWith(CALL) ?
            calls.get(Integer.parseInt(ra.action.substring(CALL.length())))
            : null;
    }

    /** True for {@code anything_i_F ::= anything_base_F (anything_i_suffix)*}. */
    private static boolean isLoop(Rule r) {
        return LOOP.matcher(r.lhs).matches() &&
            r.rhs instanceof Grm.Concat c && c.sequence.size() == 2 &&
            c.sequence.get(1) instanceof Grm.Mult m &&
            m.type == Grm.Mult.Type.STAR;
    }
    private static String loopBase(Rule r) {
        return ((Grm.Nonterminal) ((Grm.Concat) r.rhs).sequence.get(0))
            .ruleName;
    }
    private static String loopSuffix(Rule r) {
        Grm.Mult m = (Grm.Mult) ((Grm.Concat) r.rhs).sequence.get(1);
        return ((Grm.Nonterminal) m.operand).ruleName;
    }
    /** {@code anything_i_F ::= anything_base_F (anything_i_suffix)*} */
    private record Loop(int level, String base, String suffix) { }
    /** An expanded alternative of a loop's base or suffix. */
    private record Alt(List<Elem> seq, RuleAndAction ra) { }
    private final Map<String,Loop> loops = new LinkedHashMap<>();
    private final Map<String,List<Alt>> alts = new HashMap<>();
    /** The loop levels, and {@link #TOP}. */
    private final TreeSet<Integer> spines = new TreeSet<>(List.of(TOP));
    private final Set<String> made = new HashSet<>();
    private final Deque<Runnable> todo = new ArrayDeque<>();

    /** The loop or base {@code x}, where the lowest open loop on its
     *  right edge is at level {@code m}. */
    private Symbol at(String x, int m) {
        return loops.containsKey(x) ? loopAt(x, m) : altsAt(x, TOP, m);
    }
    /** The highest level of an open loop on the right edge of {@code x}. */
    private int maxSpine(String x) {
        return loops.containsKey(x) ? loops.get(x).level() : TOP;
    }
    private static String spine(int m) { return m == TOP ? "top" : ""+m; }
    /** The symbol {@code name}, whose rules {@code gen} adds the first
     *  time it is asked for. */
    private Symbol want(String name, Runnable gen) {
        if (made.add(name)) todo.add(gen);
        return g.nonterminal(name);
    }
    /** The loop {@code x}, where the lowest open loop on its right edge,
     *  itself included, is at level {@code m}. */
    private Symbol loopAt(String x, int m) {
        Loop l = loops.get(x);
        return want(x+"@"+spine(m), () -> {
            for (int inner : spines)
                if (Math.min(l.level(), inner) == m)
                    g.addRule(g.nonterminal(x+"@"+spine(m)),
                              List.of(seqAt(x, inner)), kids -> kids[0], 0,
                              x+" loop");
        });
    }
    /** The loop {@code x}'s base and suffixes, where the lowest open loop
     *  on the right edge of the last one is at level {@code m}.  A suffix
     *  goes to the innermost loop which accepts it: so a suffix of level
     *  {@code L} can follow only if {@code L < m}. */
    private Symbol seqAt(String x, int m) {
        Loop l = loops.get(x);
        String name = x+"@seq@"+spine(m);
        return want(name, () -> {
            Symbol lhs = g.nonterminal(name);
            g.addRule(lhs, List.of(altsAt(l.base(), TOP, m)),
                      kids -> kids[0], 0, x+" base");
            for (int before : spines)
                if (before > l.level())
                    g.addRule(lhs, List.of(seqAt(x, before),
                                           altsAt(l.suffix(), before, m)),
                              kids -> ((Suffix) kids[1]).apply((Expr) kids[0]),
                              0, x+" suffix");
        });
    }
    /** The alternatives of a base or suffix {@code lhs} of level less than
     *  {@code below}, where the lowest open loop on their right edge is at
     *  level {@code m}. */
    private Symbol altsAt(String lhs, int below, int m) {
        String name = lhs+(below == TOP ? "" : "<"+spine(below))+"@"+spine(m);
        return want(name, () -> {
            for (Alt alt : alts.get(lhs)) {
                if (below != TOP && info(alt.ra()).level >= below) continue;
                Elem last = alt.seq().get(alt.seq().size()-1);
                String y = last.symbol().name;
                if (!loops.containsKey(y) && !alts.containsKey(y)) {
                    if (m == TOP) addRule(name, alt.seq(), alt.ra());
                } else if (m <= maxSpine(y)) {
                    List<Elem> seq = new ArrayList<>(alt.seq());
                    seq.set(seq.size()-1, new Elem(at(y, m), last.param()));
                    addRule(name, seq, alt.ra());
                }
            }
        });
    }

    /** Add the rule {@code lhs ::= seq}, with the action of {@code ra}. */
    private void addRule(String lhs, List<Elem> seq, RuleAndAction ra) {
        if (seq.isEmpty()) {
            System.err.println("WARNING: empty spoken form for "+ra);
            return;
        }
        List<Symbol> rhs = new ArrayList<>(seq.size());
        int[] params = new int[seq.size()];
        for (int i = 0; i < seq.size(); i++) {
            rhs.add(seq.get(i).symbol());
            params[i] = seq.get(i).param();
        }
        CallInfo info = info(ra);
        Grammar.Action action;
        String source;
        if (info == null) {
            // r=a;
            int a = 0;
            for (int i = 0; i < params.length; i++)
                if (params[i] == 0) { a = i; break; }
            final int ai = a;
            action = kids -> kids[ai];
            source = ra.rule.toString();
        } else if (info.left >= 0) {
            action = kids -> new Suffix(info, params, Arrays.asList(kids));
            source = "call "+info.name+": "+ra.rule.rhs;
        } else {
            action = kids -> info.make(params, kids, null);
            source = "call "+info.name+": "+ra.rule.rhs;
        }
        g.addRule(g.nonterminal(lhs), rhs, action, ra.rule.priority, source);
    }

    /** Move concepts, supercalls and metaconcepts, and left- and
     *  reverse-able calls, to their own symbols, as BuildGrammars does. */
    private static Rule transform(Rule r) {
        if (r.options.contains(Rule.Option.LEFT) ||
            r.options.contains(Rule.Option.REVERSE)) {
            String lhs = r.options.contains(Rule.Option.LEFT) ?
                "leftable_anything" : "reversable_anything";
            r = r.with(lhs, r.rhs);
        }
        if (r.options.contains(Rule.Option.CONCEPT) ||
            r.options.contains(Rule.Option.SUPERCALL)) {
            if (r.rhs instanceof Grm.Concat c && c.sequence.size() > 1 &&
                c.sequence.get(c.sequence.size()-1) instanceof Grm.Nonterminal nt &&
                nt.ruleName.equals(ANYTHING) && nt.param == highestParam(r.rhs))
                return r.with("concept", new Grm.Concat
                    (c.sequence.subList(0, c.sequence.size()-1)));
            System.err.println("WARNING: concept option ignored for "+r.rhs);
        }
        if (r.options.contains(Rule.Option.METACONCEPT)) {
            if (r.rhs instanceof Grm.Concat c && c.sequence.size() > 2 &&
                c.sequence.get(c.sequence.size()-2) instanceof Grm.Nonterminal n1 &&
                c.sequence.get(c.sequence.size()-1) instanceof Grm.Nonterminal n2 &&
                n1.ruleName.equals("concept") && n1.param == 0 &&
                n2.ruleName.equals(ANYTHING) && n2.param == 1)
                return r.with("metaconcept", new Grm.Concat
                    (c.sequence.subList(0, c.sequence.size()-2)));
            System.err.println("WARNING: metaconcept option ignored for "+r.rhs);
        }
        return r;
    }

    /** A symbol in an expanded rule, and which parameter its value is
     *  (or -1). */
    private record Elem(Symbol symbol, int param) { }

    /** Expand {@code grm} into the sequences of symbols it matches, with
     *  optional parts present and absent. */
    private List<List<Elem>> expand(Grm grm) {
        if (grm instanceof Grm.Terminal t)
            return List.of(List.of(new Elem(g.terminal(t.literal), -1)));
        if (grm instanceof Grm.Nonterminal nt)
            return List.of(List.of(new Elem(g.nonterminal(nt.ruleName),
                                            nt.param)));
        if (grm instanceof Grm.Alt a) {
            List<List<Elem>> result = new ArrayList<>();
            for (Grm alt : a.alternates)
                result.addAll(expand(alt));
            return result;
        }
        if (grm instanceof Grm.Concat c) {
            List<List<Elem>> result = List.of(List.of());
            for (Grm part : c.sequence) {
                List<List<Elem>> next = new ArrayList<>();
                for (List<Elem> pre : result)
                    for (List<Elem> post : expand(part)) {
                        List<Elem> l = new ArrayList<>(pre);
                        l.addAll(post);
                        next.add(l);
                    }
                result = next;
            }
            return result;
        }
        Grm.Mult m = (Grm.Mult) grm;
        if (m.type == Grm.Mult.Type.QUESTION) {
            List<List<Elem>> result = new ArrayList<>();
            result.add(List.of());
            result.addAll(expand(m.operand));
            return result;
        }
        // x+ and x*: a helper symbol for x+.  (Named parameters may not
        // repeat, so the helper's value doesn't matter.)
        Symbol rep = g.nonterminal("_rep"+(helpers++));
        for (List<Elem> seq : expand(m.operand)) {
            if (seq.isEmpty()) continue;
            List<Symbol> one = new ArrayList<>();
            one.add(rep);
            for (Elem e : seq) one.add(e.symbol());
            g.addRule(rep, one.subList(1, one.size()), kids -> null, 0,
                      "repeat");
            g.addRule(rep, one, kids -> null, 0, "repeat");
        }
        List<List<Elem>> result = new ArrayList<>();
        if (m.type == Grm.Mult.Type.STAR) result.add(List.of());
        result.add(List.of(new Elem(rep, -1)));
        return result;
    }

    // ---- the hand-written rules (antlr-v3.skel) ----

    private void rule(String lhs, String rhs, Grammar.Action action) {
        g.rule(lhs, rhs, action, 0);
    }
    private void literal(String lhs, String rhs, String value) {
        Expr e = Expr.literal(value);
        rule(lhs, rhs, kids -> e);
    }
    private void same(String lhs, String rhs) {
        rule(lhs, rhs, kids -> kids[0]);
    }
    private static Fraction f(Object o) { return (Fraction) o; }
    private static Expr arg0() { return new Expr("_arg", Expr.literal("0")); }

    private void addSkeleton() {
        // start, sequences, parentheses
        rule(START, "<anything_list>", kids -> kids[0]);
        rule("_calls", "<anything>", kids -> List.of((Expr) kids[0]));
        rule("_calls", "<_calls> ; <anything>", kids -> {
            @SuppressWarnings("unchecked")
            List<Expr> l = new ArrayList<>((List<Expr>) kids[0]);
            l.add((Expr) kids[2]);
            return l;
        });
        rule("anything_list", "<_calls>", kids -> {
            @SuppressWarnings("unchecked")
            List<Expr> l = (List<Expr>) kids[0];
            return l.size() > 1 ? new Expr("and", l) : l.get(0);
        });
        rule("parenthesized_anything", "( <anything_list> )", kids -> kids[1]);
        // closed calls, as BuildGrammars adds them
        same(SafePrecedence.ATOM, "<parenthesized_anything>");
        same(SafePrecedence.ATOM, "<leftable_anything>");
        same(SafePrecedence.ATOM, "<reversable_anything>");
        rule("concept", "<metaconcept_concept>", kids -> kids[0]);
        // people
        for (String s : new String[] { "genders", "heads_or_sides", "all", "none" })
            same("people", "<"+s+">");
        literal("heads_or_sides", "heads", "HEAD");
        literal("heads_or_sides", "sides", "SIDE");
        literal("box_select", "leads", "LEADER");
        literal("box_select", "leaders", "LEADER");
        literal("box_select", "trailers", "TRAILER");
        literal("box_select", "beaus", "BEAU");
        literal("box_select", "belles", "BELLE");
        literal("diamond_select", "points", "POINT");
        rule("two_select", "<head_or_side> <genders>",
             kids -> new Expr("and", (Expr) kids[0], (Expr) kids[1]));
        rule("two_select", "<center_or_end> <genders>",
             kids -> new Expr("and", (Expr) kids[0], (Expr) kids[1]));
        literal("two_select", "very centers", "VERY_CENTER");
        literal("two_select", "center two", "VERY_CENTER");
        literal("two_select", "outside two", "OUTSIDE_2");
        literal("six_select", "center six", "CENTER_6");
        literal("six_select", "outside six", "OUTSIDE_6");
        literal("center_or_end", "center", "CENTER");
        literal("center_or_end", "end", "END");
        literal("head_or_side", "head", "HEAD");
        literal("head_or_side", "side", "SIDE");
        same("genders", "<boys>");
        same("genders", "<girls>");
        literal("boys", "boys", "BOY");
        literal("boys", "men", "BOY");
        literal("girls", "girls", "GIRL");
        literal("girls", "ladies", "GIRL");
        for (String s : new String[] { "all", "everyone", "every one",
                                       "everybody", "every body" })
            literal("all", s, "ALL");
        for (String s : new String[] { "none", "no one", "nobody", "no body" })
            literal("none", s, "NONE");
        literal("wave_select", "centers", "CENTER");
        literal("wave_select", "ends", "END");
        for (String s : new String[] { "people", "wave_select", "two_select",
                                       "six_select", "box_select",
                                       "diamond_select" })
            same("anyone", "<"+s+">");
        // numbers
        rule("number", "<a_number>", kids -> Expr.literal(f(kids[0])));
        rule("number", "INT / INT",
             kids -> Expr.literal(f(kids[0]).divide(f(kids[2]))));
        rule("number", "INT INT / INT",
             kids -> Expr.literal(f(kids[1]).divide(f(kids[3])).add(f(kids[0]))));
        rule("number", "INT", kids -> Expr.literal(f(kids[0])));
        rule("a_number", "<a_digit> and <a_fraction>",
             kids -> f(kids[0]).add(f(kids[2])));
        same("a_number", "<a_digit>");
        same("a_number", "<a_fraction>");
        String[] digits = { "one", "two", "three", "four", "five", "six",
                            "seven", "eight", "nine" };
        for (int i = 0; i < digits.length; i++) {
            Fraction v = Fraction.valueOf(i + 1);
            rule(i < 2 ? "a_digit" : "a_digit_greater_than_two", digits[i],
                 kids -> v);
        }
        same("a_digit", "<a_digit_greater_than_two>");
        rule("fraction", "<a_fraction>", kids -> Expr.literal(f(kids[0])));
        rule("fraction", "INT / INT",
             kids -> Expr.literal(f(kids[0]).divide(f(kids[2]))));
        for (String one : new String[] { "a", "one" }) {
            Fraction half = Fraction.valueOf(1, 2), third = Fraction.valueOf(1, 3),
                quarter = Fraction.valueOf(1, 4);
            rule("a_fraction", one+" half", kids -> half);
            rule("a_fraction", one+" third", kids -> third);
            rule("a_fraction", one+" quarter", kids -> quarter);
        }
        Fraction twoThirds = Fraction.valueOf(2, 3),
            twoQuarters = Fraction.valueOf(2, 4),
            threeQuarters = Fraction.valueOf(3, 4);
        rule("a_fraction", "two thirds", kids -> twoThirds);
        rule("a_fraction", "two quarters", kids -> twoQuarters);
        rule("a_fraction", "three quarters", kids -> threeQuarters);
        // times
        rule("times", "<one_times>", kids -> Expr.literal(f(kids[0])));
        rule("one_times", "once and <a_fraction>",
             kids -> Fraction.ONE.add(f(kids[2])));
        rule("one_times", "twice", kids -> Fraction.valueOf(2));
        rule("one_times", "twice and <a_fraction>",
             kids -> Fraction.valueOf(2).add(f(kids[2])));
        rule("one_times", "<a_digit_greater_than_two> times", kids -> kids[0]);
        // (antlr-v3.skel dropped the fraction here: see Compare)
        rule("one_times", "<a_digit_greater_than_two> and <a_fraction> times",
             kids -> f(kids[0]).add(f(kids[2])));
        // metaconcepts
        rule("metaconcept_concept", "<metaconcept> <concept>",
             kids -> new Expr("_curry", (Expr) kids[0], (Expr) kids[1], arg0()));
        rule("metaconcept_concept", "<metaconcept> <anyone>",
             kids -> new Expr("_curry", (Expr) kids[0],
                              new Expr("_curry",
                                       Expr.literal("_designator concept"),
                                       (Expr) kids[1], arg0()),
                              arg0()));
        for (String rhs : new String[] { "<metaconcept> <times>",
                                         "<metaconcept> <fraction>",
                                         "<metaconcept> do <fraction>" }) {
            rule("metaconcept_concept", rhs, kids -> new Expr
                 ("_curry", (Expr) kids[0],
                  new Expr("_curry", Expr.literal("_fractional"),
                           (Expr) kids[kids.length-1], arg0()),
                  arg0()));
        }
    }

    // ---- helpers ----

    private static List<Rule> splitTopLevelAlt(Rule r) {
        List<Rule> l = new ArrayList<>(2);
        for (Grm alt : splitTopLevelAlt(SimplifyGrm.simplify(r.rhs), new ArrayList<>()))
            l.add(r.with(r.lhs, alt));
        return l;
    }
    private static List<Grm> splitTopLevelAlt(Grm g, List<Grm> l) {
        if (g instanceof Grm.Alt a)
            for (Grm alt : a.alternates) splitTopLevelAlt(alt, l);
        else
            l.add(g);
        return l;
    }
    private static List<Grm> seq(Grm g) {
        if (g instanceof Grm.Concat c) {
            List<Grm> l = new ArrayList<>();
            for (Grm gg : c.sequence) l.addAll(seq(gg));
            return l;
        }
        return List.of(g);
    }
    private static int highestParam(Grm g) {
        if (g instanceof Grm.Nonterminal nt) return nt.param;
        if (g instanceof Grm.Terminal) return -1;
        if (g instanceof Grm.Mult m) return highestParam(m.operand);
        List<Grm> l = (g instanceof Grm.Alt a) ? a.alternates
            : ((Grm.Concat) g).sequence;
        int max = -1;
        for (Grm gg : l) max = Math.max(max, highestParam(gg));
        return max;
    }
}
