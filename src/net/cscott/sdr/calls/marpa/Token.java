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

}
