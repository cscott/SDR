package net.cscott.sdr.calls;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.TreeSet;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.util.Fraction;

/**
 * {@link FormationExpansion} picks the factors by which an animation
 * should scale a breathed {@link Formation}.  Breathed formations
 * pack dancers as tightly as possible, which is right for the
 * dance engine but looks cramped (parallel lines 2 apart) or sprawling
 * (a tidal wave 16 long) on the dance floor.
 *
 * <p>Each axis is scaled separately, toward the 8&times;8 size of a
 * squared set: the factor is 6 divided by the distance between the
 * outermost dancers' centers on that axis, but never less than 1/2 or
 * more than 2.  On an axis where dancers hold hands, the factor is also
 * capped at 1: dancers holding hands can be squashed together a bit,
 * but they are not pulled apart.  Two dancers can hold hands along an
 * axis when they are 2 apart on it, level on the other axis, and both
 * facing across it, unless either has given up the hand it would hold
 * the other's with ({@link Position.Flag#NO_LEFT_HAND},
 * {@link Position.Flag#NO_RIGHT_HAND}, as halfway through a half
 * sashay).</p>
 *
 * <p>A formation rotated by 1/8 is measured and scaled along its own
 * rotated axes, as {@link Breather} does.  Between two formations of
 * which only one is rotated by 1/8, the factors are not interpolated:
 * each end of a path uses the factors of the formation which matches
 * the dancer's facing at that end.</p>
 *
 * @doc.test Parallel lines open up to 4 apart; quarter tags and twin
 *  diamonds open by 1 1/2; boxes, columns, and squared sets stay as they
 *  are; tidal formations and point-to-point diamonds are squashed.
 *  js> for (let name of ["STATIC SQUARE", "PROMENADE", "RIGHT AND LEFT GRAND",
 *    >                   "FACING LINES", "PARALLEL RH WAVES",
 *    >                   "PARALLEL RH TWO-FACED LINES", "EIGHT CHAIN THRU",
 *    >                   "TRADE BY", "DOUBLE PASS THRU", "RH COLUMN",
 *    >                   "RH 1/4 TAG", "RH 3/4 LINE", "RH TWIN DIAMONDS",
 *    >                   "RH HOURGLASS", "RH GALAXY",
 *    >                   "RH POINT-TO-POINT DIAMONDS", "RH TIDAL WAVE",
 *    >                   "RH TIDAL LINE"]) {
 *    >   let f = FormationList.all.stream()
 *    >                .filter(ff => ff.getName().equals(name))
 *    >                .findFirst().get();
 *    >   print(name + ": " + FormationExpansion.factors(f));
 *    > }
 *  STATIC SQUARE: 1 x 1
 *  PROMENADE: 3/4 x 3/4
 *  RIGHT AND LEFT GRAND: 3/4 x 3/4
 *  FACING LINES: 1 x 2
 *  PARALLEL RH WAVES: 1 x 2
 *  PARALLEL RH TWO-FACED LINES: 1 x 2
 *  EIGHT CHAIN THRU: 1 x 1
 *  TRADE BY: 1 x 1
 *  DOUBLE PASS THRU: 1 x 1
 *  RH COLUMN: 1 x 1
 *  RH 1/4 TAG: 1 x 1 1/2
 *  RH 3/4 LINE: 1 x 1 1/2
 *  RH TWIN DIAMONDS: 1 x 1 1/2
 *  RH HOURGLASS: 1 x 1 1/2
 *  RH GALAXY: 1 x 1
 *  RH POINT-TO-POINT DIAMONDS: 1 x 3/5
 *  RH TIDAL WAVE: 1/2 x 1
 *  RH TIDAL LINE: 1/2 x 1
 * @doc.test After "heads step to a wave" the breathed formation is 12 wide;
 *  squashing it by 3/5 puts the sides back where they started.
 *  js> ds = new DanceState(new DanceProgram(Program.C4), Formation.SQUARED_SET); undefined;
 *  js> Evaluator.parseAndEval(ds, "heads step to a wave");
 *  js> f = ds.currentFormation(); f.toStringDiagram("|");
 *  |4B>                      2G<
 *  |     1B^  3Gv  1G^  3Bv
 *  |4G>                      2B<
 *  js> FormationExpansion.factors(f)
 *  3/5 x 1
 * @doc.test The expanded paths for "heads step to a wave" leave the sides
 *  where they are:
 *  js> ds = new DanceState(new DanceProgram(Program.C4), Formation.SQUARED_SET); undefined;
 *  js> Evaluator.parseAndEval(ds, "heads step to a wave");
 *  js> m = FormationExpansion.expandedMovements(ds); undefined
 *  js> for (let d of ds.dancers()) {
 *    >   print(d + ": " + Array.from(m.get(d), dp => dp.from + " -> " + dp.to)
 *    >                         .join("; "));
 *    > }
 *  COUPLE 1 BOY: -1,-3,n -> -1,-1,n,[SWEEP_LEFT]; -1,-1,n,[SWEEP_LEFT] -> -1 4/5,0,n,[SWEEP_LEFT]
 *  COUPLE 1 GIRL: 1,-3,n -> 1,-1,n,[SWEEP_RIGHT]; 1,-1,n,[SWEEP_RIGHT] -> 3/5,0,n,[SWEEP_LEFT]
 *  COUPLE 2 BOY: 3,-1,w -> 3,-1,w; 3,-1,w -> 3,-1,w
 *  COUPLE 2 GIRL: 3,1,w -> 3,1,w; 3,1,w -> 3,1,w
 *  COUPLE 3 BOY: 1,3,s -> 1,1,s,[SWEEP_LEFT]; 1,1,s,[SWEEP_LEFT] -> 1 4/5,0,s,[SWEEP_LEFT]
 *  COUPLE 3 GIRL: -1,3,s -> -1,1,s,[SWEEP_RIGHT]; -1,1,s,[SWEEP_RIGHT] -> -3/5,0,s,[SWEEP_LEFT]
 *  COUPLE 4 BOY: -3,1,e -> -3,1,e; -3,1,e -> -3,1,e
 *  COUPLE 4 GIRL: -3,-1,e -> -3,-1,e; -3,-1,e -> -3,-1,e
 * @doc.test Halfway through "lead right" from facing lines, the dancers
 *  are in two diagonal lines, 2 apart and 10 long; they open up across
 *  the diagonals and are squashed along them.  The orthogonal formations
 *  before and after use their own factors.
 *  js> ds = new DanceState(new DanceProgram(Program.C4),
 *    >                     FormationList.FACING_LINES.mapStd()); undefined;
 *  js> Evaluator.parseAndEval(ds, "lead right");
 *  js> for (let t of [0, 2, 4]) {
 *    >   let f = ds.formationAt(net.cscott.sdr.util.Fraction.valueOf(t));
 *    >   print(t + ": " + FormationExpansion.factors(f));
 *    > }
 *  0: 1 x 2
 *  2: 2 x 3/5 (rot8)
 *  4: 1 x 1
 *  js> m = FormationExpansion.expandedMovements(ds); undefined
 *  js> let i = 0; for (let d of ds.dancers()) {
 *    >   print(i++ + ": " + Array.from(m.get(d), dp => dp.to).join(" -> "));
 *    > }
 *  0: -5,1,sw,[ROLL_RIGHT, SWEEP_RIGHT, ROT8] -> -3,1,w,[ROLL_RIGHT, SWEEP_RIGHT]
 *  1: -3 4/5,-1/5,sw,[ROLL_RIGHT, SWEEP_RIGHT, ROT8, NO_LEFT_HAND] -> -3,-1,w,[ROLL_RIGHT, SWEEP_RIGHT]
 *  2: 1 2/5,2 3/5,sw,[ROLL_RIGHT, SWEEP_RIGHT, ROT8] -> 1,1,w,[ROLL_RIGHT, SWEEP_RIGHT]
 *  3: 2 3/5,1 2/5,sw,[ROLL_RIGHT, SWEEP_RIGHT, ROT8, NO_LEFT_HAND] -> 1,-1,w,[ROLL_RIGHT, SWEEP_RIGHT]
 *  4: -2 3/5,-1 2/5,ne,[ROLL_RIGHT, SWEEP_RIGHT, ROT8, NO_LEFT_HAND] -> -1,1,e,[ROLL_RIGHT, SWEEP_RIGHT]
 *  5: -1 2/5,-2 3/5,ne,[ROLL_RIGHT, SWEEP_RIGHT, ROT8] -> -1,-1,e,[ROLL_RIGHT, SWEEP_RIGHT]
 *  6: 3 4/5,1/5,ne,[ROLL_RIGHT, SWEEP_RIGHT, ROT8, NO_LEFT_HAND] -> 3,1,e,[ROLL_RIGHT, SWEEP_RIGHT]
 *  7: 5,-1,ne,[ROLL_RIGHT, SWEEP_RIGHT, ROT8] -> 3,-1,e,[ROLL_RIGHT, SWEEP_RIGHT]
 * @doc.test Halfway through "half sashay" from facing lines, the dancers
 *  are in a starting double pass thru without holding hands, so the
 *  tandems open up to 4 apart, where the couples were:
 *  js> ds = new DanceState(new DanceProgram(Program.C4),
 *    >                     FormationList.FACING_LINES.mapStd()); undefined;
 *  js> Evaluator.parseAndEval(ds, "half sashay");
 *  js> for (let t of [0, 2, 4]) {
 *    >   let f = ds.formationAt(net.cscott.sdr.util.Fraction.valueOf(t));
 *    >   print(t + ": " + FormationExpansion.factors(f));
 *    > }
 *  0: 1 x 2
 *  2: 2 x 1
 *  4: 1 x 2
 *  js> m = FormationExpansion.expandedMovements(ds); undefined
 *  js> let i = 0; for (let d of ds.dancers()) {
 *    >   let l = m.get(d);
 *    >   print(i++ + ": " + l.get(0).from + " -> " +
 *    >         Array.from(l, dp => dp.to).join(" -> "));
 *    > }
 *  0: -3,2,s -> -2,1,s,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> -1,2,s,[SWEEP_RIGHT]
 *  1: -1,2,s -> -2,3,s,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> -3,2,s,[SWEEP_RIGHT]
 *  2: 1,2,s -> 2,1,s,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> 3,2,s,[SWEEP_RIGHT]
 *  3: 3,2,s -> 2,3,s,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> 1,2,s,[SWEEP_RIGHT]
 *  4: -3,-2,n -> -2,-3,n,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> -1,-2,n,[SWEEP_RIGHT]
 *  5: -1,-2,n -> -2,-1,n,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> -3,-2,n,[SWEEP_RIGHT]
 *  6: 1,-2,n -> 2,-3,n,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> 3,-2,n,[SWEEP_RIGHT]
 *  7: 3,-2,n -> 2,-1,n,[SWEEP_RIGHT, NO_LEFT_HAND, NO_RIGHT_HAND] -> 1,-2,n,[SWEEP_RIGHT]
 * @doc.test The dancers take hands at the end of "do 1/2 of half sashay",
 *  even though halfway through a half sashay they don't: here they then
 *  move on into a completed double pass thru:
 *  js> ds = new DanceState(new DanceProgram(Program.C4),
 *    >                     FormationList.FACING_LINES.mapStd()); undefined;
 *  js> Evaluator.parseAndEval(ds, "do 1/2 of half sashay");
 *  js> Evaluator.parseAndEval(ds, "double pass thru");
 *  js> for (let t of [0, 2, 4, 6]) {
 *    >   let f = ds.formationAt(net.cscott.sdr.util.Fraction.valueOf(t));
 *    >   print(t + ": " + FormationExpansion.factors(f));
 *    > }
 *  0: 1 x 2
 *  2: 1 x 1
 *  4: 1 x 2
 *  6: 1 x 1
 *  js> m = FormationExpansion.expandedMovements(ds); undefined
 *  js> let i = 0; for (let d of ds.dancers()) {
 *    >   let l = m.get(d);
 *    >   print(i++ + ": " + l.get(0).from + " -> " +
 *    >         Array.from(l, dp => dp.to).join(" -> "));
 *    > }
 *  0: -3,2,s -> -1,1,s,[SWEEP_RIGHT] -> -1,-2,s,[NO_LEFT_HAND, NO_RIGHT_HAND] -> -1,-3,s
 *  1: -1,2,s -> -1,3,s,[SWEEP_RIGHT] -> -1,2,s,[NO_LEFT_HAND, NO_RIGHT_HAND] -> -1,-1,s
 *  2: 1,2,s -> 1,1,s,[SWEEP_RIGHT] -> 3,-2,s,[NO_LEFT_HAND, NO_RIGHT_HAND] -> 1,-3,s
 *  3: 3,2,s -> 1,3,s,[SWEEP_RIGHT] -> 3,2,s,[NO_LEFT_HAND, NO_RIGHT_HAND] -> 1,-1,s
 *  4: -3,-2,n -> -1,-3,n,[SWEEP_RIGHT] -> -3,-2,n,[NO_LEFT_HAND, NO_RIGHT_HAND] -> -1,1,n
 *  5: -1,-2,n -> -1,-1,n,[SWEEP_RIGHT] -> -3,2,n,[NO_LEFT_HAND, NO_RIGHT_HAND] -> -1,3,n
 *  6: 1,-2,n -> 1,-3,n,[SWEEP_RIGHT] -> 1,-2,n,[NO_LEFT_HAND, NO_RIGHT_HAND] -> 1,1,n
 *  7: 3,-2,n -> 1,-1,n,[SWEEP_RIGHT] -> 1,2,n,[NO_LEFT_HAND, NO_RIGHT_HAND] -> 1,3,n
 * @doc.test Two-faced lines after "heads lead right; veer left" end up
 *  4 apart:
 *  js> ds = new DanceState(new DanceProgram(Program.C4), Formation.SQUARED_SET); undefined;
 *  js> Evaluator.parseAndEval(ds, "heads lead right");
 *  js> Evaluator.parseAndEval(ds, "veer left");
 *  js> m = FormationExpansion.expandedMovements(ds); undefined
 *  js> ds.currentFormation().toStringDiagram("|");
 *  |4B>  1B>
 *  |
 *  |4G>  1G>
 *  |
 *  |3G<  2G<
 *  |
 *  |3B<  2B<
 *  js> for (let d of ds.dancers()) {
 *    >   let l = m.get(d); print(d + ": " + l.get(l.size()-1).to);
 *    > }
 *  COUPLE 1 BOY: 2,3,e,[SWEEP_LEFT]
 *  COUPLE 1 GIRL: 2,1,e,[SWEEP_LEFT]
 *  COUPLE 2 BOY: 2,-3,w,[SWEEP_LEFT]
 *  COUPLE 2 GIRL: 2,-1,w,[SWEEP_LEFT]
 *  COUPLE 3 BOY: -2,-3,w,[SWEEP_LEFT]
 *  COUPLE 3 GIRL: -2,-1,w,[SWEEP_LEFT]
 *  COUPLE 4 BOY: -2,3,e,[SWEEP_LEFT]
 *  COUPLE 4 GIRL: -2,1,e,[SWEEP_LEFT]
 */
@Doctests
public class FormationExpansion {
    private FormationExpansion() {}

    /** The scale factors for the x and y axes; if {@code rot8}, for the
     *  axes rotated by 1/8. */
    public record Factors(Fraction x, Fraction y, boolean rot8) {
        @Override
        public String toString() {
            return x.toProperString() + " x " + y.toProperString() +
                (rot8 ? " (rot8)" : "");
        }
        /** Scale the given position about the origin. */
        public Position apply(Position p) {
            if (rot8)
                return scale(p.rotateAroundOrigin(ExactRotation.ONE_EIGHTH))
                    .rotateAroundOrigin(ExactRotation.ONE_EIGHTH.negate());
            return scale(p);
        }
        private Position scale(Position p) {
            return p.relocatePreservingRot8
                (p.x.multiply(x), p.y.multiply(y), p.facing);
        }
        /** Interpolate linearly from these factors to {@code to}. */
        Factors lerp(Factors to, Fraction t) {
            assert rot8 == to.rot8;
            return new Factors(x.add(to.x.subtract(x).multiply(t)),
                               y.add(to.y.subtract(y).multiply(t)), rot8);
        }
    }

    private static final Fraction SIX = Fraction.valueOf(6);
    /** The facings 1/8 off the axes, as in
     *  {@link Formation#isOneEighthRotated()}. */
    private static final Rotation ONE_EIGHTH_OFF =
        Rotation.fromAbsoluteString("x");

    /** Return the factors by which to scale the given formation of
     *  real dancers about its center. */
    public static Factors factors(Formation f) {
        if (f.isOneEighthRotated()) {
            Formation r = f.rotate(ExactRotation.ONE_EIGHTH);
            return new Factors(factor(r, true), factor(r, false), true);
        }
        return new Factors(factor(f, true), factor(f, false), false);
    }

    /** Return each dancer's {@link DanceState#movements(Dancer)
     *  movements}, with the end points of each path moved into the
     *  expanded formation at that time.  The factors come from the
     *  formations at the times when every dancer is at the end of a
     *  path; in between, they are interpolated linearly in time, unless
     *  only one of the two formations is rotated by 1/8: then each end of
     *  a path takes the factors of the formation whose rotation matches
     *  the dancer's facing there.
     *  (Other entries in {@link DanceState#formations()} show a dancer
     *  who is in the middle of a path at that path's start.)
     *  Each {@link DancerPath.Flag#ADJUSTED adjustment} is then blended
     *  into the dancer's paths on either side; see {@link #blend}. */
    public static Map<Dancer, List<DancerPath>>
    expandedMovements(DanceState ds) {
        // the times at which each dancer starts or ends a path
        Map<Dancer, List<Fraction>> times = new LinkedHashMap<>();
        NavigableSet<Fraction> synced = null;
        for (Dancer d : ds.dancers()) {
            List<Fraction> ts = new ArrayList<>();
            Fraction t = Fraction.ZERO;
            ts.add(t);
            for (DancerPath dp : ds.movements(d)) {
                t = t.add(dp.time);
                ts.add(t);
            }
            times.put(d, ts);
            if (synced == null) synced = new TreeSet<>(ts);
            else synced.retainAll(ts);
        }
        Map<Fraction, Factors> known = new HashMap<>();
        if (synced != null)
            for (Fraction t : synced)
                known.put(t, factors(ds.formationAt(t)));
        Map<Dancer, List<DancerPath>> result = new LinkedHashMap<>();
        for (Dancer d : ds.dancers()) {
            List<Fraction> ts = times.get(d);
            List<DancerPath> paths = new ArrayList<>();
            int i = 0;
            for (DancerPath dp : ds.movements(d)) {
                Factors from = at(ts.get(i), dp.from, synced, known);
                Factors to = at(ts.get(i + 1), dp.to, synced, known);
                paths.add(dp.translate(from.apply(dp.from), to.apply(dp.to)));
                i++;
            }
            result.put(d, blend(ds, d, paths));
        }
        return result;
    }

    /** The most time a dancer standing still beside an adjustment gives
     *  up to it. */
    private static final Fraction BLEND_LIMIT = Fraction.TWO;

    /** Blend each run of {@link DancerPath.Flag#ADJUSTED adjusted} paths
     *  into the paths on either side, so that the dancer stays in motion
     *  instead of stopping to slide over.  Working out from each end of
     *  the run, we delete the points where the dancer's paths meet,
     *  joining the paths on either side, until we have joined one path
     *  which isn't standing still, or {@link #BLEND_LIMIT} of standing
     *  still (splitting a longer stand-still).  But we keep a point where
     *  the dancer holds a hand they don't hold at the points on both
     *  sides of it: moving that point would stretch the handhold.  (The
     *  points inside the run go first, by the same rule; if one can't,
     *  we leave the run alone.)  If both ends of the run are deleted, the
     *  dancer passes through its middle halfway through its time.
     *  {@code paths} is the given dancer's list of paths, as {@code ds}
     *  has them. */
    private static List<DancerPath> blend(DanceState ds, Dancer d,
                                          List<DancerPath> paths) {
        List<DancerPath> l = new ArrayList<>(paths);
        Fraction t = Fraction.ZERO; // the start of path i
        for (int i = 0; i < l.size(); ) {
            if (!isAdjustment(l.get(i))) {
                t = t.add(l.get(i).time);
                i++;
                continue;
            }
            // the run of adjustments, from path i to path k
            int k = i;
            Fraction slide = l.get(i).time;
            while (k + 1 < l.size() && isAdjustment(l.get(k + 1)))
                slide = slide.add(l.get(++k).time);
            Fraction end = t.add(slide);
            // the run becomes one path, unless that stretches a hand
            boolean inside = true;
            Fraction tj = t;
            for (int j = i + 1; j <= k && inside; j++) {
                tj = tj.add(l.get(j - 1).time);
                inside = canDelete(ds, d, t, tj, end);
            }
            if (!inside) {
                for (; i <= k; i++) t = t.add(l.get(i).time);
                continue;
            }
            // join paths before the run...
            int lo = i; // the first path joined
            Fraction start = t; // when the joined paths start
            Fraction still = Fraction.ZERO; // standing still joined
            DancerPath prev = null; // what is left of a split stand-still
            while (lo > 0) {
                DancerPath p = l.get(lo - 1);
                Fraction take = p.isStandStill() ?
                    Fraction.min(p.time, BLEND_LIMIT.subtract(still)) :
                    p.time;
                Fraction next = (lo == i) ? end : start.add(l.get(lo).time);
                if (take.compareTo(Fraction.ZERO) <= 0 ||
                    !canDelete(ds, d, start.subtract(take), start, next))
                    break;
                lo--;
                start = start.subtract(take);
                if (!p.isStandStill()) break;
                still = still.add(take);
                if (take.compareTo(p.time) < 0) {
                    prev = new DancerPath(p.from, p.to, p.time.subtract(take),
                                          p.pointOfRotation, p.flags);
                    break;
                }
            }
            // ...and after it
            int hi = k; // the last path joined
            Fraction finish = end; // when the joined paths finish
            still = Fraction.ZERO;
            DancerPath next = null; // what is left of a split stand-still
            while (hi + 1 < l.size()) {
                DancerPath p = l.get(hi + 1);
                Fraction take = p.isStandStill() ?
                    Fraction.min(p.time, BLEND_LIMIT.subtract(still)) :
                    p.time;
                Fraction last = (hi == k) ? t :
                    finish.subtract(l.get(hi).time);
                if (take.compareTo(Fraction.ZERO) <= 0 ||
                    !canDelete(ds, d, last, finish, finish.add(take)))
                    break;
                hi++;
                finish = finish.add(take);
                if (!p.isStandStill()) break;
                still = still.add(take);
                if (take.compareTo(p.time) < 0) {
                    next = new DancerPath(p.from, p.to, p.time.subtract(take),
                                          p.pointOfRotation, p.flags);
                    break;
                }
            }
            if (lo == i && hi == k && i == k) {
                // a lone adjustment with nothing to join: leave it alone
                for (; i <= k; i++) t = t.add(l.get(i).time);
                continue;
            }
            // the moves joined (if any) give the joined paths their shape
            DancerPath before = null, after = null;
            for (int j = lo; j < i; j++)
                if (!l.get(j).isStandStill()) before = l.get(j);
            for (int j = k + 1; j <= hi; j++)
                if (!l.get(j).isStandStill()) after = l.get(j);
            Position from = l.get(lo).from, to = l.get(hi).to;
            List<DancerPath> joined = new ArrayList<>();
            if (prev != null) joined.add(prev);
            if (lo < i && hi > k) {
                // pass through the middle of the run, halfway through it
                Position a = l.get(i).from, b = l.get(k).to;
                Position mid = a.relocatePreservingRot8
                    (a.x.add(b.x).divide(Fraction.TWO),
                     a.y.add(b.y).divide(Fraction.TWO));
                Fraction half = slide.divide(Fraction.TWO);
                joined.add(join(from, mid, t.subtract(start).add(half),
                                before));
                joined.add(join(mid, to, half.add(finish.subtract(end)),
                                after));
            } else
                joined.add(join(from, to, finish.subtract(start),
                                (before != null) ? before : after));
            if (next != null) joined.add(next);
            List<DancerPath> replaced = l.subList
                (prev == null ? lo : lo - 1, next == null ? hi + 1 : hi + 2);
            replaced.clear();
            replaced.addAll(joined);
            // start again from the top (the run is gone)
            i = 0;
            t = Fraction.ZERO;
        }
        return l;
    }
    /** A path from {@code from} to {@code to} taking the given time, which
     *  turns like the given move (if it isn't null). */
    private static DancerPath join(Position from, Position to, Fraction time,
                                   DancerPath move) {
        if (move == null) return new DancerPath(from, to, time, null);
        return new DancerPath(from, to, time, move.pointOfRotation,
                              move.flags);
    }
    /** Can we delete the given dancer's point at time {@code t}, between
     *  the points at {@code before} and {@code after}?  Not if the dancer
     *  holds a hand there that they don't hold at both of those points:
     *  moving it would stretch the handhold. */
    private static boolean canDelete(DanceState ds, Dancer d, Fraction before,
                                     Fraction t, Fraction after) {
        DanceState.DancerHands h = ds.handholds(d, t),
            hb = ds.handholds(d, before), ha = ds.handholds(d, after);
        return (h.left() == null ||
                (h.left() == hb.left() && h.left() == ha.left())) &&
            (h.right() == null ||
             (h.right() == hb.right() && h.right() == ha.right()));
    }
    /** Is this path an adjustment which moves the dancer? */
    private static boolean isAdjustment(DancerPath dp) {
        return dp.flags.contains(DancerPath.Flag.ADJUSTED) &&
            !dp.isStandStill();
    }

    /** Return the factors for a dancer at position {@code p} at time
     *  {@code t}. */
    private static Factors at(Fraction t, Position p,
                              NavigableSet<Fraction> synced,
                              Map<Fraction, Factors> known) {
        if (known.containsKey(t)) return known.get(t);
        Fraction lo = synced.floor(t), hi = synced.ceiling(t);
        if (hi == null) return known.get(lo);
        Factors before = known.get(lo), after = known.get(hi);
        if (before.rot8 != after.rot8)
            return (before.rot8 == ONE_EIGHTH_OFF.includes(p.facing)) ?
                before : after;
        Fraction frac = t.subtract(lo).divide(hi.subtract(lo));
        return before.lerp(after, frac);
    }

    private static Fraction factor(Formation f, boolean xAxis) {
        Fraction min = null, max = null;
        for (Dancer d : f.dancers()) {
            Fraction c = along(f.location(d), xAxis);
            if (min == null || c.compareTo(min) < 0) min = c;
            if (max == null || c.compareTo(max) > 0) max = c;
        }
        if (min == null || min.equals(max)) return Fraction.ONE;
        Fraction k = SIX.divide(max.subtract(min));
        k = Fraction.max(Fraction.ONE_HALF, Fraction.min(Fraction.TWO, k));
        if (k.compareTo(Fraction.ONE) > 0 && holdsHands(f, xAxis))
            k = Fraction.ONE;
        return k;
    }

    /** Can any two dancers hold hands along the given axis? */
    private static boolean holdsHands(Formation f, boolean xAxis) {
        for (Dancer d1 : f.dancers()) {
            Position p1 = f.location(d1);
            if (!facesAcross(p1, xAxis)) continue;
            for (Dancer d2 : f.dancers())
                if (d1 != d2 && p1.handToward(f.location(d2)) != 0)
                    return true;
        }
        return false;
    }

    private static Fraction along(Position p, boolean xAxis) {
        return xAxis ? p.x : p.y;
    }

    /** Is the dancer facing at right angles to the given axis?  Dancers
     *  facing north or south face across the x axis. */
    private static boolean facesAcross(Position p, boolean xAxis) {
        if (!p.facing.isExact()) return false;
        Fraction r = p.facing.normalize().amount;
        Fraction across = xAxis ? Fraction.ZERO : Fraction.ONE_QUARTER;
        return r.equals(across) || r.equals(across.add(Fraction.ONE_HALF));
    }
}
