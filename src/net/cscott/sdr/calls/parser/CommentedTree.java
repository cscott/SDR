package net.cscott.sdr.calls.parser;

import java.util.ArrayList;
import java.util.List;

import org.antlr.runtime.Token;
import org.antlr.runtime.tree.CommonTree;
import org.antlr.runtime.tree.Tree;

/**
 * A {@link CommonTree} which can carry the source comments associated with
 * it.  {@link CallFileParser} builds these when it is given a
 * {@link CommentedTreeAdaptor}, and {@link CommentAttacher} fills in the
 * comment lists.  Since tree grammars like {@link CallFileBuilder} walk the
 * same node objects, they can retrieve comments via
 * {@link #commentsOf(Object)}.
 * <p>
 * Comments are only attached to "anchor" nodes: nodes whose token is
 * the first token on a logical source line (usually a clause keyword such
 * as <code>def</code>, <code>from</code>, or <code>prim</code>), plus the
 * root node, which receives comments at the end of the file.
 */
public class CommentedTree extends CommonTree {
    /** Comments on their own lines immediately before this node. */
    public final List<Comment> leading = new ArrayList<>(0);
    /** Comments at the end of this node's line (or of one of its
     *  continuation lines). */
    public final List<Comment> trailing = new ArrayList<>(0);
    /** Comments at the end of this node's indented block, after its
     *  last child clause. */
    public final List<Comment> dangling = new ArrayList<>(0);

    public CommentedTree() { super(); }
    public CommentedTree(Token t) { super(t); }
    /** Copy constructor; the copy does <b>not</b> share the comments of
     *  the original, so that a comment is never emitted twice. */
    public CommentedTree(CommentedTree node) { super(node); }

    @Override
    public Tree dupNode() { return new CommentedTree(this); }

    /** True if any comments are attached to this node. */
    public boolean hasComments() {
        return !(leading.isEmpty() && trailing.isEmpty() && dangling.isEmpty());
    }

    /** Return the given node as a {@link CommentedTree}, or a fresh,
     *  detached, comment-free node if it is some other kind of node (for
     *  example, a {@link org.antlr.runtime.tree.CommonErrorNode}, or a tree
     *  built without a {@link CommentedTreeAdaptor}). */
    public static CommentedTree commentsOf(Object node) {
        if (node instanceof CommentedTree) return (CommentedTree) node;
        return new CommentedTree();
    }
}
