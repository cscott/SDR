package net.cscott.sdr.calls.continuation;

import java.util.List;

import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Apply;

/**
 * A way to put a continuation back together with the call it continues.
 * <p>
 * The {@link Scheduler} asks each of its strategies, in order, for
 * readings of "{@code continued} followed by {@code continuation}", and
 * takes the first reading which the dancers can dance without changing
 * anything they have already danced.  Strategies can be general (re-parse
 * the joined words; see {@link Reassociations#JOINED_TEXT}) or encode a
 * bit of square dance knowledge (see
 * {@link Reassociations#WHILE_OTHERS_IN_SEQUENCE}).
 * </p>
 */
@FunctionalInterface
public interface Reassociation {
    /**
     * Return the readings this strategy proposes, best first.  An empty
     * list means this strategy has nothing to say about this continuation.
     *
     * @param program the program being danced
     * @param continued the current reading of the call being continued
     * @param continuation the words of the continuation
     * @throws net.cscott.sdr.calls.BadCallException to explain why this
     *   strategy (which would otherwise apply) has no reading
     */
    List<Apply> readings(Program program, Reading continued,
                         String continuation);
}
