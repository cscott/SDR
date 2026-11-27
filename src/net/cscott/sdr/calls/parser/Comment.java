package net.cscott.sdr.calls.parser;

import org.antlr.runtime.Token;

/**
 * A comment from a call definition file, as recorded by the
 * {@link CallFileLexer.IndentProcessor} and attached to a
 * {@link CommentedTree} by the {@link CommentAttacher}.
 * Comments are compared by identity.
 */
public final class Comment {
    /** The original <code>COMMENT</code> token, including the
     *  <code>//</code> or <code>/* ... *&#47;</code> delimiters. */
    public final Token token;
    /** True if this comment follows other (non-comment) tokens on the
     *  same line; false if it is the first thing on its line. */
    public final boolean trailing;
    /** The visual column of the start of this comment, with tabs
     *  expanded to 8-column stops (the same rule used for indentation). */
    public final int column;
    /** The number of blank lines between this comment and the
     *  preceding token or comment. */
    public final int blankLinesBefore;

    Comment(Token token, boolean trailing, int column, int blankLinesBefore) {
        this.token = token;
        this.trailing = trailing;
        this.column = column;
        this.blankLinesBefore = blankLinesBefore;
    }
    /** The text of the comment, including its delimiters. */
    public String getText() { return token.getText(); }
    /** The (1-based) line on which this comment starts. */
    public int getLine() { return token.getLine(); }
    /** True if this is a <code>/* ... *&#47;</code> comment. */
    public boolean isBlock() { return getText().startsWith("/*"); }

    @Override
    public String toString() {
        return getLine() + "." + column + (trailing ? " trailing " : " ")
            + getText();
    }
}
