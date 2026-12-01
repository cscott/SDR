package net.cscott.sdr.calls;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.util.Fraction;
import net.cscott.sdr.util.Point;
import net.cscott.sdr.util.Bezier.Bezier2D;
import net.cscott.sdr.util.ToStringBuilder;
import net.cscott.sdr.util.ToStringStyle;


/** A {@link DancerPath} is the result of evaluating a call for a specific
 * dancer in a formation.  Unlike a {@link net.cscott.sdr.calls.ast.Prim},
 * a {@link DancerPath} is an absolute motion, and includes computed
 * information about flow, roll, sweep, and timing.
 * <p>
 * The flow information we collect is based on Lynette Bellini's
 * <a href="http://www.lynette.org/flow.html">Rules of Flow</a>,
 * along with Dave Wilson's theories about dancer kinematics; to wit:
 * certain "bad flow" motions actually work if there is hand contact
 * between certain dancers, as it lets them push off of one another.
 *
 * @author C. Scott Ananian
 * @version $Id: DancerPath.java,v 1.3 2007-03-07 22:05:29 cananian Exp $
 * @doc.test Simple pass thru movement:
 *  js> importPackage(net.cscott.sdr.util);
 *  js> dp = new DancerPath(Position.getGrid(-1,-3,"n"),
 *    >                     Position.getGrid(-1,-1,"n"),
 *    >                     Fraction.valueOf(2), null);
 *  DancerPath[from=-1,-3,n,to=-1,-1,n,time=2,pointOfRotation=<null>]
 *  js> dp.tangentStart()
 *  0,1
 *  js> dp.tangentFinish()
 *  0,1
 *  js> dp.bezierPath()
 *  [-1,-3, -1,-2 1/3, -1,-1 2/3, -1,-1]
 *  js> dp.bezierDirection()
 *  [0,2, 0,2, 0,2]
 *  js> dp.isStandStill()
 *  false
 *  js> dp.scaleTime(Fraction.valueOf(2));
 *  DancerPath[from=-1,-3,n,to=-1,-1,n,time=4,pointOfRotation=<null>]
 *  js> dp.scaleTime(Fraction.valueOf(2)).bezierPath()
 *  [-1,-3, -1,-2 1/3, -1,-1 2/3, -1,-1]
 *  js> dp.mirror(false)
 *  DancerPath[from=1,-3,n,to=1,-1,n,time=2,pointOfRotation=<null>]
 *  js> dp.mirror(true)
 *  DancerPath[from=1,-3,n,[IS_LEFT],to=1,-1,n,[IS_LEFT],time=2,pointOfRotation=<null>]
 * @doc.test Half-sashay, twice (boy's part):
 *  js> importPackage(net.cscott.sdr.util);
 *  js> dp1 = new DancerPath(Position.getGrid(-1,-3,"n"),
 *    >                      Position.getGrid( 0,-4,"n"),
 *    >                      Fraction.valueOf(2), null,
 *    >                      DancerPath.Flag.SASHAY_FINISH);
 *  DancerPath[from=-1,-3,n,to=0,-4,n,time=2,pointOfRotation=<null>,flags=[SASHAY_FINISH]]
 *  js> dp1.tangentStart()
 *  0,-1
 *  js> dp1.tangentFinish()
 *  1,0
 *  js> dp1.bezierPath()
 *  [-1,-3, -1,-3 11/20, -11/20,-4, 0,-4]
 *  js> dp1.bezierDirection()
 *  [0,1, 0,1]
 *  js> dp1.isStandStill()
 *  false
 *  js> dp2 = new DancerPath(Position.getGrid(0, -4, "n"),
 *    >                      Position.getGrid(1, -3, "n"),
 *    >                      Fraction.valueOf(2), null,
 *    >                      DancerPath.Flag.SASHAY_START);
 *  DancerPath[from=0,-4,n,to=1,-3,n,time=2,pointOfRotation=<null>,flags=[SASHAY_START]]
 *  js> dp2.tangentStart()
 *  1,0
 *  js> dp2.tangentFinish()
 *  0,1
 *  js> dp2.bezierPath()
 *  [0,-4, 11/20,-4, 1,-3 11/20, 1,-3]
 *  js> dp2.bezierDirection()
 *  [0,1, 0,1]
 *  js> dp3 = new DancerPath(Position.getGrid(1, -3, "n"),
 *    >                      Position.getGrid(0, -2, "n"),
 *    >                      Fraction.valueOf(2), null,
 *    >                      DancerPath.Flag.SASHAY_FINISH);
 *  DancerPath[from=1,-3,n,to=0,-2,n,time=2,pointOfRotation=<null>,flags=[SASHAY_FINISH]]
 *  js> dp3.tangentStart()
 *  0,1
 *  js> dp3.tangentFinish()
 *  -1,0
 *  js> dp3.bezierPath()
 *  [1,-3, 1,-2 9/20, 11/20,-2, 0,-2]
 *  js> dp3.bezierDirection()
 *  [0,1, 0,1]
 *  js> dp4 = new DancerPath(Position.getGrid(0, -2, "n"),
 *    >                      Position.getGrid(-1, -3, "n"),
 *    >                      Fraction.valueOf(2), null,
 *    >                      DancerPath.Flag.SASHAY_START);
 *  DancerPath[from=0,-2,n,to=-1,-3,n,time=2,pointOfRotation=<null>,flags=[SASHAY_START]]
 *  js> dp4.tangentStart()
 *  -1,0
 *  js> dp4.tangentFinish()
 *  0,-1
 *  js> dp4.bezierPath()
 *  [0,-2, -11/20,-2, -1,-2 9/20, -1,-3]
 *  js> dp4.bezierDirection()
 *  [0,1, 0,1]
 * @doc.test An path with an unusual combination of sashay; facing direction
 *  is a linear transition between starting and ending direction.
 *  js> importPackage(net.cscott.sdr.util);
 *  js> dp = new DancerPath(Position.getGrid(0,0,"n"),
 *    >                     Position.getGrid(2,2,"e"),
 *    >                     Fraction.valueOf(2), null,
 *    >                     DancerPath.Flag.SASHAY_FINISH);
 *  DancerPath[from=0,0,n,to=2,2,e,time=2,pointOfRotation=<null>,flags=[SASHAY_FINISH]]
 *  js> dp.tangentStart()
 *  0,1
 *  js> dp.tangentFinish()
 *  0,1
 *  js> dp.bezierPath()
 *  [0,0, 0,181/192, 2,1 11/192, 2,2]
 *  js> dp.bezierDirection()
 *  [0,1, 1,1, 1,0]
 * @doc.test An eighth of a circle around the origin, ending at a
 *  {@link Position.Flag#ROT8} position, which is drawn 1/sqrt(2) as far
 *  out as its coordinates say:
 *  js> importPackage(net.cscott.sdr.util);
 *  js> dp = new DancerPath(Position.getGrid(-1,0,"n"),
 *    >                     new Position(Fraction.valueOf(-1), Fraction.ONE,
 *    >                                  ExactRotation.ONE_EIGHTH,
 *    >                                  Position.Flag.ROT8),
 *    >                     Fraction.ONE, null);
 *  DancerPath[from=-1,0,n,to=-1,1,ne,[ROT8],time=1,pointOfRotation=<null>]
 *  js> dp.bezierPath()
 *  [-1,0, -1,272/1025, -917/1025,13/25, -29/41,29/41]
 * @doc.test Make sure "stand still" paths work:
 *  js> importPackage(net.cscott.sdr.util);
 *  js> dp = new DancerPath(Position.getGrid(0,0,"n"),
 *    >                     Position.getGrid(0,0,"n"),
 *    >                     Fraction.valueOf(2), null);
 *  DancerPath[from=0,0,n,to=0,0,n,time=2,pointOfRotation=<null>]
 *  js> dp.tangentStart()
 *  0,0
 *  js> dp.tangentFinish()
 *  0,0
 *  js> dp.bezierPath()
 *  [0,0, 0,0, 0,0, 0,0]
 *  js> dp.bezierDirection()
 *  [0,1, 0,1]
 *  js> dp.bezierDirection().raise()
 *  [0,1, 0,1, 0,1]
 * @doc.test "Turn in place" paths turn in the 'minimum sweep' direction:
 *  js> importPackage(net.cscott.sdr.util);
 *  js> dp = new DancerPath(Position.getGrid(0,0,"ne"),
 *    >                     Position.getGrid(0,0,"nw"),
 *    >                     Fraction.valueOf(2), null);
 *  DancerPath[from=0,0,ne,to=0,0,nw,time=2,pointOfRotation=<null>]
 *  js> dp.tangentStart()
 *  0,0
 *  js> dp.tangentFinish()
 *  0,0
 *  js> dp.bezierPath()
 *  [0,0, 0,0, 0,0, 0,0]
 *  js> dp.bezierDirection()
 *  [1,1, 0,1, -1,1]
 *  js> dp = new DancerPath(Position.getGrid(0,0,"nw"),
 *    >                     Position.getGrid(0,0,"ne"),
 *    >                     Fraction.valueOf(2), null);
 *  DancerPath[from=0,0,nw,to=0,0,ne,time=2,pointOfRotation=<null>]
 *  js> dp.bezierDirection()
 *  [-1,1, 0,1, 1,1]
 */
@Doctests
public class DancerPath {
    /**
     * In order to have a method of discussing the various motions encountered
     * in square dance choreography, Lynette Bellini identified several points
     * of rotation:<dl>
     * <dt>A single dancer:</dt>
     * <dd>the point of rotation is about the center of a single dancer, as in
     * the call roll.</dd>
     * <dt>Two dancers:</dt>
     * <dd>the point of rotation is about a point between two dancers.</dd>
     * <dt>Four dancers:</dt>
     * <dd>the point of rotation is about a point in the center of four
     * dancers.</dd>
     * <dt>Center of the square:</dt>
     * <dd>the point of rotation is about the center point of the square.</dd>
     * </dl>
     * There are multiple ways to pair dancers; swing and slip are both
     * examples of the two dancer point of rotation, but they are different.
     * The same thing applies for the four dancer situations: from parallel
     * ocean waves,
     * lockit and split counter rotate operate around different points, but
     * they are each four dancers large.
     * <p>(From Lynette Bellini's
     * <a href="http://www.lynette.org/flow.html">Rules of Flow</a>.)
     */
    // XXX use integer for rotation set size, and arcCenter for the point
    //     of rotation?
    public static enum PointOfRotation {
        /** The point of rotation is about the center of a single dancer, as in
         * the call roll. */
        SINGLE_DANCER,
        /** The point of rotation is about a point between two dancers. */
        TWO_DANCERS,
        /** The point of rotation is about a point in the center of four
         *  dancers. */
        FOUR_DANCERS,
        /** The point of rotation is about the center point of the square. */
        SQUARE_CENTER
    }
    /** Special movement properties of a {@link DancerPath}. */
    public static enum Flag {
        /** Start movement with a sashay instead of stepping forward. */
        SASHAY_START,
        /** Finish movement with a sashay instead of stepping forward. */
        SASHAY_FINISH,
        /** The dancer was standing still, and was moved only to fit the
         *  formation around them (by breathing, concentric placement, or
         *  {@link FormationExpansion}); the animation may blend this
         *  movement into the dancer's paths on either side. */
        ADJUSTED,
    }

    /** The rotations on the to and from positions should be exact. */
    public final Position from, to;
    /** The time this motion should take. */
    public final Fraction time;
    /** The point of rotation, for flow computations.  May be null for
     * straight paths. */
    public final PointOfRotation pointOfRotation; // 1,2,4,8 person, for flow
    /** Additional properties of the path. */
    public final Set<Flag> flags;

    /**
     * Create an immutable {@link DancerPath} object.
     */
    public DancerPath(Position from, Position to, Fraction time,
                      PointOfRotation pointOfRotation, Flag...flags) {
        this(from, to, time, pointOfRotation, Arrays.asList(flags));
    }
    public DancerPath(Position from, Position to, Fraction time,
                       PointOfRotation pointOfRotation, Collection<Flag> flags){
        assert from != null && to != null && time != null;
        assert time.compareTo(Fraction.ZERO) > 0;
        this.from = from;
        this.to = to;
        this.time = time;
        this.pointOfRotation = pointOfRotation;
        // somewhat awkward initialization of read-only this.flags
        Set<Flag> es = EnumSet.noneOf(Flag.class);
        es.addAll(flags);
        this.flags = Collections.unmodifiableSet(es);
    }

    /** Return the approximate "center" of this arcing {@link DancerPath}, or
     * null if this is a straight-line movement.
     */
    public Point arcCenter() {
        // xxx: compute intersection of vectors orthogonal to tangents at
        //      start and finish of movement.  If vectors do not intersect,
        //      (or intersect at every point) this is not an arcing movement;
        //      return null.  Set to dancer's location if only rotation in
        //      place is involved in this movement
        assert false : "unimplemented";
        return null;
    }

    /** Return a unit vector describing the initial tangent of the dancer's
     *  path, as a vector from (0,0) to the returned {@link Point}.
     */
    public Point tangentStart() {
        return unit(tangentStartRotation());
    }
    private ExactRotation tangentStartRotation() {
        return tangent((ExactRotation)from.facing, chord(),
                       flags.contains(Flag.SASHAY_START) || isSlide());
    }
    /** Return a unit vector describing the final tangent of the dancer's
     *  path, as a vector from (0,0) to the returned {@link Point}.
     */
    public Point tangentFinish() {
        return unit(tangentFinishRotation());
    }
    private ExactRotation tangentFinishRotation() {
        return tangent((ExactRotation)to.facing, chord(),
                       flags.contains(Flag.SASHAY_FINISH) || isSlide());
    }
    /** A dancer who moves straight sideways without turning is sliding,
     *  even without the sashay flags (as when breathing or concentric
     *  placement moves a dancer who was standing still); otherwise the
     *  tie in {@link #tangent} would make an S-shaped path. */
    private boolean isSlide() {
        ExactRotation facing = ((ExactRotation)from.facing).normalize();
        Point chord = chord();
        if (chord.equals(Point.ZERO) ||
            !facing.equals(((ExactRotation)to.facing).normalize()))
            return false;
        ExactRotation motion = ExactRotation.fromXY(chord.x, chord.y);
        return facing.minSweep(motion).abs().equals(Fraction.ONE_QUARTER);
    }
    /** Compute linear vector from start to finish, then quantize to dancer's
     * facing direction or reverse facing direction, whichever is closer;
     * ties go to the facing direction.
     * If a sashay flag is set, rotate the dancer's facing direction 90-degrees
     * before doing the computation.  Returns null if the dancer is
     * standing still. */
    private static ExactRotation tangent(ExactRotation facing, Point motionDir,
                                         boolean isSashay) {
        // if standing still, there is no tangent
        if (motionDir.equals(Point.ZERO)) return null;
        // motionDir is the linear vector from start to finish
        ExactRotation option1 = facing.normalize();
        if (isSashay) option1 = option1.add(Fraction.ONE_QUARTER).normalize();
        ExactRotation option2 = option1.add(Fraction.ONE_HALF).normalize();
        ExactRotation motion = ExactRotation.fromXY(motionDir.x, motionDir.y);
        ExactRotation result;
        // pick the option which is "closer" to the motionDir
        if (option1.minSweep(motion).abs().compareTo
                (option2.minSweep(motion).abs()) <= 0)
            result = option1;
        else
            result = option2;
        return result;
    }
    /** A rational approximation to 1/sqrt(2), to undo the scaling of
     *  {@link Position.Flag#ROT8} positions and diagonal unit vectors. */
    private static final Fraction ONE_OVER_ROOT2 = Fraction.valueOf(29, 41);
    /** Convert a rotation into a vector of (approximately) unit length;
     *  (0,0) if the rotation is null. */
    private static Point unit(ExactRotation r) {
        if (r == null) return Point.ZERO;
        Point p = new Point(r.toX(), r.toY());
        // the 'squared off' circle puts diagonals sqrt(2) too far out
        if (p.x.abs().equals(Fraction.ONE) && p.y.abs().equals(Fraction.ONE))
            p = p.multiply(ONE_OVER_ROOT2);
        return p;
    }
    /** Return the location of the given position, undoing the scaling of
     *  {@link Position.Flag#ROT8} positions. */
    private static Point point(Position p) {
        Point pt = new Point(p.x, p.y);
        return p.flags.contains(Position.Flag.ROT8) ?
            pt.multiply(ONE_OVER_ROOT2) : pt;
    }
    /** The vector from start to finish. */
    private Point chord() {
        return point(to).subtract(point(from));
    }
    /** A third of the square root of {@code f}, with the square root
     *  rounded to a multiple of 1/64 (so exact for 0, 1, 4, etc). */
    private static Fraction thirdOfSqrt(Fraction f) {
        return Fraction.valueOf
            ((int) Math.round(Math.sqrt(f.doubleValue()) * 64), 64 * 3);
    }
    /** The fraction of the way from each end of a circular arc to the
     *  intersection of the arc's tangents at which the bezier's control
     *  point should go, for an arc of 1/4 and 1/8 turn.  These are
     *  rational approximations of (4/3)tan(t/4)/tan(t/2), for a turn of
     *  angle t. */
    private static final Fraction ARC_QUARTER = Fraction.valueOf(11, 20),
        ARC_EIGHTH = Fraction.valueOf(16, 25);
    /** Compute midpoint between given exact rotations, in minimum sweep
     *  direction.  Breaks ties in CCW direction.
     * @doc.test
     *  js> DancerPath.midPoint(ExactRotation.ONE_EIGHTH, ExactRotation.SEVEN_EIGHTHS).normalize();
     *  0
     *  js> DancerPath.midPoint(ExactRotation.SEVEN_EIGHTHS, ExactRotation.ONE_EIGHTH).normalize();
     *  0
     *  js> DancerPath.midPoint(ExactRotation.ONE_EIGHTH, ExactRotation.FIVE_EIGHTHS).normalize();
     *  7/8
     *  js> DancerPath.midPoint(ExactRotation.FIVE_EIGHTHS, ExactRotation.ONE_EIGHTH).normalize();
     *  7/8
     */
    // only public so we can target it with doc tests
    public static ExactRotation midPoint(ExactRotation a, ExactRotation b) {
        return a.add(a.minSweep(b).divide(Fraction.TWO));
    }
    /** Return a low-level {@link DancerBezierPath} for this
     *  {@link DancerPath}. */
    public DancerBezierPath bezier(Fraction startTime) {
        return new DancerBezierPath
            (startTime, time, bezierPath(), bezierDirection());
    }
    /** Return a 2D bezier describing the dancer's complete path.  The 't'
     *  parameter of the bezier should vary from 0 to 1 over {@link #time}
     *  beats.
     */
    public Bezier2D bezierPath() {
        Point p1 = point(this.from), p4 = point(this.to);
        ExactRotation r1 = tangentStartRotation(), r4 = tangentFinishRotation();
        Point t1 = unit(r1), t4 = unit(r4);
        if (r1 != null) {
            // If the tangents turn by 1/4 or 1/8, and they meet ahead of
            // the start and behind the finish, make a circular arc (or a
            // stretched one, if the tangents meet at different distances).
            Fraction turn = r1.minSweep(r4).abs(), lambda = null;
            if (turn.equals(Fraction.ONE_QUARTER)) lambda = ARC_QUARTER;
            if (turn.equals(Fraction.ONE_EIGHTH)) lambda = ARC_EIGHTH;
            if (lambda != null) {
                // solve p1 + s*t1 = p4 - u*t4
                Point d = p4.subtract(p1);
                Fraction det = t1.x.multiply(t4.y).subtract(t1.y.multiply(t4.x));
                Fraction s = d.x.multiply(t4.y).subtract(d.y.multiply(t4.x))
                    .divide(det);
                Fraction u = t1.x.multiply(d.y).subtract(t1.y.multiply(d.x))
                    .divide(det);
                if (s.compareTo(Fraction.ZERO) > 0 &&
                    u.compareTo(Fraction.ZERO) > 0)
                    return new Bezier2D
                        (p1, p1.add(t1.multiply(lambda.multiply(s))),
                         p4.subtract(t4.multiply(lambda.multiply(u))), p4);
            }
        }
        // Otherwise the handles are a third of the length of the chord.
        Fraction scale = thirdOfSqrt(p1.dist2(p4));
        return new Bezier2D(p1, p1.add(t1.multiply(scale)),
                            p4.subtract(t4.multiply(scale)), p4);
    }
    /** Return a 2D bezier describing the dancer's facing direction.  The 't'
     *  parameter of the bezier should vary from 0 to 1 over {@link #time}
     *  beats.  The ratio between the 'y' and 'x' components of the returned
     *  bezier gives the arctangent of the facing direction at time 't'.
     */
    public Bezier2D bezierDirection() {
        // if tangentStart and tangentFinish are lined up with the path,
        // then just return bezierPath().
        ExactRotation startTan = tangentStartRotation(),
            endTan = tangentFinishRotation();
        if (startTan != null && startTan.equals(from.facing) &&
            endTan.equals(to.facing))
            return bezierPath().tangent();
        // if facingStart == facingFinish, return a constant path for that
        // facing direction.
        if (from.facing.equals(to.facing)) {
            ExactRotation facing = (ExactRotation) from.facing;
            Point p = new Point(facing.toX(), facing.toY());
            return new Bezier2D(p, p); // linear/constant
        }
        // otherwise return a bezier which just linearly transitions from
        // facingStart to facingFinish
        // note that facingStart and facingFinish must not be directly opposed
        // or the resulting bezier will travel through 0,0.
        ExactRotation startRot = (ExactRotation) from.facing;
        ExactRotation endRot = (ExactRotation) to.facing;
        Point start = new Point(startRot.toX(), startRot.toY());
        Point end = new Point(endRot.toX(), endRot.toY());
        // We'd really want the bezier approximation to a circular arc from
        // start to end, but approximate it roughly by adding a midpoint.
        // This also ensures that the resulting bezier doesn't travel though
        // 0,0 if startRot and endRot are 180-degrees apart (but we'll
        // arbitrarily decide to turn CCW in that case).
        ExactRotation midRot = midPoint(startRot, endRot);
        Point mid = new Point(midRot.toX(), midRot.toY());
        return new Bezier2D(start, mid, end); // quasi-linear
    }

    /** Return true iff this {@link DancerPath} corresponds to
     *  "standing still"; ie, it just syncs time and doesn't change any of
     *  a dancer's state.
     */
    public boolean isStandStill() {
        // xxx: are we going to have to remove position flags from this
        //      comparison at some point?
        return this.from.equalsIgnoringFlags(this.to);
    }
    /** Return an equivalent {@link DancerPath} that completes in an adjusted
     * amount of time.
     */
    public DancerPath scaleTime(Fraction amount) {
        if (amount.equals(Fraction.ONE)) return this; // easy case!
        return new DancerPath
            (from, to, time.multiply(amount), pointOfRotation, flags);
    }
    /** Return a {@link DancerPath} like this one, except with the 'to' and
     * 'from' positions warped to those given.
     */
    public DancerPath translate(Position from, Position to) {
        // a dancer moved from where they stood was adjusted -- unless
        // they were told to sashay, and breathing had only taken up
        // their move (as in a half sashay)
        Set<Flag> fl = this.flags;
        if (isStandStill() && !(from.x.equals(to.x) && from.y.equals(to.y)) &&
            !fl.contains(Flag.SASHAY_START) && !fl.contains(Flag.SASHAY_FINISH)) {
            fl = EnumSet.of(Flag.ADJUSTED);
            fl.addAll(this.flags);
        }
        return new DancerPath(from, to, this.time, this.pointOfRotation, fl);
    }
    /** Return a {@link DancerPath} like this one, except with mirrored
     *  position.
     *  @see Position#mirror(boolean)
     */
    public DancerPath mirror(boolean invertLeft) {
        return new DancerPath(this.from.mirror(invertLeft),
                              this.to.mirror(invertLeft),
                              this.time, this.pointOfRotation, this.flags);
    }

    @Override
    public String toString() {
        ToStringBuilder tsb =
            new ToStringBuilder(this, ToStringStyle.SHORT_PREFIX_STYLE)
            .append("from", from)
            .append("to", to)
            .append("time", time.toProperString())
            .append("pointOfRotation", pointOfRotation);
        if (!flags.isEmpty())
            tsb = tsb.append("flags", flags);
        return tsb.toString();
    }
}
