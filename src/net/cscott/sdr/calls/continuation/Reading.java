package net.cscott.sdr.calls.continuation;

import java.util.Map;

import net.cscott.sdr.calls.DanceProgram;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Seq;
import net.cscott.sdr.util.Fraction;

/**
 * One reading of what the caller said: the words, the call they were
 * parsed to, and how the dancers dance it from a given formation.
 * The {@link DanceState} holds the raw dancer paths, as the evaluator
 * made them, and not the paths smoothed for animation.
 *
 * @param text what the caller said, without any {@code ...}
 * @param call the call
 * @param ds the call, danced from its starting formation at time zero
 */
public record Reading(String text, Apply call, DanceState ds) {
    /** Dance {@code call} from {@code start}.
     * @throws net.cscott.sdr.calls.BadCallException if the call can't be
     *   danced from there
     */
    public static Reading dance(DanceProgram dance,
                                Map<String,String> properties,
                                Formation start, String text, Apply call) {
        DanceState ds = new DanceState(dance, start, properties);
        Evaluator.breathedEval(start, new Seq(call)).evaluateAll(ds);
        return new Reading(text, call, ds);
    }
    /** The formation the call starts from. */
    public Formation start() {
        return ds.formations().get(0).formation;
    }
    /** How long the call takes, in beats. */
    public Fraction duration() {
        return ds.currentTime();
    }
    /** The call, in the short form used by the call definition lists,
     *  for example {@code as couples(and roll(trade))}. */
    public String toShortString() {
        return call.call.simplify().toShortString();
    }
}
