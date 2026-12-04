package net.cscott.sdr.calls.lists;

import static net.cscott.sdr.util.Tools.l;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.Breather;
import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Dancer;
import net.cscott.sdr.calls.DancerPath;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.ExactRotation;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.FormationList;
import net.cscott.sdr.calls.Matcher;
import net.cscott.sdr.calls.MatcherList;
import net.cscott.sdr.calls.NoMatchException;
import net.cscott.sdr.calls.Position;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.Rotation;
import net.cscott.sdr.calls.Selector;
import net.cscott.sdr.calls.TaggedFormation;
import net.cscott.sdr.calls.TaggedFormation.Tag;
import net.cscott.sdr.calls.TimedFormation;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.grm.Grm;
import net.cscott.sdr.calls.grm.Rule;
import net.cscott.sdr.calls.lists.A1List.SolidEvaluator;
import net.cscott.sdr.calls.lists.A1List.SolidMatch;
import net.cscott.sdr.calls.lists.A1List.SolidType;
import net.cscott.sdr.calls.transform.Finish;
import net.cscott.sdr.calls.transform.Finish.PartSelectorCall;
import net.cscott.sdr.util.Box;
import net.cscott.sdr.util.Fraction;
import net.cscott.sdr.util.Point;

import net.cscott.jdoctest.Doctests;

/**
 * The <code>C1List</code> class contains complex call
 * and concept definitions which are on the 'C1' program.
 * Note that "simple" calls and concepts are defined in
 * the resource file at
 * <a href="doc-files/c1.calls"><code>net/cscott/sdr/calls/lists/c1.calls</code></a>;
 * this class contains only those definitions for which an
 * executable component is required.
 * @author C. Scott Ananian
 */
@Doctests
public abstract class C1List {
    // hide constructor.
    private C1List() { }

    private static abstract class C1Call extends Call {
        private final String name;
        C1Call(String name) { this.name = name; }
        @Override
        public final String getName() { return name; }
        @Override
        public final Program getProgram() { return Program.C1; }
        @Override
        public List<Expr> getDefaultArguments() {
            return Collections.emptyList();
        }
    }

    /** The "finish" concept.
     * @doc.test
     *  Evaluate FINISH SWING THRU.
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> importPackage(net.cscott.sdr.calls.ast)
     *  js> ds = new DanceState(new DanceProgram(Program.C1), Formation.FOUR_SQUARE); undefined;
     *  js> a1 = Expr.literal("swing thru")
     *  'swing thru
     *  js> a = new Expr("finish", a1)
     *  (Expr finish 'swing thru)
     *  js> C1List.FINISH.getEvaluator(ds, a.args).simpleExpansion()
     *  (Seq (Part 'DIVISIBLE '1 (Opt (From 'ANY (Seq (Part 'DIVISIBLE '1 (Opt (From 'ANY (Seq (Apply (Expr _those who can turn left not grand '1/2)))))))) (From 'ANY (Seq (Part 'DIVISIBLE '1 (Seq (Part 'DIVISIBLE '1 (Opt (From 'ANY (Seq (Apply (Expr _those who can turn left not grand '1/2)))))))))))))
     * @doc.test
     *  Evaluate FINISH RECYCLE.
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> importPackage(net.cscott.sdr.calls.ast)
     *  js> ds = new DanceState(new DanceProgram(Program.C1), Formation.FOUR_SQUARE); undefined;
     *  js> Evaluator.parseAndEval(ds, "touch 1/2")
     *  js> a = new Expr("finish", Expr.literal("recycle"))
     *  (Expr finish 'recycle)
     *  js> C1List.FINISH.getEvaluator(ds, a.args).simpleExpansion()
     *  (Opt (From 'ANY (Seq (Part 'DIVISIBLE '2 (Opt (From 'ANY (Seq (Apply (Expr _box counter rotate '1/4)) (Apply 'roll))))))))
     */
    public static final Call FINISH = new PartSelectorCall
            ("finish", Program.C1, "finish (a|an)? <0=anything>") {
        @Override
        protected Finish getPartsVisitor(DanceState ds) {
            return new Finish(ds);
        }
    };

    public static final Call TANDEM = new C1Call("tandem") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("tandem <0=anything>");
            return new Rule("anything", g, Fraction.ZERO, Rule.Option.CONCEPT);
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size() == 1;
            return new SolidEvaluator(args.get(0), FormationList.TANDEM,
                                      SolidMatch.ALL, SolidType.SOLID);
        }
    };

    /** Do a call with each match of a matcher as a solid, as
     *  {@link #TANDEM} does with tandems.  The arguments are the name of
     *  the solid (for error messages), the matcher, and the call.  Dancers
     *  left unmatched dance as individuals: with
     *  {@code only(DESIGNATED, TANDEM)} as the matcher, this is
     *  "&lt;anyone&gt; are tandem".
     *  @see MatcherList#_ONLY */
    public static final Call DESIGNATED_SOLID = new C1Call("_designated solid") {
        @Override
        public int getMinNumberOfArguments() { return 3; }
        @Override
        public Rule getRule() { return null; /* internal call */ }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args)
            throws EvaluationException {
            assert args.size() == 3;
            String name = args.get(0).evaluate(String.class, ds);
            Matcher solidMatcher = args.get(1).evaluate(Matcher.class, ds);
            return new SolidEvaluator(args.get(2), name, solidMatcher,
                                      SolidType.SOLID);
        }
    };

    public static final Call SIAMESE = new C1Call("siamese") {
        @Override
        public int getMinNumberOfArguments() { return 1; }
        @Override
        public Rule getRule() {
            Grm g = Grm.parse("siamese <0=anything>");
            return new Rule("anything", g, Fraction.ZERO, Rule.Option.CONCEPT);
        }
        @Override
        public Evaluator getEvaluator(DanceState ds, List<Expr> args) {
            assert args.size() == 1;
            return new SolidEvaluator(args.get(0), "siamese",
                                      MatcherList.SIAMESE, SolidType.SOLID);
        }
    };

    public static final Call CONCENTRIC = new C1Call("_concentric") {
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
                                           ConcentricType.CONCENTRIC);
        }
    };

    /**
     * Quasi-concentric variant that doesn't breathe ends in; this allows
     * us to do "ends o circulate", for example.
     * @doc.test
     *  js> importPackage(net.cscott.sdr.calls)
     *  js> importPackage(net.cscott.sdr.calls.ast)
     *  js> ds = new DanceState(new DanceProgram(Program.C2),
     *    >                     FormationList.LINES_FACING_OUT.mapStd([]));
     *    > a = new Expr("_o concentric",
     *    >              Expr.literal("nothing"), Expr.literal("press in"));
     *  (Expr _o concentric 'nothing 'press in)
     *  js> C1List.O_CONCENTRIC.getEvaluator(ds, a.args).evaluateAll(ds);
     *    > ds.currentFormation().toStringDiagram("|");
     *  |1B^  2G^
     *  |
     *  |1G^  2B^
     *  |
     *  |4Bv  3Gv
     *  |
     *  |4Gv  3Bv
     */
    public static final Call O_CONCENTRIC = new C1Call("_o concentric") {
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
                                           ConcentricType.O);
        }
    };

    public static final Call CROSS_CONCENTRIC = new C1Call("_cross concentric") {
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
                                           ConcentricType.CROSS);
        }
    };

    /** Variant of 'concentric' to do. */
    public static enum ConcentricType { QUASI, CONCENTRIC, CROSS, O };
    /** Evaluator for concentric and quasi-concentric. */
    public static class ConcentricEvaluator extends Evaluator {
        private final Expr centersPart, endsPart;
        private final ConcentricType which;
        private final Selector who;
        private static final Rotation NORTHSOUTH =
                Rotation.fromAbsoluteString("|");
        private static final boolean DEBUG = false;
        private static final Selector CENTER = new Selector() {
            @Override
            public Set<Dancer> select(TaggedFormation tf) {
                return tf.tagged(Tag.CENTER);
            }
        };
        public ConcentricEvaluator(Expr centersPart, Expr endsPart,
                                   Selector who, ConcentricType which) {
            this.centersPart = centersPart;
            this.endsPart = endsPart;
            this.which = which;
            this.who = (who != null) ? who : CENTER;
        }
        @Override
        public Evaluator evaluate(DanceState ds) {
            // step 1: pull out the centers/ends
            TaggedFormation tagged = TaggedFormation.coerce(ds.currentFormation());
            Set<Dancer> centerDancers = who.select(tagged);
            Set<Dancer> endDancers = new HashSet<>(tagged.dancers());
            endDancers.removeAll(centerDancers); // all those who aren't CENTERs
            if (centerDancers.isEmpty())
                throw new BadCallException("No centers!");
            if (endDancers.isEmpty())
                throw new BadCallException("Everyone is a center!");
            // unrotate a 1/8-off formation so that its axes make sense;
            // rotate the merged result back at the end.
            ExactRotation rot = tagged.isOneEighthRotated() ?
                ExactRotation.ONE_EIGHTH : ExactRotation.ZERO;
            Formation f = tagged.rotate(rot);
            Formation centerF = f.select(centerDancers).onlySelected();
            Formation endF = f.select(endDancers).onlySelected();
            int endAspect = endF.bounds().width()
                                .compareTo(endF.bounds().height());
            if (endAspect == 0)
                endAspect = centerF.bounds().width()
                    .compareTo(centerF.bounds().height());
            boolean isWide = endAspect > 0;
            // an end beyond the centers on just one axis thinks it's the end
            // of a line if it faces across that axis, and of a column if it
            // faces along it.  (The points of twin diamonds are ends of
            // lines: as if the centers of the diamonds were to hinge.)
            Map<Dancer,Boolean> beyondX = beyondX(f, centerF, endDancers);
            // other "eventual ends" go by the long axis of the setup.  (If it
            // doesn't have one, use the eventual ends' own long axis.)  When
            // doing CROSS concentric, the centers check their own long axis
            // first, then the setup's, then the outsides'.
            List<Formation> axisOrder =
                (which == ConcentricType.CROSS) ? l(centerF, f, endF) :
                l(f, endF);
            boolean setupWide = false;
            for (Formation af : axisOrder) {
                int aspect = af.bounds().width().compareTo(af.bounds().height());
                if (aspect != 0) { setupWide = aspect > 0; break; }
            }
            // for each eventual end, whether it ends up beside the centers
            // (rather than above or below them).  Quasi concentric doesn't
            // use the concentric rules: an end beyond the centers on just
            // one axis slides in or out along it.
            Map<Dancer,Boolean> slideX = (which == ConcentricType.QUASI) ?
                beyondX : new HashMap<>();
            // do the call in each separate formation.
            // (breathe to eliminate space left by centers in end formation,
            // and to close up the centers as well)
            centerF = Breather.breathe(centerF);
            if (which != ConcentricType.O)
                // XXX replace with expandO to preserve phantom spots?
                endF = Breather.breathe(endF);
            else
                // breathe out O to ensure there's a 2x2 inside
                endF = expandO(endF, insideBox(endF), centerNominalBox);
            DanceState centerS = ds.cloneAndClear(centerF);
            DanceState endS = ds.cloneAndClear(endF);
            if (DEBUG) {
                System.err.println("CENTER\n"+centerF.toStringDiagram());
                System.err.println("END\n"+endF.toStringDiagram());
            }
            TreeSet<Fraction> moments = new TreeSet<>();
            new Apply(this.centersPart).evaluator(centerS).evaluateAll(centerS);
            Fraction endTime = centerS.currentTime();
            Fraction lastMovement = centerS.lastMovement();
            for (TimedFormation tf: centerS.formations())
                if (tf.time.compareTo(lastMovement) <= 0)
                    moments.add(tf.time);
            // in CROSS, have the ends wait until the centers are done
            Fraction endsOffset = Fraction.ZERO;
            if (which==ConcentricType.CROSS) {
                endsOffset = endTime;
                endS.syncDancers(endsOffset);
            }
            new Apply(this.endsPart).evaluator(endS).evaluateAll(endS);
            endTime = Fraction.max(endTime, endS.currentTime());
            lastMovement = endS.lastMovement();
            for (TimedFormation tf: endS.formations())
                if (tf.time.compareTo(lastMovement) <= 0)
                    moments.add(tf.time);
            moments.add(endTime);
            for (DanceState nds: l(centerS, endS)) {
                // add back any standing around at the end
                nds.syncDancers(endTime);
            }
            // "Do nothing" movements are divisible; for better breathing,
            // split them up at every 'moment'
            for (DanceState nds: l(centerS, endS))
                for (Fraction time : moments)
                    nds.splitTime(time);

            // A1. if the new outside formation is a 1x4, the long axis can
            //     only go one way
            // A2. if the new outside formation is a diamond, single 1/4 tag,
            //     or single 3/4 (generalized single 1/4 tag spots), the pieces
            //     are distributed like the points of a galaxy
            // ... this seems to work fine as is, we don't need to futz with
            //     isWide for this.

            // B1. if the outside call starts and ends in a 2x2 then
            //     lines to lines / columns to columns
            // B2. if it doesn't start in a 2x2 but ends in a 2x2, then
            //     opposite elongation rule applies.
            Formation axisStartF = endF, axisEndF = endS.currentFormation();
            if (which == ConcentricType.CROSS) {
                axisStartF = centerF; axisEndF = centerS.currentFormation();
            }
            if (which != ConcentricType.QUASI &&
                which != ConcentricType.O &&
                matches(MatcherList._2_X2, axisEndF) /* ends in 2x2 */) {
                if (matches(MatcherList._2_X2, axisStartF)/* starts in 2x2 */) {
                    // evaluated individually for every dancer, since
                    // the ends may be T-boned.
                    // wide && facing n/s = lines
                    // (!wide) && facing e/w = lines
                    for (Dancer d : axisEndF.dancers()) {
                        boolean startLines = NORTHSOUTH.includes
                            (axisStartF.location(d).facing) ^
                            !(which == ConcentricType.CROSS ? setupWide :
                              beyondX.getOrDefault(d, setupWide));
                        slideX.put(d, NORTHSOUTH.includes
                                   (axisEndF.location(d).facing) ^
                                   !startLines);
                    }
                    isWide = slideX.get(axisEndF.sortedDancers().get(0));
                } else {
                    // opposite elongation rule: the setup's long axis
                    // changes by 90 degrees
                    isWide = !setupWide;
                }
            }

            // hard part! Merge the resulting dancer paths.
            // XXX this is largely cut-and-paste from MetaEvaluator; we should
            //     refactor out the common code.

            // go through all the moments in time, constructing an appropriately
            // breathed formation.
            TreeMap<Fraction,Formation> merged =
                new TreeMap<>();
            boolean isO = (which==ConcentricType.O);
            for (Fraction t : moments) {
                boolean isCross = (which==ConcentricType.CROSS &&
                                   t.compareTo(endsOffset) >=0);
                // only close up the ends once everyone is done: while the
                // centers are still moving, an end which leaves a gap now
                // may be passing them later in its path
                boolean fillGaps = t.equals(endTime);
                Formation mergeF = merge(centerS.formationAt(t),
                                         endS.formationAt(t),
                                         isWide, isCross, isO, fillGaps,
                                         slideX);
                merged.put(t, mergeF.rotate(rot.negate()));
            }
            // okay, now go through the individual dancer paths, adjusting the
            // 'to' and 'from' positions to match breathed.
            for (DanceState nds : l(centerS, endS)) {
                for (Dancer d : nds.dancers()) {
                    Fraction t = Fraction.ZERO;
                    for (DancerPath dp : nds.movements(d)) {
                        // a "do nothing" may end at a time which isn't one
                        // of our moments (a trailing "do nothing", or the ends
                        // waiting in CROSS): use the latest moment.
                        Position nfrom = merged.floorEntry(t).getValue()
                            .location(d);
                        t = t.add(dp.time);
                        Position nto = merged.floorEntry(t).getValue()
                            .location(d);
                        DancerPath ndp = dp.translate(nfrom, nto);
                        ds.add(d, ndp);
                    }
                }
            }
            // dancers should all be in sync at this point.
            // no more to evaluate
            return null;
        }
        private static boolean matches(Matcher m, Formation f) {
                try {
                    m.match(f);
                    return true; // yes it matches
                } catch (NoMatchException nme) {
                    return false;
                }
            }
        /** For each of the given ends who lies beyond the centers'
         *  positions on exactly one axis, whether that axis is x. */
        private static Map<Dancer,Boolean> beyondX(Formation f,
                                                   Formation centers,
                                                   Set<Dancer> ends) {
            // bounds() leaves room for the dancers themselves; take it off
            Box b = centers.bounds();
            Point ONE = new Point(Fraction.ONE, Fraction.ONE);
            Point ll = b.ll.add(ONE), ur = b.ur.subtract(ONE);
            Map<Dancer,Boolean> result = new HashMap<>();
            for (Dancer d : ends) {
                Position p = f.location(d);
                boolean x = p.x.compareTo(ll.x) < 0 || p.x.compareTo(ur.x) > 0;
                boolean y = p.y.compareTo(ll.y) < 0 || p.y.compareTo(ur.y) > 0;
                if (x != y)
                    result.put(d, x);
            }
            return result;
        }
        private static Formation merge(Formation center, Formation end, boolean isWide, boolean isCross, boolean isO, boolean fillGaps, Map<Dancer,Boolean> beyondX) {
            // recurse to deal with wide/cross flags.
            if (isCross)
                return merge(end, center, isWide, !isCross, isO, fillGaps,
                             beyondX);
            if (!isWide && !isO) {
                Map<Dancer,Boolean> beyondY = new HashMap<>();
                beyondX.forEach((d, x) -> beyondY.put(d, !x));
                return merge(center.rotate(ExactRotation.ONE_QUARTER),
                             end.rotate(ExactRotation.ONE_QUARTER),
                             !isWide, isCross, isO, fillGaps, beyondY)
                       .rotate(ExactRotation.mONE_QUARTER);
            }
            // XXX do we need to breathe the center/end formations here?
            return mergeWide(center, end, isO, fillGaps, beyondX);
        }
        // nominal side of "centers" in o concentric
        private static final Box centerNominalBox =
            new Box(new Point(Fraction.mTWO, Fraction.mTWO),
                    new Point(Fraction.TWO, Fraction.TWO));
        private static Formation mergeWide(Formation center, Formation end,
                                           boolean isO, boolean fillGaps,
                                           Map<Dancer,Boolean> beyondX) {
            Map<Dancer,Position> location = new HashMap<>();
            for (Dancer d : center.dancers())
                location.put(d, center.location(d));
            Box centerBounds = center.bounds();
            Box endInsideBox = insideBox(end);
            Map<Dancer,Boolean> slid = new HashMap<>();
            if (isO)
                centerBounds = centerBounds.union(centerNominalBox);
            for (Dancer d : end.dancers()) {
                Position p = end.location(d);
                Fraction nx = p.x, ny = p.y;
                if (p.x.equals(Fraction.ZERO) && p.y.equals(Fraction.ZERO))
                    throw new BadCallException("Outside dancer ends up at origin!");
                if (isO) {
                    // We nominally work to spots, but consider "do 1/2 of
                    // a bits and pieces" from columns.  In addition, some
                    // of our animations result in intermediate positions
                    // within the center 4 -- for example, the "O" concept
                    // breathes in to an undistorted column, does the call,
                    // then breathes out.
                    // So ensure that outside positions are outside
                    // max(2x2, center bounds).
                    location.put(d, expandO(p, endInsideBox,
                                            centerNominalBox, centerBounds));
                    continue;
                }
                // (no sliding along an axis you're centered on)
                boolean slideX = beyondX.getOrDefault
                    (d, !p.x.equals(Fraction.ZERO));
                if (slideX ? p.x.equals(Fraction.ZERO) :
                             p.y.equals(Fraction.ZERO))
                    slideX = !slideX;
                // the centers go in the empty space between this end and
                // the center of the end formation (as for the points of a
                // diamond, or "star like" ends at (+/-2,0) (0,+/-2))
                if (!slideX) {
                    Fraction empty = fillGaps ?
                        emptyToward(end, p.y, false) : Fraction.ZERO;
                    ny = (p.y.compareTo(Fraction.ZERO) < 0) ?
                        ny.add(centerBounds.ll.y).add(empty) :
                        ny.add(centerBounds.ur.y).subtract(empty);
                } else {
                    Fraction empty = fillGaps ?
                        emptyToward(end, p.x, true) : Fraction.ZERO;
                    nx = (p.x.compareTo(Fraction.ZERO) < 0) ?
                        nx.add(centerBounds.ll.x).add(empty) :
                        nx.add(centerBounds.ur.x).subtract(empty);
                }
                location.put(d, p.relocatePreservingRot8(nx, ny));
                slid.put(d, slideX);
            }
            // the centers may also have grown along the other axis (as
            // the very centers of twin diamonds do after a shazam): move
            // the ends on that side out of their way.
            for (boolean alongX : new boolean[] { true, false })
                for (int side : new int[] { -1, 1 })
                    clear(location, slid, centerBounds,
                          alongX, side);
            return new Formation(location);
        }
        /** Moves the ends (the dancers in {@code slid}) on the given
         *  side of the x (if {@code alongX}) or y axis out along it until
         *  none of those which slid along the other axis overlaps
         *  {@code centerBounds}. */
        private static void clear(Map<Dancer,Position> location,
                                  Map<Dancer,Boolean> slid,
                                  Box centerBounds,
                                  boolean alongX, int side) {
            Fraction shift = Fraction.ZERO;
            for (Dancer d : slid.keySet()) {
                Position p = location.get(d);
                Fraction along = alongX ? p.x : p.y, across = alongX ? p.y : p.x;
                Fraction lo = alongX ? centerBounds.ll.y : centerBounds.ll.x;
                Fraction hi = alongX ? centerBounds.ur.y : centerBounds.ur.x;
                if (slid.get(d) == alongX || along.compareTo(Fraction.ZERO) != side ||
                    across.subtract(Fraction.ONE).compareTo(hi) >= 0 ||
                    across.add(Fraction.ONE).compareTo(lo) <= 0)
                    continue; // not beside the centers on this side
                Fraction edge = side > 0 ?
                    (alongX ? centerBounds.ur.x : centerBounds.ur.y) :
                    (alongX ? centerBounds.ll.x : centerBounds.ll.y).negate();
                shift = Fraction.max(shift, edge.add(Fraction.ONE)
                                                .subtract(along.abs()));
            }
            if (shift.compareTo(Fraction.ZERO) <= 0) return;
            Fraction delta = side > 0 ? shift : shift.negate();
            for (Dancer d : slid.keySet()) {
                Position p = location.get(d);
                if ((alongX ? p.x : p.y).compareTo(Fraction.ZERO) != side)
                    continue;
                location.put(d, alongX ?
                             p.relocatePreservingRot8(p.x.add(delta), p.y) :
                             p.relocatePreservingRot8(p.x, p.y.add(delta)));
            }
        }
        /** How much empty space the given formation leaves between the
         *  origin and its dancers on the x axis (if <code>alongX</code>)
         *  or the y axis, on the side of the origin given by the sign of
         *  <code>side</code>.  Zero if no dancer is on that half-axis.
         * @doc.test Points of a diamond leave a spot empty, the centers don't:
         *  js> importPackage(net.cscott.sdr.calls);
         *  js> importPackage(net.cscott.sdr.util);
         *  js> f = FormationList.RH_DIAMOND.mapStd([]);
         *    > f.toStringDiagram("|");
         *  |  1B>
         *  |
         *  |1G^  3Gv
         *  |
         *  |  3B<
         *  js> e = C1List.ConcentricEvaluator.emptyToward;
         *    > [e(f, Fraction.ONE, true), e(f, Fraction.ONE, false)].join(" ")
         *  0/1 1/1
         */
        public static Fraction emptyToward(Formation f, Fraction side,
                                           boolean alongX) {
            Fraction empty = null;
            for (Dancer d : f.dancers()) {
                Position p = f.location(d);
                Fraction along = alongX ? p.x : p.y, across = alongX ? p.y : p.x;
                if (across.abs().compareTo(Fraction.ONE) > 0 ||
                    along.compareTo(Fraction.ZERO) * side.compareTo(Fraction.ZERO) <= 0)
                    continue; // not on this half-axis
                Fraction gap = along.abs().subtract(Fraction.ONE);
                empty = (empty == null) ? gap : Fraction.min(empty, gap);
            }
            return (empty == null) ? Fraction.ZERO :
                Fraction.max(Fraction.ZERO, empty);
        }
        /** Move a {@link Position} which is supposed to be outside a
         *  <code>nominal</code> box so that it is outside an
         *  <code>actual</code> box.  If the point was actually inside
         *  the nominal box, first move it to the appropriate border
         *  or the nominal box.  This is used to keep the "centers 2x2"
         *  clear in <code>_o concentric</code>.
         * @doc.test
         *  js> importPackage(net.cscott.sdr.calls);
         *  js> importPackage(net.cscott.sdr.util);
         *  js> expandO = C1List.ConcentricEvaluator.expandO;
         *    > insideBox = C1List.ConcentricEvaluator.insideBox;
         *    > Point = Point["(int,int)"]; // help resolve overloading
         *    > undefined
         *  js> // boundary of nominal 2x2
         *  js> n = new Box(new Point(-2,-2), new Point(2,2));
         *  (-2,-2;2,2)
         *  js> // actual boundary (for example, because the centers
         *  js> // did a peel and trail)
         *  js> a = new Box(new Point(-4,-1), new Point(4,1))
         *  (-4,-1;4,1)
         *  js> // normal o spots
         *  js> f = Formation.SQUARED_SET;
         *    > ib = insideBox(f);
         *  (-2,-2;2,2)
         *  js> for (let d of StandardDancer.values()) {
         *    >   f = f.move(d, expandO(f.location(d), ib, n, a.union(n)));
         *    > }
         *    > f.toStringDiagram('|');
         *  |          3Gv  3Bv
         *  |
         *  |4B>                      2G<
         *  |
         *  |4G>                      2B<
         *  |
         *  |          1B^  1G^
         *  js> // thar spots (clear out centers)
         *  js> f = FormationList.THAR.mapStd([]);
         *    > ib = insideBox(f);
         *  (0,0;0,0)
         *  js> for (let d of StandardDancer.values()) {
         *    >   f = f.move(d, expandO(f.location(d), ib, n, a.union(n)));
         *    > }
         *    > f.toStringDiagram('|');
         *  |                 1B<
         *  |
         *  |                 1G>
         *  |
         *  |
         *  |2Bv  2G^                      4Gv  4B^
         *  |
         *  |
         *  |                 3G<
         *  |
         *  |                 3B>
         *  js> f.location(StandardDancer.COUPLE_1_GIRL);
         *  0,3,e
         *  js> f.location(StandardDancer.COUPLE_4_GIRL);
         *  5,0,s
         */
        public static Position expandO(Position p,
                                       Box inside, Box nominal, Box actual) {
            Point pt = expandO(p.toPoint(),
                               inside, nominal, actual);
            return p.relocatePreservingRot8(pt.x, pt.y);
        }
        public static Formation expandO(Formation f, Box nominal, Box actual) {
            Map<Dancer,Position> m = new HashMap<>
                (f.dancers().size());
            Box inside = insideBox(f);
            for (Dancer d : f.dancers())
                m.put(d, expandO(f.location(d), inside, nominal, actual));
            return new Formation(m);
        }
        private static Point expandO(Point p,
                                     Box inside, Box nominal, Box actual) {
            // flip so we only have to deal with positive x
            if (p.x.compareTo(Fraction.ZERO) < 0) {
                p = expandO(new Point(p.x.negate(), p.y), inside.mirrorX(),
                            nominal.mirrorX(), actual.mirrorX());
                return new Point(p.x.negate(), p.y);
            }
            // flip so we only have to deal with positive y
            if (p.y.compareTo(Fraction.ZERO) < 0) {
                p = expandO(new Point(p.x, p.y.negate()), inside.mirrorX(),
                            nominal.mirrorY(), actual.mirrorY());
                return new Point(p.x, p.y.negate());
            }
            return expandO(p, inside.ur, nominal.ur, actual.ur);
        }
        private static Point expandO(Point p,
                                     Point inside, Point nominal, Point actual){
            // decide whether we will expand (if necessary) in x or y or both
            int c = p.x.subtract(inside.x).compareTo(p.y.subtract(inside.y));
            boolean expandX = c >= 0;
            boolean expandY = c <= 0;
            Fraction nx = p.x, ny = p.y;
            // offset bounds to account for (-1,-1;1,1) bounds of this dancer
            Point ONE = new Point(1,1);
            inside = inside.add(ONE);
            nominal = nominal.add(ONE);
            actual = actual.add(ONE);
            // expand inside to edge of nominal box if necessary
            if (expandX && inside.x.compareTo(nominal.x) < 0)
                nx = nx.add(nominal.x.subtract(inside.x));
            if (expandY && inside.y.compareTo(nominal.y) < 0)
                ny = ny.add(nominal.y.subtract(inside.y));
            // adjust nominal box to match actual
            if (expandX) nx = nx.add(actual.x.subtract(nominal.x));
            if (expandY) ny = ny.add(actual.y.subtract(nominal.y));
            return new Point(nx, ny);
        }
        /** Compute the amount of space "inside" of a given formation,
         *  centered on the origin.
         * @doc.test
         *  js> importPackage(net.cscott.sdr.calls);
         *  js> importPackage(net.cscott.sdr.util);
         *  js> C1List.ConcentricEvaluator.insideBox(Formation.SQUARED_SET);
         *  (-2,-2;2,2)
         *  js> f = FormationList.RH_BOX.mapStd([]);
         *    > for (let d of f.dancers()) {
         *    >   f = f.move(d, f.location(d).forwardStep(Fraction.TWO, false)
         *    >                              .sideStep(Fraction.mTWO, false));
         *    > }
         *    > f.toStringDiagram("|");
         *  |1B^
         *  |
         *  |3G^
         *  |
         *  |               1Gv
         *  |
         *  |               3Bv
         *  js> C1List.ConcentricEvaluator.insideBox(f);
         *  (-2,-4;2,4)
         */
        public static Box insideBox(Formation f) {
            // sort by distance from the origin, so important constraints
            // are considered first
            List<Box> sorted = new ArrayList<>(f.dancers().size());
            for (Dancer d : f.sortedDancers())
                sorted.add(f.bounds(d));
            sorted.sort(Comparator.comparing(b -> b.center().dist2(Point.ZERO)));
            return trimInside(sorted, 0, f.bounds(), null);
        }
        private static Box trimInside(List<Box> dancers, int which,
                                      Box inside, Box best) {
            if (best != null && inside.area().compareTo(best.area()) <= 0)
                return best; // we can't find anything better
            if (which >= dancers.size() || inside.ll.equals(inside.ur))
                return inside; // we're done
            Box b = dancers.get(which);
            if (!b.overlapsExcl(inside))
                // nothing to trim here, look at next dancer
                return trimInside(dancers, which+1, inside, best);
            List<Box> trims = new ArrayList<>(4);
            // try trimming X
            if (b.ur.x.compareTo(inside.ur.x) <= 0)
                trims.add(new Box(new Point(b.ur.x, inside.ll.y), inside.ur));
            if (b.ll.x.compareTo(inside.ll.x) >= 0)
                trims.add(new Box(inside.ll, new Point(b.ll.x, inside.ur.y)));
            // try trimming y
            if (b.ur.y.compareTo(inside.ur.y) <= 0)
                trims.add(new Box(new Point(inside.ll.x, b.ur.y), inside.ur));
            if (b.ll.y.compareTo(inside.ll.y) >= 0)
                trims.add(new Box(inside.ll, new Point(inside.ur.x, b.ll.y)));
            // try largest area first
            trims.sort(Comparator.comparing(Box::area).reversed());
            for (Box candidate : trims) {
                if (candidate.includes(Point.ZERO))
                    best = trimInside(dancers, which+1, candidate, best);
            }
            return best;
        }
    };
}
