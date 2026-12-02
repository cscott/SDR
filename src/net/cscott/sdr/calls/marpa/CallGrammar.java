package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.ExprFunc.EvaluationException;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.grm.Grm;
import net.cscott.sdr.calls.grm.Rule;
import net.cscott.sdr.calls.grm.SimplifyGrm;
import net.cscott.sdr.calls.marpa.Grammar.Action;
import net.cscott.sdr.calls.marpa.Grammar.Slot;
import net.cscott.sdr.calls.marpa.Grammar.Symbol;
import net.cscott.sdr.util.Fraction;

/**
 * Builds the {@link Grammar} for a {@link Program} from the
 * {@code spoken:} rules in the call lists, and the hand-written rules for
 * selectors, numbers, sequences and parentheses (which the ANTLR grammars
 * took from {@code antlr-v3.skel}).
 * <p>
 * The {@code spoken:} rules are used as written: there is one symbol,
 * {@code <anything>}, for a call, and the precedence of each rule
 * (normalized to a level, as {@code BuildGrammars} does) is left for the
 * {@link Forest} to rank parses by.  Concepts, supercalls and
 * metaconcepts are moved into the {@code <concept>} and
 * {@code <metaconcept>} symbols, and calls marked {@code LEFT} or
 * {@code REVERSE} into {@code <leftable_anything>} and
 * {@code <reversable_anything>}, as {@code BuildGrammars} does, so the
 * parses have the same values as the ANTLR parser's.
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

    private final Grammar g = new Grammar(ANYTHING);
    private int helpers = 0;
    private int highest;

    private CallGrammar(Program program) throws EvaluationException {
        // The spoken: rules of the calls in this program.
        List<CallRule> rules = new ArrayList<>();
        for (Call c : CallDB.INSTANCE.allCalls)
            if (c.getRule() != null && program.includes(c.getProgram()))
                for (Rule r : splitTopLevelAlt(c.getRule()))
                    rules.add(new CallRule(c, transform(r)));
        // Number the precedence levels, as BuildGrammars does.
        TreeSet<Fraction> precs = new TreeSet<>();
        for (CallRule cr : rules) precs.add(cr.rule.prec);
        Map<Fraction,Integer> level = new HashMap<>();
        for (Fraction f : precs) level.put(f, level.size());
        highest = precs.size();
        for (CallRule cr : rules) {
            int lvl = level.get(cr.rule.prec);
            if (cr.rule.prec.compareTo(Fraction.ZERO) == 0 &&
                highestParam(cr.rule.rhs) < 0)
                lvl = highest; // atoms bind tightest
            addCallRule(cr, lvl);
        }
        addSkeleton();
        g.setStart(g.nonterminal(START));
    }

    private record CallRule(Call call, Rule rule) { }

    /** Move concepts, supercalls and metaconcepts, and left- and
     *  reverse-able calls, to their own symbols, as BuildGrammars does. */
    private static Rule transform(Rule r) {
        if (r.options.contains(Rule.Option.LEFT) ||
            r.options.contains(Rule.Option.REVERSE)) {
            String lhs = r.options.contains(Rule.Option.LEFT) ?
                "leftable_anything" : "reversable_anything";
            r = new Rule(lhs, r.rhs, r.prec, r.options);
        }
        if (r.options.contains(Rule.Option.CONCEPT) ||
            r.options.contains(Rule.Option.SUPERCALL)) {
            if (r.rhs instanceof Grm.Concat c && c.sequence.size() > 1 &&
                c.sequence.get(c.sequence.size()-1) instanceof Grm.Nonterminal nt &&
                nt.ruleName.equals(ANYTHING) && nt.param == highestParam(r.rhs))
                return new Rule("concept", new Grm.Concat
                    (c.sequence.subList(0, c.sequence.size()-1)),
                    r.prec, r.options);
            System.err.println("WARNING: concept option ignored for "+r.rhs);
        }
        if (r.options.contains(Rule.Option.METACONCEPT)) {
            if (r.rhs instanceof Grm.Concat c && c.sequence.size() > 2 &&
                c.sequence.get(c.sequence.size()-2) instanceof Grm.Nonterminal n1 &&
                c.sequence.get(c.sequence.size()-1) instanceof Grm.Nonterminal n2 &&
                n1.ruleName.equals("concept") && n1.param == 0 &&
                n2.ruleName.equals(ANYTHING) && n2.param == 1)
                return new Rule("metaconcept", new Grm.Concat
                    (c.sequence.subList(0, c.sequence.size()-2)),
                    r.prec, r.options);
            System.err.println("WARNING: metaconcept option ignored for "+r.rhs);
        }
        return r;
    }

    /** Add the BNF rules for one call rule, at precedence level
     *  {@code lvl}. */
    private void addCallRule(CallRule cr, int lvl) throws EvaluationException {
        Rule r = cr.rule;
        Call c = cr.call;
        String name = c.getName();
        int numArgs = highestParam(r.rhs) + 1;
        boolean superCall = r.options.contains(Rule.Option.SUPERCALL) ||
            r.options.contains(Rule.Option.CONCEPT);
        // default arguments, as strings, as BuildGrammars does
        Expr[] defaults = new Expr[numArgs];
        List<Expr> defaultArgs = c.getDefaultArguments();
        for (int i = 0; i < numArgs && i < defaultArgs.size(); i++)
            if (defaultArgs.get(i) != null)
                defaults[i] = Expr.literal
                    (defaultArgs.get(i).evaluate(String.class, null));
        boolean suffix = r.rhs instanceof Grm.Concat cc &&
            cc.sequence.get(0) instanceof Grm.Nonterminal nt &&
            nt.ruleName.equals(ANYTHING) && r.lhs.equals(ANYTHING);
        Symbol lhs = g.nonterminal(r.lhs);
        for (List<Elem> seq : expand(r.rhs, true, true)) {
            if (seq.isEmpty()) {
                System.err.println("WARNING: empty spoken form for "+name);
                continue;
            }
            int[] params = new int[seq.size()];
            List<Symbol> rhs = new ArrayList<>(seq.size());
            List<Slot> slots = new ArrayList<>(seq.size());
            for (int i = 0; i < seq.size(); i++) {
                rhs.add(seq.get(i).symbol());
                slots.add(seq.get(i).slot());
                params[i] = seq.get(i).param();
            }
            Action action;
            if (numArgs == 0) {
                Expr lit = Expr.literal(name);
                action = kids -> lit;
            } else {
                action = kids -> {
                    Expr[] args = new Expr[numArgs];
                    for (int i = 0; i < kids.length; i++)
                        if (params[i] >= 0) args[params[i]] = (Expr) kids[i];
                    for (int i = 0; i < numArgs; i++)
                        if (args[i] == null) args[i] = defaults[i];
                    if (!superCall) return new Expr(name, args);
                    List<Expr> l = new ArrayList<>(numArgs + 2);
                    l.add(Expr.literal(name));
                    l.addAll(Arrays.asList(args));
                    l.add(new Expr("_arg", Expr.literal("0")));
                    return new Expr("_curry", l);
                };
            }
            g.addRule(lhs, rhs, slots, action, lvl, suffix,
                      name+": "+r.rhs);
        }
    }

    /** A symbol in an expanded rule: which parameter its value is (or
     *  -1), and its {@link Slot}. */
    private record Elem(Symbol symbol, int param, Slot slot) { }

    /** Expand {@code g} into the sequences of symbols it matches, with
     *  optional parts present and absent.  {@code left} and
     *  {@code right} say whether {@code g} is at the left or right edge of
     *  its rule, as {@code BuildGrammars.rewriteForPrec} computes it. */
    private List<List<Elem>> expand(Grm grm, boolean left, boolean right) {
        if (grm instanceof Grm.Terminal t) {
            return List.of(List.of(new Elem(g.terminal(t.literal), -1, Slot.NONE)));
        }
        if (grm instanceof Grm.Nonterminal nt) {
            Slot slot = Slot.NONE;
            if (nt.ruleName.equals(ANYTHING))
                slot = left ? Slot.LEFT : right ? Slot.RIGHT : Slot.MIDDLE;
            return List.of(List.of(new Elem(g.nonterminal(nt.ruleName),
                                            nt.param, slot)));
        }
        if (grm instanceof Grm.Alt a) {
            List<List<Elem>> result = new ArrayList<>();
            for (Grm alt : a.alternates)
                result.addAll(expand(alt, left, right));
            return result;
        }
        if (grm instanceof Grm.Concat c) {
            int n = c.sequence.size();
            List<List<Elem>> result = List.of(List.of());
            for (int i = 0; i < n; i++) {
                List<List<Elem>> part = expand(c.sequence.get(i),
                                               left && i == 0,
                                               right && i == n-1);
                List<List<Elem>> next = new ArrayList<>();
                for (List<Elem> pre : result)
                    for (List<Elem> post : part) {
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
            result.addAll(expand(m.operand, left, right));
            return result;
        }
        // x+ and x*: a helper symbol for x+.  (Named parameters may not
        // repeat, so the helper's value doesn't matter.)
        Symbol rep = g.nonterminal("_rep"+(helpers++));
        for (List<Elem> seq : expand(m.operand, false, false)) {
            if (seq.isEmpty()) continue;
            List<Symbol> one = new ArrayList<>();
            List<Slot> slots = new ArrayList<>();
            one.add(rep);
            slots.add(Slot.NONE);
            for (Elem e : seq) {
                one.add(e.symbol());
                slots.add(e.slot());
            }
            g.addRule(rep, one.subList(1, one.size()),
                      slots.subList(1, slots.size()), kids -> null,
                      highest, false, "repeat");
            g.addRule(rep, one, slots, kids -> null, highest, false, "repeat");
        }
        List<List<Elem>> result = new ArrayList<>();
        if (m.type == Grm.Mult.Type.STAR) result.add(List.of());
        result.add(List.of(new Elem(rep, -1, Slot.NONE)));
        return result;
    }

    // ---- the hand-written rules (antlr-v3.skel) ----

    /** Add a rule written as a string: {@code <name>} is a nonterminal,
     *  {@code INT} an integer, anything else a word. */
    private void rule(String lhs, String rhs, Action action) {
        List<Symbol> syms = new ArrayList<>();
        List<Slot> slots = new ArrayList<>();
        for (String w : rhs.trim().split("\\s+")) {
            if (w.startsWith("<") && w.endsWith(">"))
                syms.add(g.nonterminal(w.substring(1, w.length()-1)));
            else if (w.equals("INT"))
                syms.add(g.terminal(Token.INT));
            else
                syms.add(g.terminal(w));
            slots.add(Slot.NONE);
        }
        g.addRule(g.nonterminal(lhs), syms, slots, action, highest, false,
                  "skeleton: "+lhs);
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
        // bridges into <anything>, which bind tightest
        same(ANYTHING, "<parenthesized_anything>");
        same(ANYTHING, "<leftable_anything>");
        same(ANYTHING, "<reversable_anything>");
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
            l.add(new Rule(r.lhs, alt, r.prec, r.options));
        return l;
    }
    private static List<Grm> splitTopLevelAlt(Grm g, List<Grm> l) {
        if (g instanceof Grm.Alt a)
            for (Grm alt : a.alternates) splitTopLevelAlt(alt, l);
        else
            l.add(g);
        return l;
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
