package net.cscott.sdr.calls.continuation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.continuation.Anticipation.Provisional;

/**
 * The standard {@link Anticipation}s.
 *
 * @doc.test "Lines slide thru" may be "lines thru(slide)", or the start
 *  of "lines thru(slide thru)"; "lines slide thru thru" is complete:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> function show(words) {
 *    >   let l = Anticipations.LINES_THRU.anticipate(Program.C2, words);
 *    >   let o = [];
 *    >   for (let i = 0; i < l.size(); i++)
 *    >     o.push(l.get(i).call().call.simplify().toShortString() +
 *    >            (l.get(i).expecting() ? " ... "+l.get(i).expecting() : ""));
 *    >   return o.length ? o.join(" | ") : "(none)";
 *    > }
 *  js> show("lines slide thru")
 *  lines thru(slide) | lines thru(slide thru) ... thru
 *  js> show("lines slide thru thru")
 *  lines thru(slide thru)
 *  js> show("couples slide thru")
 *  (none)
 */
@Doctests
public final class Anticipations {
    private Anticipations() { }

    private static final Pattern LINES = Pattern.compile("lines (.+)");
    private static final Pattern THRU = Pattern.compile("(.+) thru");

    /** C2 "lines {@code <anything>} thru".  If the words end in "thru",
     *  it may be the one which ends the concept; otherwise (or as well)
     *  the dancers expect to hear "thru" soon. */
    public static final Anticipation LINES_THRU = (program, words) -> {
        Matcher m = LINES.matcher(words.trim());
        if (!m.matches()) return Collections.emptyList();
        String w = m.group(1);
        List<Provisional> result = new ArrayList<>();
        Matcher t = THRU.matcher(w);
        if (t.matches())
            add(result, program, "lines thru "+t.group(1), null);
        add(result, program, "lines thru "+w, "thru");
        return result;
    };

    /** The anticipations a {@link Scheduler} uses unless told otherwise,
     *  in order. */
    public static final List<Anticipation> STANDARD = List.of(LINES_THRU);

    private static void add(List<Provisional> result, Program program,
                            String words, String expecting) {
        try {
            result.add(new Provisional(CallDB.INSTANCE.parse(program, words),
                                       expecting));
        } catch (BadCallException e) {
            // not a call in this program
        }
    }
}
