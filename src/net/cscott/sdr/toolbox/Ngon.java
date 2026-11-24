package net.cscott.sdr.toolbox;

import net.cscott.sdr.calls.DancerPath;
import net.cscott.sdr.calls.ExactRotation;
import net.cscott.sdr.calls.Position;
import net.cscott.sdr.util.Bezier.Bezier2D;
import net.cscott.sdr.util.Fraction;

/**
 * Transformations from a squared set to a bigon, hexagon, or octagon.
 * Calls are danced in a squared set, and each control point of the
 * dancers' paths is then moved around the n-gon.  A dancer's "winding"
 * tracks how far it has gone around the square, in whole turns, so that
 * its paths can be placed on the n-gon; shadow dancers are placed
 * whole turns further on.
 * @author C. Scott Ananian
 */
public enum Ngon {
    // bend -90 deg (-1/4) on "heads press ahead" w/ winding angle -1/4
    BIGON(Fraction.TWO, Fraction.ONE, 1, 1),
    // bend +30-deg (1/12) on "heads press ahead" w/ winding angle -1/4
    HEXAGON(Fraction.TWO_THIRDS, Fraction.ONE_THIRD.negate(), 1.5, 3),
    // bend +45-deg (1/8) on a "heads press ahead", winding angle is -1/4
    OCTAGON(Fraction.ONE_HALF, Fraction.ONE_HALF.negate(), 2, 2);

    /** An angle multiplier used when transforming a standard formation
     *  to this dance type. */
    public final Fraction angleMult;
    /** The heading multiplier.  This is probably related to the angle
     *  multiplier, but I can't figure out the exact relation at the moment.
     *  (bend = w*headingMult --> headingMult = bend / w) */
    public final Fraction headingMult;
    /** Expansion factor, to make it look better that we're cramming all
     *  these additional people into the square. */
    public final double expansion;
    /** The number of copies of each dancer in the squared set. */
    public final int shadows;

    private Ngon(Fraction angleMult, Fraction headingMult,
                 double expansion, int shadows) {
        this.angleMult = angleMult;
        this.headingMult = headingMult;
        this.expansion = expansion;
        this.shadows = shadows;
    }

    /** The winding number of a dancer at position {@code p} in a squared
     *  set.  Winding number (modulo 1) always points to the current
     *  position (note that we rotate 180-degrees so couple #1 is at zero),
     *  and decreases as we go around the square CCW from couple #1. */
    public static Fraction initialWinding(Position p) {
        Fraction w = ExactRotation.fromXY(p.x.negate(),p.y.negate()).amount;
        if (w.compareTo(Fraction.ONE_EIGHTH) > 0)
            w = w.subtract(Fraction.ONE);
        return w;
    }
    /** The winding number after the dancer moves along {@code dp}. */
    public static Fraction updateWinding(Fraction start, DancerPath dp) {
        ExactRotation from = ExactRotation.fromXY(dp.from.x, dp.from.y);
        ExactRotation to = ExactRotation.fromXY(dp.to.x, dp.to.y);
        return start.add(from.minSweep(to));
    }
    /** The facing correction for a dancer with initial winding {@code w},
     *  so that it starts facing the center of the n-gon. */
    public double correction(Fraction w) {
        // The original rotation is "facing towards the center" (but
        // quantized to quarters, this also makes the angle exact)
        Fraction origFacing = w.quantize(4).add(Fraction.ONE_HALF);
        // The desired rotation is "towards the center" from the
        // transformed position.
        Fraction desiredFacing = w.quantize(4)
            .multiply(angleMult)
            .add(Fraction.ONE_HALF);
        // Now compute an appropriate correction factor so that we start
        // facing the right direction, given the initial winding:
        //  desiredFacing = originalFacing + w * headingMult + correction
        // Use angle circularization so we don't square off desiredFacing
        return circular(desiredFacing) - circular(origFacing) -
            (circular(w) * headingMult.doubleValue());
    }

    /** Return the control points of {@code b}, raised to a cubic, as
     *  {@code double[4][2]}. */
    public static double[][] controlPoints(Bezier2D b) {
        while (b.degree()<3)
            b = b.raise();
        assert b.degree()==3;
        double[][] cp = new double[4][];
        for (int i = 0; i < 4; i++)
            cp[i] = new double[] { b.cp(i).x.doubleValue(),
                                   b.cp(i).y.doubleValue() };
        return cp;
    }
    /** Transform the control points of a dancer's path from the square
     *  to the n-gon.  Each control point's winding is the one closest to
     *  the winding at the start of the path. */
    public double[][] path(double[][] cp, Fraction windStart, int shadow) {
        // add whole rotations for shadow dancers
        double theta0 = circular(windStart.add(Fraction.valueOf(shadow)));
        double[][] result = new double[cp.length][];
        for (int i = 0; i < cp.length; i++) {
            double x = cp[i][0], y = cp[i][1];
            double r = Math.hypot(x, y);
            // (note that we rotate the winding 180-deg so that couple #1
            //  sits at zero winding #)
            double theta = Math.atan2(-x, -y);
            theta += 2*Math.PI * Math.rint((theta0 - theta) / (2*Math.PI));
            // okay, here's the key to the transformation
            double thetaPrime = theta * angleMult.doubleValue();
            r *= expansion;
            result[i] = new double[] { -Math.sin(thetaPrime) * r,
                                       -Math.cos(thetaPrime) * r };
        }
        return result;
    }
    /** Rotate the control points of a dancer's facing direction to match
     *  the n-gon, by an amount based on the accumulated winding angle,
     *  interpolated from the start to the end of the path. */
    public double[][] direction(double[][] cp, double correction,
                                Fraction windStart, Fraction windEnd,
                                int shadow) {
        Fraction s = Fraction.valueOf(shadow);
        double t0 = circular(windStart.add(s)), t1 = circular(windEnd.add(s));
        double hm = headingMult.doubleValue();
        double[][] result = new double[cp.length][];
        for (int i = 0; i < cp.length; i++) {
            double theta = t0 + (t1 - t0) * i / (cp.length - 1);
            // facing amounts increase clockwise
            double a = theta * hm + correction;
            double cos = Math.cos(a), sin = Math.sin(a);
            result[i] = new double[] { cp[i][0] * cos + cp[i][1] * sin,
                                       -cp[i][0] * sin + cp[i][1] * cos };
        }
        return result;
    }
    /** Take a "squared off" angle and convert to a "circular" angle in
     *  radians. */
    private static double circular(Fraction w) {
        int whole = w.floor();
        ExactRotation er = new ExactRotation(w).normalize();
        Fraction x = er.toX(), y = er.toY();
        double theta = Math.atan2(x.doubleValue(), y.doubleValue());
        if (theta<0) theta += 2*Math.PI; // [0, 2*PI)
        // add back in the whole part
        return whole*2*Math.PI + theta;
    }
}
