package net.cscott.sdr.calls.marpa;

import java.util.List;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.marpa.Forest.Parse;

/**
 * Parses calls with the {@link Recognizer} and {@link Forest}, using the
 * {@link CallGrammar} for a program.  This will replace the ANTLR parser
 * in {@link net.cscott.sdr.calls.CallDB#parse}; for now the two run side
 * by side (see {@link Compare}).
 *
 * @doc.test Precedence picks among the parses:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> function p(s) {
 *    >   return MarpaParser.parse(Program.C4, s).call.simplify().toShortString();
 *    > }
 *  js> p("trade and roll")
 *  and roll(trade)
 *  js> p("tandem trade and roll")
 *  tandem(and roll(trade))
 *  js> p("tandem trade and individually roll")
 *  and individually roll(tandem(trade))
 *  js> p("trade and roll twice")
 *  _fractional(2, and roll(trade))
 *  js> p("square thru 3 1/2")
 *  square thru(3 1/2)
 *  js> p("swing thru three and a half times")
 *  _fractional(3 1/2, swing thru)
 *  js> p("do half of a tandem trade and roll")
 *  _half(tandem(and roll(trade)))
 *  js> p("do half of a trade and roll")
 *  and roll(_half(trade))
 * @doc.test Rule priorities pick among the parses precedence allows:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> function p(s) {
 *    >   return MarpaParser.parse(Program.C4, s).call.simplify().toShortString();
 *    > }
 *  js> p("heads down the middle and roll")
 *  down the middle(HEAD, roll)
 *  js> p("change the centers the k")
 *  _anything the k(change the centers)
 *  js> p("change the centers swing thru")
 *  change the(anyone while others(CENTER, swing thru, nothing))
 * @doc.test The state after each word:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> r = MarpaParser.recognize(Program.PLUS, "swing thru and roll"); undefined
 *  js> [r.complete(1), r.complete(2), r.complete(3), r.complete(4)]
 *  true,true,false,true
 *  js> r.expected(3).contains("roll")
 *  true
 */
@Doctests
public final class MarpaParser {
    private MarpaParser() { }

    /** The number of different parses the forest keeps for each node. */
    public static final int LIMIT = 8;

    /** Run the recognizer over {@code s}. */
    public static Recognizer recognize(Program program, String s) {
        return new Recognizer(CallGrammar.forProgram(program),
                              Token.tokenize(s));
    }
    /** The parses of {@code s}, best first. */
    public static List<Parse> parses(Program program, String s) {
        return new Forest(recognize(program, s), LIMIT).parses();
    }
    /** The best parse of {@code s}. */
    public static Apply parse(Program program, String s) {
        List<Parse> l = parses(program, s);
        if (l.isEmpty() || l.get(0).value() == null)
            throw new BadCallException("Not on list: "+s);
        return new Apply((Expr) l.get(0).value());
    }
}
