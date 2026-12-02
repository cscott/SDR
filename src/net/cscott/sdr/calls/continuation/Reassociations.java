package net.cscott.sdr.calls.continuation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.grm.EmitANTLRv3;

/**
 * The standard {@link Reassociation} strategies.
 *
 * @doc.test Each strategy proposes readings; the scheduler checks them.
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> function r(text) {
 *    >   let call = null;
 *    >   try { call = CallDB.INSTANCE.parse(Program.C4, text); } catch (e) { }
 *    >   return new Reading(text, call, null);
 *    > }
 *  js> function show(strategy, text, cont) {
 *    >   let l = strategy.readings(Program.C4, r(text), cont), o = [];
 *    >   for (let i = 0; i < l.size(); i++)
 *    >     o.push(l.get(i).call.simplify().toShortString());
 *    >   return o.length ? o.join(" | ") : "(none)";
 *    > }
 *  js> show(Reassociations.JOINED_TEXT, "as couples trade", "and roll")
 *  as couples(and roll(trade))
 *  js> show(Reassociations.RIGHT_SPINE, "as couples tandem trade", "and roll")
 *  as couples(tandem(and roll(trade))) | as couples(and roll(tandem(trade))) | and roll(as couples(tandem(trade)))
 *  js> show(Reassociations.CROSS_CHAIN_AND_ROLL, "cross chain thru", "and roll")
 *  cross chain and roll(1/2)
 *  js> show(Reassociations.CROSS_CHAIN_AND_ROLL, "swing thru", "and roll")
 *  (none)
 *  js> show(Reassociations.CROSS_CHAIN_AND_ROLL, "cross chain thru", "twice")
 *  (none)
 *  js> show(Reassociations.LINES_THRU, "lines swing thru", "thru")
 *  lines thru(swing thru)
 *  js> show(Reassociations.WHILE_OTHERS_IN_SEQUENCE, "heads lead right",
 *    >      "while the sides u turn back")
 *  and(anyone while others(HEAD, lead right, nothing), anyone while others(SIDE, u turn back, nothing))
 *  js> show(Reassociations.WHILE_OTHERS_IN_SEQUENCE, "heads lead right",
 *    >      "while the others u turn back")
 *  and(anyone while others(HEAD, lead right, nothing), anyone while others(HEAD, nothing, u turn back))
 */
@Doctests
public final class Reassociations {
    private Reassociations() { }

    /** Re-parse the joined words of the call and its continuation.  This
     *  gives the grammar's own reading, precedence included: "as couples
     *  trade ... and roll" is {@code as couples(and roll(trade))}, but "as
     *  couples trade ... and individually roll" is
     *  {@code and individually roll(as couples(trade))}. */
    public static final Reassociation JOINED_TEXT =
        (program, continued, continuation) -> Collections.singletonList
            (CallDB.INSTANCE.parse(program, join(continued, continuation)));

    /** Parse the continuation by itself (see
     *  {@link CallDB#parseContinuation}) and attach it to each node on the
     *  right edge of the continued call's parse tree, innermost first.
     *  For "as couples tandem trade ... and roll" that gives
     *  {@code as couples(tandem(and roll(trade)))}, then
     *  {@code as couples(and roll(tandem(trade)))}, then
     *  {@code and roll(as couples(tandem(trade)))}. */
    public static final Reassociation RIGHT_SPINE =
        (program, continued, continuation) -> {
            Expr cont = CallDB.INSTANCE.parseContinuation(program,
                                                          continuation);
            List<Apply> result = new ArrayList<>();
            for (Expr e : attach(continued.call().call, cont))
                result.add(new Apply(e));
            return result;
        };

    /** "Cross chain thru ... and roll" means the C1 call "cross chain and
     *  roll".  The two put the dancers in the same places, but the named
     *  call is the comfortable way to dance it. */
    public static final Reassociation CROSS_CHAIN_AND_ROLL =
        continuing("and roll", (program, continued, m) -> parseAll(program,
            continued.text().replaceFirst
                ("^(.*)\\bcross chain thru( but turn the star .*)?$",
                 "$1cross chain and roll$2"),
            continued.text()));

    /** "Lines slide thru ... thru": the second "thru" ends the C2 concept
     *  "lines {@code <anything>} thru".  The grammar can't parse this, so
     *  the call lists spell it "lines thru {@code <anything>}".  (When
     *  the dancers anticipated the "thru", the scheduler doesn't need
     *  this; see {@link Anticipations#LINES_THRU}.) */
    public static final Reassociation LINES_THRU =
        continuing("thru", (program, continued, m) -> parseAll(program,
            continued.text().replaceFirst("^lines (.+)$", "lines thru $1"),
            continued.text()));

    /** "Heads lead right ... while the sides u turn back", when the
     *  continuation comes too late for the sides to have started with the
     *  heads: the heads finish their call, then the others dance theirs.
     *  This is what real dancers do when the caller is slow; when the two
     *  calls are independent, it ends in the same formation. */
    public static final Reassociation WHILE_OTHERS_IN_SEQUENCE =
        continuing("while the (\\S+) (.+)", (program, continued, m) -> {
            Expr first = continued.call().call;
            if (!first.atom.equals("anyone while others") ||
                !isNothing(first.args.get(2)))
                return Collections.emptyList();
            Expr second;
            if (m.group(1).equals("others")) {
                Expr y = CallDB.INSTANCE.parse(program, m.group(2)).call;
                second = new Expr("anyone while others", first.args.get(0),
                                  Expr.literal("nothing"), y);
            } else {
                second = CallDB.INSTANCE.parse
                    (program, m.group(1)+" "+m.group(2)).call;
            }
            return Collections.singletonList
                (new Apply(new Expr("and", first, second)));
        });

    /** The strategies a {@link Scheduler} uses unless told otherwise,
     *  in order. */
    public static final List<Reassociation> STANDARD =
        Collections.unmodifiableList(List.of
            (CROSS_CHAIN_AND_ROLL, JOINED_TEXT, RIGHT_SPINE,
             WHILE_OTHERS_IN_SEQUENCE, LINES_THRU));

    /** A strategy which only applies to a particular continuation, for
     *  example "thru" or "while the {@code <who>} {@code <call>}". */
    @FunctionalInterface
    public interface Keyed {
        /** Return readings, best first, given the call being continued and
         *  the continuation, matched against the key. */
        List<Apply> readings(Program program, Reading continued, Matcher m);
    }
    /** A strategy which proposes nothing unless the whole continuation
     *  matches {@code regex}.  Many reassociations depend on exactly
     *  what the continuation is: "... thru" closes "lines", "... while
     *  the sides" adds a second group of dancers, and so on. */
    public static Reassociation continuing(String regex, Keyed strategy) {
        Pattern p = Pattern.compile(regex);
        return (program, continued, continuation) -> {
            Matcher m = p.matcher(continuation.trim());
            if (!m.matches()) return Collections.emptyList();
            return strategy.readings(program, continued, m);
        };
    }
    /** Parse {@code words}, unless a rewrite left them as they were. */
    private static List<Apply> parseAll(Program program, String words,
                                        String unchanged) {
        if (words.equals(unchanged)) return Collections.emptyList();
        return Collections.singletonList(CallDB.INSTANCE.parse(program, words));
    }

    /** The words of a call followed by its continuation. */
    public static String join(Reading continued, String continuation) {
        return continued.text().trim() + " " + continuation.trim();
    }

    /** Attach {@code cont} at each node on the right edge of {@code e},
     *  innermost first. */
    private static List<Expr> attach(Expr e, Expr cont) {
        List<Expr> result = new ArrayList<>();
        int i = spineChild(e);
        if (i >= 0) {
            for (Expr inner : attach(e.args.get(i), cont)) {
                List<Expr> args = new ArrayList<>(e.args);
                args.set(i, inner);
                result.add(e.build(e.atom, args));
            }
        }
        result.add(fillHole(cont, e));
        return result;
    }
    /** The index of the argument of {@code e} which continues its right
     *  edge: its last argument which is a call, skipping "nothing".
     *  Returns -1 if there is none. */
    private static int spineChild(Expr e) {
        if (e.atom.equals("literal")) return -1;
        for (int i = e.args.size() - 1; i >= 0; i--) {
            Expr arg = e.args.get(i);
            if (isNothing(arg)) continue;
            if (isCall(arg)) return i;
        }
        return -1;
    }
    private static boolean isCall(Expr e) {
        if (!e.atom.equals("literal")) return true;
        try {
            CallDB.INSTANCE.lookup(e.args.get(0).atom);
            return true;
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
    private static boolean isNothing(Expr e) {
        return e.atom.equals("literal") &&
            e.args.get(0).atom.equals("nothing");
    }
    private static Expr fillHole(Expr cont, Expr filler) {
        if (cont.atom.equals("literal")) {
            return cont.args.get(0).atom.equals(EmitANTLRv3.CONTINUATION_HOLE)
                ? filler : cont;
        }
        List<Expr> args = new ArrayList<>(cont.args.size());
        for (Expr arg : cont.args)
            args.add(fillHole(arg, filler));
        return cont.build(cont.atom, args);
    }
}
