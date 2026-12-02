package net.cscott.sdr.calls.continuation;

import java.util.List;

import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Apply;

/**
 * A reading of words which aren't (yet) a call, because the caller hasn't
 * finished it.  "Lines slide thru" isn't a call, but it is the start of
 * "lines slide thru ... thru", the C2 concept "lines {@code <anything>}
 * thru" applied to "slide thru".  The dancers can start dancing that,
 * expecting to hear "thru".
 * <p>
 * The grammar can't parse "lines {@code <anything>} thru" (it can't tell
 * which "thru" ends the concept), but as a continuation, "... thru" is
 * easy: it is a closing bracket for the "lines" opened earlier.
 * </p>
 */
@FunctionalInterface
public interface Anticipation {
    /** A reading the dancers can start dancing.
     * @param call the call to dance
     * @param expecting the continuation which finishes this reading, or
     *   {@code null} if the words are already a complete call */
    record Provisional(Apply call, String expecting) { }

    /**
     * Return the readings this anticipation proposes for {@code words},
     * best first.  An empty list means it has nothing to say about them.
     */
    List<Provisional> anticipate(Program program, String words);
}
