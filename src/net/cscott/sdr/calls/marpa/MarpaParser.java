package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.marpa.Forest.Parse;

/**
 * Parses calls with the {@link Recognizer} and {@link Forest}, using the
 * {@link CallGrammar} for a program.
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
 * @doc.test A pause (a comma) is a one-sided parenthesis:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> function p(s) {
 *    >   return MarpaParser.parse(Program.C4, s).call.simplify().toShortString();
 *    > }
 *  js> p("tandem trade, and roll")
 *  and roll(tandem(trade))
 *  js> p("do half of a, trade and roll")
 *  _half(and roll(trade))
 *  js> p("tandem, trade, and roll")
 *  and roll(tandem(trade))
 *  js> p("trade and circulate, and roll")
 *  and roll(and(trade, circulate))
 *  js> p("trade and circulate and roll")
 *  and(trade, and roll(circulate))
 * @doc.test The state after each word:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> r = MarpaParser.recognize(Program.PLUS, "swing thru and roll"); undefined
 *  js> [r.complete(1), r.complete(2), r.complete(3), r.complete(4)]
 *  true,true,false,true
 *  js> r.expected(3).contains("roll")
 *  true
 * @doc.test A call which isn't on the list says where it went wrong, if
 *  only a few words could have gone there:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> function p(prog, s) {
 *    >   try { MarpaParser.parse(prog, s); }
 *    >   catch (e) { return e.javaException.getMessage(); }
 *    > }
 *  js> p(Program.MAINSTREAM, "spin chain the gears")
 *  Not on list: spin chain the gears (saw "chain", expected "the")
 *  js> p(Program.MAINSTREAM, "heads square")
 *  Not on list: heads square (expected "thru" or "your" at the end)
 *  js> p(Program.MAINSTREAM, "swing thru (")
 *  Not on list: swing thru (
 *  js> p(Program.MAINSTREAM, "foobar bat")
 *  Not on list: foobar bat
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
    /** The most words {@link #parse} lists as expected. */
    private static final int MAX_EXPECTED = 3;

    /** The best parse of {@code s}.
     *  @throws BadCallException if there is none */
    public static Apply parse(Program program, String s) {
        Recognizer r = recognize(program, s);
        List<Parse> l = new Forest(r, LIMIT).parses();
        if (l.isEmpty() || l.get(0).value() == null)
            throw new BadCallException("Not on list: "+s+hint(r));
        return new Apply((Expr) l.get(0).value());
    }
    /** Where the parse stopped, and the words which could have gone
     *  there, if there are only a few; else nothing. */
    private static String hint(Recognizer r) {
        int at = r.length();
        Set<String> expected = new TreeSet<>(r.expected(at));
        if (expected.isEmpty() || expected.size() > MAX_EXPECTED) return "";
        List<String> words = new ArrayList<>();
        for (String w : expected)
            words.add(w.equals(Token.INT) ? "a number" : "\""+w+"\"");
        String expect = "expected "+String.join(" or ", words);
        if (at < r.tokens.size())
            return " (saw \""+r.tokens.get(at).text()+"\", "+expect+")";
        return " ("+expect+" at the end)";
    }
}
