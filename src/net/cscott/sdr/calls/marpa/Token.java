package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.List;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.util.Fraction;

/**
 * A word of a call, as the {@link Recognizer} reads it.
 *
 * @doc.test Words are lowercased, and a hyphen separates words:
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> Token.tokenize("Tag-the-Line; 1/2 (U Turn Back)")
 *  [tag, the, line, ;, <INT>(1), /, <INT>(2), (, u, turn, back, )]
 * @doc.test A word the grammar doesn't have is split into words it has,
 *  as the ANTLR lexer did:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> g = CallGrammar.forProgram(Program.PLUS); undefined
 *  js> Token.tokenize("crossfire and spinchainthru", g)
 *  [cross, fire, and, spin, chain, thru]
 *  js> Token.tokenize("xyzzy", g)
 *  [xyzzy]
 */
@Doctests
public record Token(String terminal, Object value, String text) {
    /** The terminal name of an integer. */
    public static final String INT = "<INT>";

    @Override
    public String toString() {
        return terminal.equals(INT) ? INT+"("+text+")" : text;
    }

    /** Split a call into tokens, as the ANTLR lexer did: lowercase it,
     *  treat {@code -} as a space, and make {@code ; / ( )} and runs of
     *  digits tokens of their own. */
    public static List<Token> tokenize(String s) {
        s = s.replace('-', ' ').toLowerCase();
        List<Token> result = new ArrayList<>();
        int i = 0, n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == ';' || c == '/' || c == '(' || c == ')') {
                String t = String.valueOf(c);
                result.add(new Token(t, t, t));
                i++;
            } else if (c >= '0' && c <= '9') {
                int j = i;
                while (j < n && s.charAt(j) >= '0' && s.charAt(j) <= '9') j++;
                String t = s.substring(i, j);
                result.add(new Token(INT, Fraction.valueOf(Integer.parseInt(t)), t));
                i = j;
            } else {
                int j = i;
                while (j < n && !Character.isWhitespace(s.charAt(j)) &&
                       ";/()".indexOf(s.charAt(j)) < 0 &&
                       !(s.charAt(j) >= '0' && s.charAt(j) <= '9'))
                    j++;
                String t = s.substring(i, j);
                result.add(new Token(t, t, t));
                i = j;
            }
        }
        return result;
    }

    /** Split a call into tokens for {@code g}.  A word which isn't a
     *  terminal of {@code g} is split into the fewest words which are, if
     *  it can be: the ANTLR lexer matched keywords without spaces between
     *  them, so "crossfire" was "cross fire", and the transcripts rely on
     *  that. */
    public static List<Token> tokenize(String s, Grammar g) {
        List<Token> result = new ArrayList<>();
        for (Token t : tokenize(s)) {
            if (t.terminal.equals(INT) || g.lookupTerminal(t.terminal) != null) {
                result.add(t);
                continue;
            }
            List<String> parts = split(t.text, g);
            if (parts == null) {
                result.add(t);
                continue;
            }
            for (String p : parts) result.add(new Token(p, p, p));
        }
        return result;
    }
    private static List<String> split(String w, Grammar g) {
        int n = w.length();
        // best[i]: the fewest terminals which spell w[0,i), or null
        List<List<String>> best = new ArrayList<>();
        best.add(List.of());
        for (int i = 1; i <= n; i++) {
            List<String> b = null;
            for (int j = 0; j < i; j++) {
                List<String> pre = best.get(j);
                if (pre == null || (b != null && pre.size() + 1 >= b.size()))
                    continue;
                String piece = w.substring(j, i);
                if (g.lookupTerminal(piece) == null) continue;
                List<String> l = new ArrayList<>(pre);
                l.add(piece);
                b = l;
            }
            best.add(b);
        }
        return best.get(n);
    }
}
