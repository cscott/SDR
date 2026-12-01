/**
 * Continuations: calls which the caller gives in more than one piece.
 * <p>
 * A caller leads the dancers: "chain reaction" comes first, and "and
 * roll" arrives near the end of it.  The {@link
 * net.cscott.sdr.calls.continuation.Scheduler} keeps the calls being
 * danced, and puts each continuation back together with the call it
 * continues, using a list of {@link
 * net.cscott.sdr.calls.continuation.Reassociation} strategies.  A
 * reading of the whole call is accepted only if it would not change what
 * the dancers have already danced; see {@link
 * net.cscott.sdr.calls.continuation.PathComparison}.
 * </p><p>
 * In PMSD transcripts, {@code ...} splits a line into a call and its
 * continuations; see {@link net.cscott.sdr.PMSD}.
 * </p>
 */
package net.cscott.sdr.calls.continuation;
