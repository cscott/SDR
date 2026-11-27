package net.cscott.sdr.calls.parser;

import org.antlr.runtime.Token;
import org.antlr.runtime.tree.CommonTreeAdaptor;

/**
 * A tree adaptor which makes {@link CallFileParser} build
 * {@link CommentedTree} nodes.  All node creation in
 * {@link org.antlr.runtime.tree.BaseTreeAdaptor}, including imaginary nodes
 * created by rewrite rules, funnels through {@link #create(Token)}, and
 * node duplication goes through {@link CommentedTree#dupNode()}.
 */
public class CommentedTreeAdaptor extends CommonTreeAdaptor {
    @Override
    public Object create(Token payload) {
        return new CommentedTree(payload);
    }
}
