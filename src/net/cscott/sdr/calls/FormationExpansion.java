package net.cscott.sdr.calls;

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
 * facing across it.</p>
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
 */
@Doctests
public class FormationExpansion {
    private FormationExpansion() {}

    /** The scale factors for the x and y axes. */
    public record Factors(Fraction x, Fraction y) {
        @Override
        public String toString() {
            return x.toProperString() + " x " + y.toProperString();
        }
    }

    private static final Fraction SIX = Fraction.valueOf(6);

    /** Return the factors by which to scale the given formation of
     *  real dancers about its center. */
    public static Factors factors(Formation f) {
        return new Factors(factor(f, true), factor(f, false));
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
            for (Dancer d2 : f.dancers()) {
                Position p2 = f.location(d2);
                if (d1 == d2 || !facesAcross(p2, xAxis)) continue;
                if (!along(p1, !xAxis).equals(along(p2, !xAxis))) continue;
                Fraction gap = along(p1, xAxis).subtract(along(p2, xAxis));
                if (gap.abs().equals(Fraction.TWO)) return true;
            }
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
