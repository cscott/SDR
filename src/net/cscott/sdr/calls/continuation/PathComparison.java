package net.cscott.sdr.calls.continuation;

import java.util.List;
import java.util.TreeSet;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Dancer;
import net.cscott.sdr.calls.DancerBezierPath;
import net.cscott.sdr.calls.DancerPath;
import net.cscott.sdr.util.Fraction;

/**
 * The consistency check: would a new reading of a call change anything
 * the dancers have already danced?
 * <p>
 * We compare where each dancer is, and which way they face, at many
 * moments up to a given time.  We don't compare the {@link DancerPath}
 * lists themselves: breathing and path splitting can differ without any
 * dancer moving differently.  We compare the raw paths the evaluator
 * made, never the paths smoothed for animation, so that (for example)
 * "swing thru twice" isn't rejected after "swing thru" because the
 * animation would blend the two repetitions.
 * </p>
 *
 * @doc.test "Swing thru twice" starts the same way as "swing thru", but
 *  "swing thru" and "trade" don't:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.util)
 *  js> f = FormationList.PARALLEL_RH_WAVES.mapStd(); undefined
 *  js> function dance(call) {
 *    >   ds = new DanceState(new DanceProgram(Program.PLUS), f);
 *    >   Evaluator.parseAndEval(ds, call);
 *    >   return ds;
 *    > }
 *  js> once = dance("swing thru"); once.currentTime()
 *  6/1
 *  js> PathComparison.firstDifference(once, dance("swing thru twice"),
 *    >                                Fraction.valueOf(6)) == null
 *  true
 *  js> d = PathComparison.firstDifference(once, dance("trade"),
 *    >                                    Fraction.valueOf(1))
 *  1/4
 */
@Doctests
public final class PathComparison {
    private PathComparison() { }

    /** How far apart (in each of x and y) two dancers may be and still be
     *  "in the same place".  Dancers stand 2 units apart. */
    public static final double POSITION_TOLERANCE = 0.1;
    /** How far apart (in radians) two facing directions may be and still
     *  be "the same". */
    public static final double ANGLE_TOLERANCE = 0.1;
    /** We also look at the dancers this often, in beats, besides the
     *  start and end of every path. */
    private static final Fraction SAMPLE = Fraction.valueOf(1, 4);

    /**
     * Return the first moment, no later than {@code until}, at which some
     * dancer in {@code b} is somewhere else (or faces another way) than in
     * {@code a}, or {@code null} if there is none.  Both dance states
     * must start at time zero, from the same formation.  A dancer whose
     * paths have ended stands still where they ended.
     */
    public static Fraction firstDifference(DanceState a, DanceState b,
                                           Fraction until) {
        if (!a.dancers().equals(b.dancers()))
            return Fraction.ZERO;
        for (Fraction t : moments(a, b, until))
            for (Dancer d : a.dancers())
                if (!same(where(a, d, t), where(b, d, t)))
                    return t;
        return null;
    }

    /** The moments we compare: path starts and ends, regular samples,
     *  and {@code until} itself, sorted. */
    private static TreeSet<Fraction> moments(DanceState a, DanceState b,
                                             Fraction until) {
        TreeSet<Fraction> result = new TreeSet<>();
        result.add(Fraction.ZERO);
        result.add(until);
        for (Fraction t = SAMPLE; t.compareTo(until) < 0; t = t.add(SAMPLE))
            result.add(t);
        for (DanceState ds : new DanceState[] { a, b }) {
            for (Dancer d : ds.dancers()) {
                Fraction t = Fraction.ZERO;
                for (DancerPath dp : ds.movements(d)) {
                    t = t.add(dp.time);
                    if (t.compareTo(until) <= 0)
                        result.add(t);
                }
            }
        }
        return result;
    }

    /** Where dancer {@code d} is at time {@code t}: x, y, and facing,
     *  or {@code null} if the dancer hasn't moved at all. */
    private static double[] where(DanceState ds, Dancer d, Fraction t) {
        List<DancerPath> paths = ds.movements(d);
        if (paths.isEmpty())
            return null;
        Fraction start = Fraction.ZERO;
        DancerPath dp = null;
        for (DancerPath p : paths) {
            dp = p;
            if (t.compareTo(start.add(p.time)) <= 0)
                break;
            start = start.add(p.time);
        }
        // after the last path, the dancer stands where it ended
        Fraction end = start.add(dp.time);
        if (t.compareTo(end) > 0) t = end;
        // always evaluate the bezier (even at the ends of a path), so that
        // the facing directions we compare are measured the same way
        DancerBezierPath b = dp.bezier(start);
        double tt = t.doubleValue();
        return new double[] {
            b.evaluateX(tt), b.evaluateY(tt), b.evaluateAngle(tt)
        };
    }
    private static boolean same(double[] p, double[] q) {
        if (p == null || q == null) return p == q;
        if (Math.abs(p[0] - q[0]) > POSITION_TOLERANCE) return false;
        if (Math.abs(p[1] - q[1]) > POSITION_TOLERANCE) return false;
        double turn = Math.IEEEremainder(p[2] - q[2], 2 * Math.PI);
        return Math.abs(turn) <= ANGLE_TOLERANCE;
    }
}
