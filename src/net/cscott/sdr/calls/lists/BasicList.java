package net.cscott.sdr.calls.lists;

import static net.cscott.sdr.calls.parser.CallFileLexer.PART;
import static net.cscott.sdr.util.Tools.foreach;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Dancer;
import net.cscott.sdr.calls.DancerPath;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.ExactRotation;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.FormationList;
import net.cscott.sdr.calls.FormationMatch;
import net.cscott.sdr.calls.MatcherList;
import net.cscott.sdr.calls.Position;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.Selector;
import net.cscott.sdr.calls.StandardDancer;
import static net.cscott.sdr.calls.StandardDancer.*;
import net.cscott.sdr.calls.TaggedFormation;
import net.cscott.sdr.calls.TimedFormation;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Comp;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.ast.In;
import net.cscott.sdr.calls.ast.Opt;
import net.cscott.sdr.calls.ast.OptCall;
import net.cscott.sdr.calls.ast.Part;
import static net.cscott.sdr.calls.ast.Part.Divisibility.*;
import net.cscott.sdr.calls.ast.Seq;
import net.cscott.sdr.calls.ast.SeqCall;
import net.cscott.sdr.calls.grm.Grm;
import net.cscott.sdr.calls.grm.Rule;
import net.cscott.sdr.calls.lists.C1List.ConcentricEvaluator;
import net.cscott.sdr.calls.lists.C1List.ConcentricType;
import net.cscott.sdr.calls.transform.AllButLastPart;
import net.cscott.sdr.calls.transform.Finish.PartSelectorCall;
import net.cscott.sdr.calls.transform.FirstPart;
import net.cscott.sdr.calls.transform.Fractional;
import net.cscott.sdr.util.Fraction;
import net.cscott.sdr.util.Point;

/**
 * The <code>BasicList</code> class contains complex call
 * and concept definitions which are on the 'basic' program.
 * Note that "simple" calls and concepts are defined in
 * the resource file at
 * <a href="doc-files/basic.calls"><code>net/cscott/sdr/calls/lists/basic.calls</code></a>;
 * this class contains only those definitions for which an
 * executable component is required.
 * @author C. Scott Ananian
 * @version $Id: BasicList.java,v 1.20 2009-02-05 06:13:31 cananian Exp $
 */
@Doctests
public abstract class BasicList {
    // hide constructor.
    private BasicList() { }

    private static abstract class BasicCall extends Call {
        private final String name;
        BasicCall(String name) { this.name = name; }
        @Override
        public final String getName() { return name; }
        @Override
        public final Program getProgram() { return Program.BASIC; }
        @Override
        public Rule getRule() { return null; }
        @Override
        public List<Expr> getDefaultArguments() {
            return Collections.emptyList();
        }
    }

    /** Simple combining concept. */
    public static final Call AND = new BasicCall("and") {
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size()>=1;
            List<SeqCall> l = foreach(args, Apply::new);
            return new Evaluator.Standard(new Seq(l));
        }
        @Override
        public int getMinNumberOfArguments() { return 1; }
        /** "A and B", at the lowest precedence; the priority of -1
         *  makes it the last resort, so "trade and roll" is
         *  {@code and roll(trade)} and "hinge and trade" is the call. */
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("<0=anything> and <1=anything>");
            return new Rule("anything", g, Fraction.valueOf(-30), -1,
                            List.of());
        }
    };

    /** Time readjustment. */
    public static final Call IN = new BasicCall("_in") {
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            Evaluator arg = args.get(1).evaluate(Evaluator.class, ds);
            // if this is a simple call, expand it directly
            Comp result;
            if (arg.hasSimpleExpansion())
                result = arg.simpleExpansion();
            // for complicated calls, use a Seq(Apply(...))
            else
                result = new Seq(new Apply(args.get(1)));
            return new Evaluator.Standard(new In(args.get(0), result));
        }
        @Override
        public int getMinNumberOfArguments() {
            return 2;
        }
    };

    // LEFT means 'do each part LEFT' but collisions are still resolved to
    // right hands. (opposed to MIRROR, where collisions are to left hands).
    /**
     * The "left" and "mirror" concepts.
     * @doc.test
     *  Trade circulate from right-hand waves is done as a "left" trade
     *  circulate, but half of one still leaves the centers in a
     *  right-hand miniwave:
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> ds = new DanceState(new DanceProgram(Program.A2), Formation.SQUARED_SET); undefined;
     *  js> Evaluator.parseAndEval(ds, "sides lead right", "step to a wave"); undefined;
     *  js> ds = ds.cloneAndClear(); undefined;
     *  js> Evaluator.parseAndEval(ds, "do 1/2 of trade circulate"); undefined;
     *  js> ds.currentFormation().toStringDiagram()
     *    2B>
     *  
     *    2G<
     *  
     *  1B^  3Gv  1G^  3Bv
     *  
     *              4G>
     *  
     *              4B<
     * @doc.test
     *  Half of a left pass thru from facing lines makes a left-hand tidal
     *  wave:
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> ds = new DanceState(new DanceProgram(Program.A2), Formation.SQUARED_SET); undefined;
     *  js> Evaluator.parseAndEval(ds, "heads pair off", "face in"); undefined;
     *  js> ds = ds.cloneAndClear(); undefined;
     *  js> Evaluator.parseAndEval(ds, "do half of a left pass thru"); undefined;
     *  js> ds.currentFormation().toStringDiagram()
     *  4Bv  4G^  3Gv  1B^  3Bv  1G^  2Gv  2B^
     */
    public static final Call LEFT = new BasicCall("left") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            // Left generally means mirror!
            Grm g = Grm.parse("left <0=leftable_anything>");
            return new Rule("anything", g, Fraction.TWO); // bind tight
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            // Generally left means mirror, not left!
            // Otherwise 'left pass thru' passes right shoulders (!)
            // Pass an additional argument if you "really" want left.
            assert args.size()==1 || args.size() == 2;
            return new LRMEvaluator(
                args.size()==1 ? LRMType.MIRROR : LRMType.LEFT, args.get(0)
            );
        }
    };

    public static final Call REVERSE = new BasicCall("reverse") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("reverse <0=reversable_anything>");
            return new Rule("anything", g, Fraction.TWO); // bind tight
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size()==1;
            return new LRMEvaluator(LRMType.REVERSE, args.get(0));
        }
    };

    /** Enumeration: left, reverse, or mirror. */
    public static enum LRMType { LEFT, MIRROR, REVERSE; }
    /** Evaluator for left, reverse, and mirror. */
    public static class LRMEvaluator extends Evaluator {
        private final LRMType which;
        private final Expr comp;
        public LRMEvaluator(LRMType which, Expr arg) {
            this.which = which;
            this.comp = arg;
        }
        @Override
        public Evaluator evaluate(DanceState ds) {
            // Under MIRROR, collisions resolve to right hands in the
            // mirrored formation, so to left hands once we mirror back.
            // Otherwise they resolve to left hands in the mirrored
            // formation, so still to right hands.
            boolean invertLeft = (which != LRMType.MIRROR);
            // Mirror the current formation.
            DanceState nds = ds.cloneAndClearWithTransform
                ((f, undo) -> f.mirror(invertLeft));
            // do the call in the mirrored formation, resolving its
            // collisions there.
            new Evaluator.Standard(new Seq(new Apply(this.comp))).evaluateAll(nds);
            // now re-mirror the resulting paths.
            for (Dancer d : nds.dancers()) {
                for (DancerPath dp : nds.movements(d)) {
                    ds.add(d, dp.mirror(invertLeft));
                }
            }
            // no more to evaluate
            return null;
        }
    };

    /**
     * Helper class to push a set of designated dancers, and clean up
     * the designated dancer stack after evaluating a call.
     */
    public static class DesignatedEvaluator extends Evaluator {
        private final Evaluator subEval;
        private final Set<Dancer> designated;
        public DesignatedEvaluator(Expr arg, Set<Dancer> designated) {
            // fetch the subcall, and wrap it with a "from: ANY" so that
            // the MetaEvaluator will apply the DESIGNATED tags to the
            // dance state's formation
            Comp wrapped =
                new Opt(new OptCall(Expr.literal("ANY"),
                                    new Seq(new Apply(arg))));
            this.subEval = new Evaluator.Standard(wrapped);
            this.designated = designated;
        }
        @Override
        public Evaluator evaluate(DanceState ds) {
            ds.pushDesignated(this.designated);
            // make an evaluator which will eventually
            // pop the designated dancers to clean up.
            return new Evaluator() {
                private Evaluator next = subEval;
                @Override
                public Evaluator evaluate(DanceState ds) {
                    this.next = next.evaluate(ds);
                    if (this.next == null) {
                        // we're finally done with the subcall!
                        // pop the designated
                        ds.popDesignated();
                        return null;
                    }
                    return this;
                }
            }.evaluate(ds);
        }
    }

    /**
     * The "with designated" concept saves the designated dancers (in the
     * {@link DanceState}) so that they can be referred to later in the call.
     * This is used for '&lt;anyone&gt; hop' and even for the humble
     * '&lt;anyone&gt; run'.
     * Takes at least two arguments; all except the last are tag names; dancers
     * who match any of these tags are saved as the 'designated' ones. (Note
     * that you can add 'DESIGNATED' as one of the tags in order to grow the
     * designated tag set after performing another match; not sure if that
     * would ever be necessary.)
     * @doc.test
     *  Show how this concept is used for 'designees run':
     *  js> importPackage(net.cscott.sdr.calls.ast)
     *  js> a1 = Expr.literal("_designees run")
     *  '_designees run
     *  js> a = new Apply(new Expr("_with designated", Expr.literal("boy"), a1))
     *  (Apply (Expr _with designated 'boy '_designees run))
     */
    public static final Call _WITH_DESIGNATED = new BasicCall("_with designated") {
        @Override
        public int getMinNumberOfArguments() { return 2; }

        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            // all but the last argument are names of tags
            assert args.size() >= 2;
            Expr sexpr = (args.size() == 2) ? args.get(0) :
                new Expr("OR", args.subList(0, args.size()-1));
            final Selector selector = sexpr.evaluate(Selector.class, ds);
            final Expr sub = args.get(args.size()-1);

            return new Evaluator() {
                @Override
                public Evaluator evaluate(DanceState ds) {
                    // get the current tagged formation, match, push
                    Formation f = ds.currentFormation();
                    TaggedFormation tf = TaggedFormation.coerce(f);
                    Set<Dancer> matched = selector.select(tf);

                    return new DesignatedEvaluator(sub, matched).evaluate(ds);
                }
            };
        }
    };

    /** Like the "concentric" concept, but no adjustment for ends.  What's
     *  usually meant by "centers X while the ends do Y". */
    public static final Call QUASI_CONCENTRIC = new BasicCall("_quasi concentric") {
        @Override
        public int getMinNumberOfArguments() { return 2; }
        @Override
        public Rule getRule() { return null; /* internal call */ }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            assert args.size() == 2 || args.size() == 3;
            Selector who  = (args.size()==3) ?
                args.get(2).evaluate(Selector.class, ds) : null;
            return new ConcentricEvaluator(args.get(0), args.get(1), who,
                                           ConcentricType.QUASI);
        }
    };

    // complex concept -- not sure correct program here?
    // XXX: support further subdivision of DOSADO 1 1/2 by allowing an
    //      integer argument to Part which specifies how many parts
    //      it should be considered as?
    /**
     * The "fractional" concept, without {@link #_WITH_HANDHOLD}: the
     * {@code _fractional} concept in
     * <a href="doc-files/basic.calls"><code>basic.calls</code></a>
     * wraps it, so that the dancers take hands at the end of the fraction.
     * @doc.test
     *  Evaluate TWICE DOSADO and the DOSADO 1 1/2.  Note that we prohibit
     *  further subdivision of the DOSADO 1 1/2.
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> importPackage(net.cscott.sdr.calls.ast)
     *  js> ds = new DanceState(new DanceProgram(Program.C4), Formation.SQUARED_SET); undefined;
     *  js> a1 = Expr.literal("_dosado")
     *  '_dosado
     *  js> a = new Expr("_fractional internal", Expr.literal("2"), a1)
     *  (Expr _fractional internal '2 '_dosado)
     *  js> BasicList._FRACTIONAL_INTERNAL.getEvaluator(ds, a.args).simpleExpansion()
     *  (Seq (Apply '_dosado) (Apply '_dosado))
     *  js> a = new Expr("_fractional internal", Expr.literal("1 1/2"), a1)
     *  (Expr _fractional internal '1 1/2 '_dosado)
     *  js> BasicList._FRACTIONAL_INTERNAL.getEvaluator(ds, a.args).simpleExpansion()
     *  (Seq (Part 'INDETERMINATE '1 (Seq (Apply '_dosado) (Part 'DIVISIBLE '1 (In (Expr _multiply num '1/2 '6) (Opt (From 'ANY (Seq (Part 'INDIVISIBLE '1 (Seq (Apply (Expr _maybe circle adjust '_mixed touch)))) (Part 'DIVISIBLE '1 (In (Expr _multiply num '1/3 '6) (Opt (From 'RH MINIWAVE (Seq (Prim 1, 1, none, 1, SASHAY_FINISH))))))))))))))
     */
    public static final Call _FRACTIONAL_INTERNAL =
        new BasicCall("_fractional internal") {
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            Fractional fv = new Fractional(ds); // visitor singleton
            boolean isDivisible = true;
            assert args.size()==2 : "wrong # of arguments: "+args;
            Fraction n = args.get(0).evaluate(Fraction.class, ds);
            Apply a = new Apply(args.get(1));
            if (n.compareTo(Fraction.ZERO) <= 0)
                throw new BadCallException("Non-positive fractions are not allowed");
            int whole = n.floor();
            List<SeqCall> l = new ArrayList<>(whole+1);
            // easy case: do the whole repetitions of the
            // call.
            for (int i=0; i<whole; i++)
                l.add(a);
            // now add the fraction, if there is one.
            // note this does not get wrapped in a PART:
            // we can't further fractionalize (say)
            // swing thru 1 1/2.
            n=n.subtract(Fraction.valueOf(whole));
            if (!Fraction.ZERO.equals(n)) {
                l.add(fv.visit(a, n));
                if (whole!=0)
                    isDivisible=false;
            }
            Comp result = new Seq(l);
            // OPTIMIZATION: SEQ(PART(c)) = c
            if (l.size()==1 && l.get(0).type==PART) {
                Part p = (Part) l.get(0);
                if (p.divisibility==DIVISIBLE)
                    result = p.child;
            } else if (!isDivisible)
                // we don't support subdivision of "swing thru 2 1/2"
                result = new Seq(new Part(INDETERMINATE, Fraction.ONE, result));
            return new Evaluator.Standard(result);
        }
        @Override
        public int getMinNumberOfArguments() { return 2; }
    };

    public static final Call _FIRST_PART = new PartSelectorCall
            ("_first part", Program.BASIC, null /* not on any list */) {
        @Override
        protected FirstPart getPartsVisitor(DanceState ds) {
            return new FirstPart(ds);
        }
    };
    public static final Call _ALL_BUT_LAST_PART = new PartSelectorCall
            ("_all but last part", Program.BASIC, null /* not on any list */) {
        @Override
        protected AllButLastPart getPartsVisitor(DanceState ds) {
            return new AllButLastPart(ds);
        }
    };

    /**
     * Take hands at the end of a call: drop the
     * {@link Position.Flag#NO_LEFT_HAND} and
     * {@link Position.Flag#NO_RIGHT_HAND} flags from the end of the last
     * movement each dancer makes during the call.  Used, for example, at
     * the end of a fraction: after "do half of a trade" from a wave, the
     * dancers take hands in the new wave.
     */
    public static final Call _WITH_HANDHOLD = new BasicCall("_with handhold") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size()==1;
            final Expr arg = args.get(0);
            return new Evaluator() {
                private Evaluator next = null;
                private Map<Dancer,Integer> moves = null;
                @Override
                public Evaluator evaluate(DanceState ds) {
                    if (this.moves == null) {
                        // first part: note how far each dancer has moved
                        this.moves = new HashMap<>();
                        for (Dancer d : ds.dancers())
                            moves.put(d, ds.movements(d).size());
                        this.next = new Apply(arg).evaluator(ds);
                    }
                    this.next = next.evaluate(ds);
                    if (this.next != null)
                        return this;
                    // we're done with the subcall: take hands
                    for (Dancer d : ds.dancers())
                        if (ds.movements(d).size() > moves.get(d))
                            ds.clearLastFlags(d, Position.Flag.NO_LEFT_HAND,
                                              Position.Flag.NO_RIGHT_HAND);
                    return null;
                }
            };
        }
    };

    /**
     * Don't take hands during a call: add the
     * {@link Position.Flag#NO_LEFT_HAND} and
     * {@link Position.Flag#NO_RIGHT_HAND} flags to the end of every
     * movement each dancer makes during the call, except the last.  The
     * dancers take hands as usual where the call ends.  This is the
     * inverse of {@link #_WITH_HANDHOLD}: it makes "pull by" into
     * "pass thru", and "right and left grand" into "weave the ring".
     * @doc.test Halfway through a pull by, the dancers hold hands in a wave;
     *  with no hands, they don't, as in a pass thru.  At the end, each
     *  couple takes hands:
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> importPackage(net.cscott.sdr.calls.ast)
     *  js> function hands(ds, t) {
     *    >   for (let d of ds.dancers()) {
     *    >     let h = ds.handholds(d, net.cscott.sdr.util.Fraction.valueOf(t));
     *    >     print(d + ": L=" + h.left() + " R=" + h.right());
     *    >   }
     *    > }
     *  js> ds = new DanceState(new DanceProgram(Program.C4),
     *    >                     FormationList.FACING_COUPLES.mapStd()); undefined;
     *  js> Evaluator.parseAndEval(ds, "pull by");
     *  js> hands(ds, 1)
     *  COUPLE 3 GIRL: L=COUPLE 1 GIRL R=COUPLE 1 BOY
     *  COUPLE 3 BOY: L=null R=COUPLE 1 GIRL
     *  COUPLE 1 BOY: L=null R=COUPLE 3 GIRL
     *  COUPLE 1 GIRL: L=COUPLE 3 GIRL R=COUPLE 3 BOY
     *  js> ds = new DanceState(new DanceProgram(Program.C4),
     *    >                     FormationList.FACING_COUPLES.mapStd()); undefined;
     *  js> comp = AstNode.valueOf("(Seq (Apply (Expr _no hands 'pull by)))");
     *  (Seq (Apply (Expr _no hands 'pull by)))
     *  js> new Evaluator.Standard(comp).evaluateAll(ds);
     *  js> hands(ds, 1)
     *  COUPLE 3 GIRL: L=null R=null
     *  COUPLE 3 BOY: L=null R=null
     *  COUPLE 1 BOY: L=null R=null
     *  COUPLE 1 GIRL: L=null R=null
     *  js> hands(ds, 2)
     *  COUPLE 3 GIRL: L=COUPLE 3 BOY R=null
     *  COUPLE 3 BOY: L=null R=COUPLE 3 GIRL
     *  COUPLE 1 BOY: L=null R=COUPLE 1 GIRL
     *  COUPLE 1 GIRL: L=COUPLE 1 BOY R=null
     */
    public static final Call _NO_HANDS = new BasicCall("_no hands") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size()==1;
            final Expr arg = args.get(0);
            return new Evaluator() {
                private Evaluator next = null;
                private Map<Dancer,Integer> moves = null;
                @Override
                public Evaluator evaluate(DanceState ds) {
                    if (this.moves == null) {
                        // first part: note how far each dancer has moved
                        this.moves = new HashMap<>();
                        for (Dancer d : ds.dancers())
                            moves.put(d, ds.movements(d).size());
                        this.next = new Apply(arg).evaluator(ds);
                    }
                    this.next = next.evaluate(ds);
                    if (this.next != null)
                        return this;
                    // we're done with the subcall: drop hands along the way
                    for (Dancer d : ds.dancers()) {
                        int last = ds.movements(d).size() - 1;
                        for (int i = moves.get(d); i < last; i++)
                            ds.addFlags(d, i, Position.Flag.NO_LEFT_HAND,
                                        Position.Flag.NO_RIGHT_HAND);
                    }
                    return null;
                }
            };
        }
    };

    /**
     * Adjust circle to its other orientation.  Used for 'circle choreography'
     * like allemande left, swing thru from an alamo ring, etc.
     *
     * @doc.test Basic application from a squared set/circle.
     *  js> importPackage(net.cscott.sdr.calls);
     *  js> importPackage(net.cscott.sdr.calls.ast);
     *  js> ds = new DanceState(new DanceProgram(Program.BASIC), Formation.SQUARED_SET); undefined;
     *  js> ds.currentFormation().toStringDiagram("|");
     *  |     3Gv  3Bv
     *  |
     *  |4B>            2G<
     *  |
     *  |4G>            2B<
     *  |
     *  |     1B^  1G^
     *  js> comp = AstNode.valueOf("(Seq (Apply '_circle adjust))");
     *  (Seq (Apply '_circle adjust))
     *  js> new Evaluator.Standard(comp).evaluateAll(ds);
     *  js> Breather.breathe(ds.currentFormation()).toStringDiagram("|");
     *  |     3GQ       3BL
     *  |
     *  |4BQ                 2GL
     *  |
     *  |
     *  |
     *  |4G7                 2B`
     *  |
     *  |     1B7       1G`
     *  js> new Evaluator.Standard(comp).evaluateAll(ds);
     *  js> Breather.breathe(ds.currentFormation()).toStringDiagram("|");
     *  |     3Gv  3Bv
     *  |
     *  |4B>            2G<
     *  |
     *  |4G>            2B<
     *  |
     *  |     1B^  1G^
     * @doc.test Works from non-squared O spots as well
     *  js> importPackage(net.cscott.sdr.calls);
     *  js> importPackage(net.cscott.sdr.calls.ast);
     *  js> ds = new DanceState(new DanceProgram(Program.BASIC), Formation.SQUARED_SET); undefined;
     *  js> comp = AstNode.valueOf("(Seq (Apply 'face out) (Apply '_circle adjust))");
     *  (Seq (Apply 'face out) (Apply '_circle adjust))
     *  js> new Evaluator.Standard(comp).evaluateAll(ds);
     *  js> Breather.breathe(ds.currentFormation()).toStringDiagram("|");
     *  |     3GL       3BQ
     *  |
     *  |4B7                 2G`
     *  |
     *  |
     *  |
     *  |4GQ                 2BL
     *  |
     *  |     1B`       1G7
     */
    public static final Call _CIRCLE_ADJUST = new BasicCall("_circle adjust") {
        @Override
        public int getMinNumberOfArguments() { return 0; }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            return new Evaluator() {
                @Override
                public Evaluator evaluate(DanceState ds) {
                    Formation f = ds.currentFormation();
                    /*
                     *    0 1
                     *  2     3
                     *  4     5
                     *    6 7
                     */
                    // moving one spot CW
                    int[] rOrder = new int[] { 1, 3, 0, 5, 2, 7, 4, 6 };
                    // some positions have to turn a corner
                    boolean[] rCorner= new boolean[]{ false, true, true, false,
                                                      false, true, true, false};
                    // match the O spots to get normalized formation
                    FormationMatch fm = MatcherList.O_SPOTS.match(f);
                    assert fm.meta.dancers().size() == 1;
                    Dancer metaD = fm.meta.dancers().iterator().next();
                    TaggedFormation from = fm.matches.get(metaD);
                    List<Dancer> sortedDancers = from.sortedDancers();
                    assert sortedDancers.size() == rOrder.length;
                    // the meta dancer is going to get an extra 1/8 rotation
                    Position mP = fm.meta.location(metaD)
                                         .turn(Fraction.valueOf(-1,8), false);
                    ExactRotation mR = (ExactRotation) mP.facing;
                    // now map every dancer to their new rotated formation
                    for (int i=0 ; i < sortedDancers.size() ; i++) {
                        Dancer d = sortedDancers.get(i);
                        Position fP = from.location(d);
                        // base position rotates one spot CW
                        Position tP = from.location
                                            (sortedDancers.get(rOrder[i]));
                        tP = fP.relocate(tP.x, tP.y, fP.facing);
                        // some dancers need to have facing dir turn the corner
                        if (rCorner[i])
                            tP = tP.relocatePreservingRot8
                              (tP.facing.add(Fraction.ONE_QUARTER));
                        // rotate whole formation 1/8
                        tP = tP.rotateAroundOrigin(mR);
                        // make a dancer path
                        DancerPath dp = new DancerPath
                            (f.location(d), tP, Fraction.ONE, null);
                        ds.add(d, dp);
                    }
                    return null;
                }
            };
        }
    };
    /**
     * This blends the first movement of the subcalls, including removing
     * the time taken by the first movement.
     */
    public static final Call _BLEND_FIRST_INTERNAL = new BasicCall("_blend first internal") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            return new BlendedEvaluator(args, BlendedEvaluator.Type.FIRST);
        }
    };
    /**
     * This blends the last movement of the subcalls, including removing
     * the time taken by the last movement.
     */
    public static final Call _BLEND_LAST_INTERNAL = new BasicCall("_blend last internal") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            return new BlendedEvaluator(args, BlendedEvaluator.Type.LAST);
        }
    };
    public static class BlendedEvaluator extends Evaluator {
        public static enum Type { FIRST, LAST };
        private final Expr subcall;
        private final Type type;
        public BlendedEvaluator(List<Expr> args, Type type) {
            assert args.size() == 1;
            this.subcall = args.get(0);
            this.type = type;
        }
        @Override
        public Evaluator evaluate(DanceState ds) {
            DanceState ds0 = ds.cloneAndClear();
            new Apply(this.subcall).evaluator(ds0).evaluateAll(ds0);
            // now blend!
            // find the time step we're going to blend
            List<TimedFormation> formations = ds0.formations();
            // XXX GRACEFULLY HANDLE NO BLENDING?
            // this might occur with concept application
            assert formations.size() >= 3 : "nothing to blend";
            Fraction blendTime=null, blendDuration=null;
            switch (type) {
            case FIRST -> blendTime = blendDuration = formations.get(1).time;
            case LAST -> {
                blendTime = formations.get(formations.size() - 2).time;
                blendDuration = formations.get(formations.size() - 1).time
                    .subtract(blendTime);
            }
            }
            ds0.splitTime(blendTime); // be sure paths end at this time
            // muck around with dancer paths in ds0
            for (Dancer d : ds0.dancers()) {
                boolean blended = false;
                Fraction time = Fraction.ZERO;
                for (Iterator<DancerPath> it = ds0.movements(d).iterator();
                     it.hasNext(); ) {
                    DancerPath dp = it.next();
                    time = time.add(dp.time);
                    if (time.equals(blendTime)) {
                        dp = blend(ds, d, blendDuration, dp, it.next());
                        blended = true;
                    }
                    ds.add(d, dp);
                }
                assert blended : d + " could not be blended at " + blendTime;
            }
            // no more to evaluate
            return null;
        }
        private DancerPath blend(DanceState ds, Dancer d, Fraction removeTime,
                                 DancerPath a, DancerPath b) {
            // easy case -- no facing direction change, just remove the
            // midpoint.
            DancerPath keep = (type == Type.FIRST) ? b : a;
            Fraction newTime = a.time.add(b.time).subtract(removeTime);
            if (a.from.facing.equals(a.to.facing) ||
                b.from.facing.equals(b.to.facing)) {
                return new DancerPath(a.from, b.to, newTime,
                                      keep.pointOfRotation,
                                      keep.flags);
            }
            // ok, we need to keep both, just alter the timings
            newTime = newTime.divide(Fraction.TWO);
            ds.add(d, new DancerPath(a.from, a.to, newTime,
                                     a.pointOfRotation, a.flags));
            return new DancerPath(b.from, b.to, newTime,
                                  b.pointOfRotation, b.flags);
        }
    };

    /** Used for 'scramble home' call. */
    public static final Call _SCRAMBLE_HOME = new BasicCall("_scramble home") {
        @Override
        public int getMinNumberOfArguments() { return 0; }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            return new Evaluator() {
                @Override
                public Evaluator evaluate(DanceState ds) {
                    Formation currentFormation = ds.currentFormation();
                    for (Dancer d : currentFormation.dancers()) {
                        if (!(d instanceof StandardDancer sd)) continue;
                        Position current = currentFormation.location(sd);
                        Position target = targetFormation.location(sd);
                        Fraction time = Fraction.ZERO;
                        DancerPath dp;

                        // roll if needed to face w/in 1/4 of proper direction.
                        ExactRotation curR = (ExactRotation) current.facing;
                        ExactRotation tarR = (ExactRotation) target.facing;
                        Fraction sweep = curR.minSweep(tarR);
                        if (sweep.abs().compareTo(Fraction.ONE_QUARTER) > 0) {
                            dp = rollToTarget(current, target);
                            ds.add(sd, dp);
                            current = dp.to;
                            curR = (ExactRotation) current.facing;
                            time = time.add(dp.time);
                        }

                        // odd special case: sometimes the 1/4-off rotations
                        // leaves the dancer initially walking *backwards*
                        // turn 1/4 more if necessary to prevent that.
                        dp = new DancerPath(current, target, Fraction.ONE,null);
                        Point initialTangent = dp.tangentStart();
                        if (!Point.ZERO.equals(initialTangent)) {
                            ExactRotation initialDir = ExactRotation.fromXY
                                (initialTangent.x, initialTangent.y);
                            sweep = curR.minSweep(initialDir);
                            if (sweep.abs().compareTo(Fraction.ONE_QUARTER)>0) {
                                dp = rollToTarget(current, target);
                                ds.add(sd, dp);
                                current = dp.to;
                                time = time.add(dp.time);
                            }
                        }

                        // now make a DancerPath for the rest of the distance
                        // travel speed is 1 unit/beat, so estimate appropriate
                        // path time based on distance to travel
                        Fraction dist2 = target.x.subtract(current.x).pow(2);
                        dist2 = dist2.add(target.y.subtract(current.y).pow(2));
                        double dist = Math.sqrt(dist2.doubleValue());
                        if (false)
                            time = Fraction.valueOf(Math.ceil(dist));
                        else {
                            // XXX using real times screws up breathing.  Use fixed
                            //     time for now.
                            time = Fraction.THREE.subtract(time);
                        }
                        dp = new DancerPath(current, target, time, null);
                        ds.add(sd, dp);
                    }
                    return null;
                }
                private DancerPath rollToTarget(Position current, Position target) {
                    ExactRotation curR = (ExactRotation) current.facing;
                    ExactRotation tarR = (ExactRotation) target.facing;
                    Fraction sweep = curR.minSweep(tarR);
                    // can't rotate more than 1/4 in each step.
                    if (sweep.compareTo(Fraction.ONE_QUARTER) > 0)
                        sweep = Fraction.ONE_QUARTER;
                    if (sweep.compareTo(Fraction.mONE_QUARTER) < 0)
                        sweep = Fraction.mONE_QUARTER;
                    Position newPos = current.turn(sweep, false);
                    return new DancerPath(current, newPos, Fraction.ONE, null);
                }
            };
        }
        final Formation targetFormation =
            FormationList.STATIC_SQUARE_FACING_OUT.mapStd
            (COUPLE_3_BOY, COUPLE_3_GIRL, COUPLE_4_GIRL, COUPLE_2_BOY);
    };
}
