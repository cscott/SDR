package net.cscott.sdr.calls.ast;

import static net.cscott.sdr.calls.parser.CallFileLexer.PRIM;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

import net.cscott.sdr.calls.ExactRotation;
import net.cscott.sdr.calls.parser.AstParser;
import net.cscott.sdr.calls.transform.TransformVisitor;
import net.cscott.sdr.calls.transform.ValueVisitor;
import net.cscott.sdr.util.Fraction;


/**
 * A {@link Prim} represents a primitive action: a certain distance traveled
 * forward and to the side, while rotating a certain amount, performed
 * in a certain number of beats.  {@link Prim} is a leaf node in a our AST.
 * @author C. Scott Ananian
 * @version $Id: Prim.java,v 1.12 2007-03-07 19:56:21 cananian Exp $
 */
public class Prim extends SeqCall {
    /** The {@link Direction} enumeration tells whether the movement
     * is relative to the center of the formation. */
    public static enum Direction {
        /** Directions are not relative to formation: positive is
         *  right/forward/cw; negative is left/backward/ccw. */
        ASIS,
        /** Directions are relative to formation: positive is "toward the
         * center" and negative is "away from the center".  This lets one
         * definition serve dancers on either side of the center, where
         * {@link #ASIS} would need a separate definition for each side. */
        IN,
        /** Directions are relative to the sweep direction: positive is
         * "continuing in sweep direction" and negative is "away from
         * sweep direction". */
        SWEEP,
        /** Directions are relative to the roll direction: movement
         *  direction is as if roll were sweep. */
        ROLL;
        /**
         * Lowercase string for a {@link Direction} name.
         */
        public String lower() {
            return toString().toLowerCase();
        }
    };
    /** The {@link Flag} enumeration represents various properties of the
     *  movement described by this {@link Prim}. */
    public static enum Flag {
        /** This flag indicates that this motion involves a left
         * shoulder pass (left/mirror concepts, "cross" calls which
         * start with adjacent crossers, etc).  Lack of this flag
         * indicates that, like most motions, a right shoulder pass is
         * to be used (for example, for "cross" calls where the
         * crossers start far apart).
         */
        PASS_LEFT,
        /** The {@link #FORCE_ARC} flag helps distinguish between (say)
         * "pass thru and quarter in" and "split counter rotate 1/4".  Both
         * of these involve traveling forward and turning, but the latter
         * is an arcing motion (hence {@link #FORCE_ARC} would be set) while
         * the former is a straight line path (hence {@link #FORCE_ARC} would
         * not be set).
         */
        FORCE_ARC,
        /**
         * Set the roll direction to the right after this Prim, even
         * if the movement doesn't call for it.  (Useful in circle
         * left definition, left cross chain thru, etc.)
         */
        FORCE_ROLL_RIGHT,
        /**
         * Set the roll direction to the left after this Prim, even
         * if the movement doesn't call for it.  (Useful in circle
         * right definition, cross chain thru, etc.)
         */
        FORCE_ROLL_LEFT,
        /**
         * Set the roll direction to "none" after this Prim, even
         * if the movement seems to call for a roll.
         */
        FORCE_ROLL_NONE,
        /**
         * Keep the roll direction from the previous path.
         */
        PRESERVE_ROLL,
        /**
         * Keep the sweep direction from the previous path.
         */
        PRESERVE_SWEEP,
        /**
         * Begin the movement with a sashay (instead of stepping forward).
         */
        SASHAY_START,
        /**
         * Finish the movement with a sashay (instead of a forward step).
         */
        SASHAY_FINISH,
        /**
         * The dancer doesn't hold anyone's left hand where this prim
         * ends, even if someone is next to them: as halfway through a
         * "lead right", where the beaus of the two couples are side by
         * side.  This sets
         * {@link net.cscott.sdr.calls.Position.Flag#NO_LEFT_HAND} on the
         * position the prim ends at.  In a call definition, "no-hands"
         * is short for "no-left-hand no-right-hand": in a do-sa-do, you
         * don't join hands at the 1/4 and 3/4 marks, even though you are
         * adjacent.
         * <p>GRAB_LEFT_HAND / GRAB_RIGHT_HAND may come later: they
         * would keep a handhold that automatic handholding would drop;
         * nothing needs that yet, since dancers too far apart to hold
         * hands are fixed by changing the prims to keep them close
         * enough.</p>
         */
        NO_LEFT_HAND,
        /**
         * The dancer doesn't hold anyone's right hand where this prim
         * ends; see {@link #NO_LEFT_HAND}.
         */
        NO_RIGHT_HAND,
        /**
         * The dancer doesn't hold anyone's inside hand where this prim
         * ends: the hand toward the center of the formation, as for
         * {@link Direction#IN}.  This lets one definition serve both
         * right- and left-hand miniwaves.  It is evaluated to
         * {@link #NO_LEFT_HAND} or {@link #NO_RIGHT_HAND}.
         */
        NO_INSIDE_HAND,
        /**
         * The dancer doesn't hold anyone's outside hand where this prim
         * ends: the hand away from the center; see
         * {@link #NO_INSIDE_HAND}.
         */
        NO_OUTSIDE_HAND,
        /**
         * Heaven help me, someday I might implement "ladies in, men sashay."
         */
        SKIRT_WORK,
        /**
         * This prim ends in a "1/8 rotated" spot, see
         * {@link net.cscott.sdr.calls.Position.Flag#ROT8}.
         * This indicates that the movement ends a factor of sqrt(2) out from
         * its 'real' position, due to our "squared circle" approximation.
         */
        ROT8;

        /**
         * Returns true iff the given string names a valid {@link Prim.Flag},
         * or is the "NO_HANDS" shorthand.
         */
        public static boolean contains(String s) {
            if (s.equals("NO_HANDS")) return true;
            for (Flag f : values())
                if (f.name().equals(s)) return true;
            return false;
        }
        /**
         * Return the flags named by the given (canonical) string: "NO_HANDS"
         * names both {@link #NO_LEFT_HAND} and {@link #NO_RIGHT_HAND}.
         */
        public static Set<Flag> parse(String s) {
            if (s.equals("NO_HANDS"))
                return EnumSet.of(NO_LEFT_HAND, NO_RIGHT_HAND);
            return EnumSet.of(valueOf(s));
        }
        /**
         * Normalize a {@link Prim.Flag} name: convert to uppercase, and
         * convert dashes to underscores.
         */
        public static String canon(String s) {
            return s.toUpperCase().replace('-','_');
        }
    };
    /** Amount of movement in the 'sashay' direction (dancer's right/left). */
    public final Fraction x;
    /** Amount of movement in the 'walking' direction (dancer forward and back). */
    public final Fraction y;
    /** Amount of rotation. */
    public final ExactRotation rot;
    /** Is the movement direction relative to the center of the formation? */
    public final Direction dirX, dirY, dirRot;
    /** The number of beats which this motion should take. */
    public final Fraction time;
    /** Flags refining this motion. */
    public final Set<Flag> flags;

    public Prim(Direction dirX, Fraction x, Direction dirY, Fraction y,
                Direction dirRot, ExactRotation rot, Fraction time,
                Flag... flags) {
        super(PRIM);
        this.x = x; this.y = y; this.rot = rot; this.time = time;
        this.dirX = dirX; this.dirY = dirY; this.dirRot = dirRot;
        // somewhat awkward initialization of read-only this.flags
        Set<Flag> es = EnumSet.noneOf(Flag.class);
        es.addAll(Arrays.asList(flags));
        this.flags = Collections.unmodifiableSet(es);
        // sanity-checking
        assert ((this.flags.contains(Flag.FORCE_ROLL_RIGHT)?1:0)+
                (this.flags.contains(Flag.FORCE_ROLL_LEFT)?1:0)+
                (this.flags.contains(Flag.FORCE_ROLL_NONE)?1:0)+
                (this.flags.contains(Flag.PRESERVE_ROLL)?1:0)) <= 1 :
        "FORCE_ROLL_RIGHT, FORCE_ROLL_LEFT, FORCE_ROLL_NONE, and PRESERVE_ROLL are exclusive.";
    }
    @Override
    public Expr parts() { return Expr.literal(Fraction.ONE); }
    @Override
    public boolean isIndeterminate() { return false; }

    public static final Prim STAND_STILL =
        new Prim(Direction.ASIS,Fraction.ZERO, Direction.ASIS,Fraction.ZERO,
                 Direction.ASIS,ExactRotation.ZERO, Fraction.ONE,
                 Flag.PRESERVE_ROLL, Flag.PRESERVE_SWEEP);
    // support visitor
    @Override
    public <T> SeqCall accept(TransformVisitor<T> v, T t) {
        return v.visit(this, t);
    }
    @Override
    public <RESULT,CLOSURE>
    RESULT accept(ValueVisitor<RESULT,CLOSURE> v, CLOSURE cl) {
        return v.visit(this, cl);
    }
    // utility methods
    @Override
    public String argsToString() {
        StringBuilder sb = new StringBuilder();
        if (dirX!=Direction.ASIS) { sb.append(dirX.lower()); sb.append(" "); }
        sb.append(x.toProperString()); sb.append(", ");
        if (dirY!=Direction.ASIS) { sb.append(dirY.lower()); sb.append(" "); }
        sb.append(y.toProperString()); sb.append(", ");
        if (dirRot!=Direction.ASIS) {
            sb.append(dirRot.lower()); sb.append(" ");
            sb.append(rot.toString());
        } else {
            sb.append(rot.toRelativeString());
        }
        sb.append(", ");
        sb.append(time.toProperString());
        for (Flag f: flags) {
            sb.append(", ");
            sb.append(f);
        }
        return sb.toString();
    }
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Prim p)) return false;
        return dirX == p.dirX && Objects.equals(x, p.x) &&
            dirY == p.dirY && Objects.equals(y, p.y) &&
            dirRot == p.dirRot && Objects.equals(rot, p.rot) &&
            Objects.equals(time, p.time) &&
            Objects.equals(flags, p.flags);
    }
    @Override
    public int hashCode() {
        if (hashCode==0)
            hashCode = Objects.hash(x, y, rot, time, dirX, dirY, dirRot,
                                    flags);
        return hashCode;
    }
    private transient int hashCode = 0;

    // Factory methods
    /** Create a new Prim, identical to this one except that the time
     * is scaled by the given fraction. */
    public Prim scaleTime(Fraction f) {
        if (Fraction.ONE.equals(f)) return this;
        return new Prim(dirX, x, dirY, y, dirRot, rot,
                        time.multiply(f),
                        flags.toArray(new Flag[flags.size()]));
    }
    /** Factory: creates new Prim only if it would differ from this. */
    public Prim build(Direction dirX, Fraction x, Direction dirY, Fraction y,
                      Direction dirRot, ExactRotation rot, Fraction time,
                      Flag... flags) {
        Prim p = new Prim(dirX, x, dirY, y, dirRot, rot, time, flags);
        if (this.equals(p)) return this;
        return p;
    }
    public static Prim valueOf(String s) throws IllegalArgumentException {
        try {
            return new AstParser(s).prim();
        } catch (org.antlr.runtime.RecognitionException e) {
            throw new IllegalArgumentException("Bad Prim: "+s);
        }
    }
}
