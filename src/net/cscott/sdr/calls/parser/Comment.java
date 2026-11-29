package net.cscott.sdr.calls.parser;

import org.antlr.runtime.CommonToken;
import org.antlr.runtime.Token;

/**
 * A comment from a call definition file, as recorded by the
 * {@link CallFileLexer.IndentProcessor} and attached to a
 * {@link CommentedTree} by the {@link CommentAttacher}.
 * A run of blank lines is also recorded as a (blank) comment, whose text
 * is just the newlines; see {@link #isBlank()}.
 * Comments are compared by identity.
 */
public final class Comment {
    /** The original <code>COMMENT</code> token, including the
     *  <code>//</code> or <code>/* ... *&#47;</code> delimiters; or, for
     *  a blank comment, a synthetic token whose text is one newline per
     *  blank line. */
    public final Token token;
    /** True if this comment follows other (non-comment) tokens on the
     *  same line; false if it is the first thing on its line. */
    public final boolean trailing;
    /** The visual column of the start of this comment, with tabs
     *  expanded to 8-column stops (the same rule used for indentation). */
    public final int column;
    private final boolean blank;

    Comment(Token token, boolean trailing, int column) {
        this(token, trailing, column, false);
    }
    private Comment(Token token, boolean trailing, int column, boolean blank) {
        this.token = token;
        this.trailing = trailing;
        this.column = column;
        this.blank = blank;
    }
    /** Make a blank comment representing <code>n</code> blank lines,
     *  starting at the given line. */
    static Comment blankLines(int firstLine, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append('\n');
        CommonToken t = new CommonToken(CallFileLexer.WSNL, sb.toString());
        t.setLine(firstLine);
        t.setCharPositionInLine(0);
        return new Comment(t, false, 0, true);
    }
    /** True if this "comment" is a run of blank lines. */
    public boolean isBlank() { return blank; }
    /** The number of blank lines in a blank comment; zero otherwise. */
    public int getBlankLines() { return blank ? getText().length() : 0; }
    /** The text of the comment, including its delimiters. */
    public String getText() { return token.getText(); }
    /** The (1-based) line on which this comment starts. */
    public int getLine() { return token.getLine(); }
    /** True if this is a <code>/* ... *&#47;</code> comment. */
    public boolean isBlock() { return getText().startsWith("/*"); }

    @Override
    public String toString() {
        if (blank) return getLine() + "." + column + " <" + getBlankLines()
                       + " blank line" + (getBlankLines()==1 ? "" : "s") + ">";
        return getLine() + "." + column + (trailing ? " trailing " : " ")
            + getText();
    }
}
