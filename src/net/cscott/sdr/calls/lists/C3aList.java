package net.cscott.sdr.calls.lists;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Dancer;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.FormationList;
import net.cscott.sdr.calls.MatcherList;
import net.cscott.sdr.calls.Position;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.Rotation;
import net.cscott.sdr.calls.TaggedFormation;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Comp;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.ast.Opt;
import net.cscott.sdr.calls.ast.OptCall;
import net.cscott.sdr.calls.ast.Seq;
import net.cscott.sdr.calls.grm.Grm;
import net.cscott.sdr.calls.grm.Rule;
import net.cscott.sdr.calls.lists.A1List.SolidEvaluator;
import net.cscott.sdr.calls.lists.A1List.SolidMatch;
import net.cscott.sdr.calls.lists.A1List.SolidType;
import net.cscott.sdr.calls.lists.BasicList.DesignatedEvaluator;
import net.cscott.sdr.calls.lists.BasicList.LRMEvaluator;
import net.cscott.sdr.calls.lists.BasicList.LRMType;
import net.cscott.sdr.util.Fraction;
import net.cscott.sdr.util.Point;

import net.cscott.jdoctest.Doctests;

/**
 * The <code>C3aList</code> class contains complex call
 * and concept definitions which are on the 'C3A' program.
 * Note that "simple" calls and concepts are defined in
 * the resource file at
 * <a href="doc-files/c3a.calls"><code>net/cscott/sdr/calls/lists/c3a.calls</code></a>;
 * this class contains only those definitions for which an
 * executable component is required.
 * @author C. Scott Ananian
 */
@Doctests
public abstract class C3aList {
    // hide constructor.
    private C3aList() { }

    private static abstract class C3aCall extends Call {
        private final String name;
        C3aCall(String name) { this.name = name; }
        @Override
        public final String getName() { return name; }
        @Override
        public final Program getProgram() { return Program.C3A; }
        @Override
        public Rule getRule() { return null; }
        @Override
        public List<Expr> getDefaultArguments() {
            return Collections.emptyList();
        }
    }

    // note that precedence level makes "mirror swing thru and roll"
    // equivalent to "mirror (swing thru and roll)"
    // while "left swing thru and roll" is "(left swing thru) and roll".
    // XXX: is this right?
    public static final Call MIRROR = new C3aCall("mirror") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("mirror <0=anything>");
            return new Rule("anything", g, Fraction.ZERO, Rule.Option.CONCEPT);
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size()==1;
            return new LRMEvaluator(LRMType.MIRROR, args.get(0));
        }
    };

    public static final Call TANDEM_TWOSOME = new C3aCall("tandem twosome") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("tandem twosome <0=anything>");
            return new Rule("anything", g, Fraction.ZERO, Rule.Option.CONCEPT);
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size() == 1;
            return new SolidEvaluator(args.get(0), FormationList.TANDEM,
                                      SolidMatch.ALL, SolidType.TWOSOME);
        }
    };

    public static final Call COUPLES_TWOSOME = new C3aCall("couples twosome") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("couples twosome <0=anything>");
            return new Rule("anything", g, Fraction.ZERO, Rule.Option.CONCEPT);
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size() == 1;
            return new SolidEvaluator(args.get(0), FormationList.COUPLE,
                                      SolidMatch.ALL, SolidType.TWOSOME);
        }
    };

    public static final Call SIAMESE_TWOSOME = new C3aCall("siamese twosome") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("siamese twosome <0=anything>");
            return new Rule("anything", g, Fraction.ZERO, Rule.Option.CONCEPT);
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size() == 1;
            return new SolidEvaluator(args.get(0), "siamese",
                                      MatcherList.SIAMESE, SolidType.TWOSOME);
        }
    };

    public static final Call WITH_BIG_BLOCK = new C3aCall("_with big block") {
        private final Rotation EAST_WEST = Rotation.fromAbsoluteString("-");
        private final Rotation NORTH_SOUTH = Rotation.fromAbsoluteString("|");
        @Override
        public int getMinNumberOfArguments() { return 2; }
        @Override
        public Evaluator getEvaluator(DanceState ds, final List<Expr> args)
            throws EvaluationException {
            assert args.size() == 2;

            // return an evaluator which validates the big block spots,
            // designates the folks who should move in to make a 2x4,
            // does the evaluation, then designates the folks who should
            // move out so we can restore the formation.
            return new Evaluator() {
                @Override
                public Evaluator evaluate(DanceState ds) {
                    Formation f = ds.currentFormation();
                    // this should be a 4x4, with some dancers on outside.
                    Set<Dancer> insides = new LinkedHashSet<>();
                    Set<Dancer> outsides = new LinkedHashSet<>();
                    final Set<Point> spots = new LinkedHashSet<>();
                    for (Dancer d: f.sortedDancers()) {
                        Position p = f.location(d);
                        Fraction fx =
                            p.x.add(Fraction.THREE).divide(Fraction.TWO);
                        Fraction fy =
                            p.y.add(Fraction.THREE).divide(Fraction.TWO);
                        int x = fx.intValue(), y = fy.intValue(), amt;
                        if (fx.getDenominator() != 1 ||
                            fy.getDenominator() != 1 ||
                            (x < 0) || (x > 3) || (y < 0) || (y > 3)) {
                            throw new BadCallException
                                ("Not in 4x4 for big block");
                        }
                        if (EAST_WEST.includes(p.facing)) {
                            amt = x;
                        } else if (NORTH_SOUTH.includes(p.facing)) {
                            amt = y;
                        } else {
                            throw new BadCallException
                                ("Bad facing direction for big block");
                        }
                        if (amt == 0 || amt == 3) {
                            outsides.add(d);
                        } else {
                            insides.add(d);
                        }
                        spots.add(p.toPoint());
                    }
                    if (outsides.isEmpty()) {
                        throw new BadCallException("No outsides for big block");
                    }
                    if (insides.isEmpty()) {
                        throw new BadCallException("No insides for big block");
                    }
                    final Evaluator restoreEval = new Evaluator() {
                        @Override
                        public Evaluator evaluate(DanceState ds) {
                            Formation f = ds.currentFormation();
                            // this should be a 2x4
                            Set<Dancer> newOutsides=new LinkedHashSet<>();
                            for (Dancer d: f.sortedDancers()) {
                                Position p = f.location(d);
                                if (!spots.contains(p.toPoint()))
                                    newOutsides.add(d);
                            }
                            return new DesignatedEvaluator
                                (args.get(1), newOutsides).evaluate(ds);
                        }
                    };
                    final Evaluator checkEval = new Evaluator() {
                        @Override
                        public Evaluator evaluate(DanceState ds) {
                            Formation f = ds.currentFormation();
                            // check that final formation matches spots
                            for (Dancer d: f.sortedDancers()) {
                                Position p = f.location(d);
                                if (!spots.contains(p.toPoint()))
                                    throw new BadCallException
                                        ("Can't restore big block spots");
                            }
                            return null; // ok!
                        }
                    };
                    return new EvaluatorChain
                        (new DesignatedEvaluator(args.get(0), outsides),
                         restoreEval, checkEval).evaluate(ds);
                }
            };
        }
    };
}
