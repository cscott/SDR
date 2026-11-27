package net.cscott.sdr.calls.parser;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.antlr.runtime.CommonToken;
import org.antlr.runtime.RecognitionException;
import org.antlr.runtime.Token;
import org.antlr.runtime.tree.Tree;

import net.cscott.jdoctest.Doctests;

/**
 * Attaches the comments collected by {@link CallFileLexer.IndentProcessor}
 * to the {@link CommentedTree} built by {@link CallFileParser}.
 * <p>
 * Call files are line-oriented, so comments are attached by line to
 * <i>anchor</i> nodes: tree nodes whose token is the first token on a
 * logical source line.  These are almost always clause keywords
 * (<code>def</code>, <code>from</code>, <code>prim</code>, ...).
 * <ul>
 * <li>A comment which follows other tokens on its line is a
 *     <i>trailing</i> comment of the anchor of that line (or, on a
 *     backslash-continued line, of the logical line it continues).
 * <li>A comment on a line of its own is a <i>leading</i> comment of the
 *     next anchor, unless it is indented deeper than that anchor and
 *     at the indentation of a block which is just closing, in which case
 *     it is a <i>dangling</i> comment at the end of that block.
 * <li>Comments after the last anchor, which aren't indented into its
 *     block, are dangling comments of the root.
 * <li>A run of blank lines is recorded as a blank comment
 *     ({@link Comment#isBlank()}).  If a comment immediately follows it,
 *     it is attached just before that comment; otherwise it is a leading
 *     comment of the next anchor (for example, blank lines between two
 *     definitions are leading comments of the second), or, at the end of
 *     the file, a dangling comment of the root.
 * </ul>
 * Parser rewrites which reorder clauses (such as <code>option</code> and
 * <code>spoken</code>) carry their comments along with them.
 *
 * @doc.test Leading, trailing, and dangling comments:
 *  js> t = CommentAttacher.parseCalllist(new CallFileParser(
 *    >   "// header\n"+
 *    >   "program: basic\n"+
 *    >   "// about foo\n"+
 *    >   "def: foo // trailing\n"+
 *    >   "  spoken: foo\n"+
 *    >   "  // about the option\n"+
 *    >   "  option: LEFT\n"+
 *    >   "  from: COUPLE\n"+
 *    >   "    call: bar // why bar\n"+
 *    >   "    // end of COUPLE block\n"+
 *    >   "  from: MINIWAVE\n"+
 *    >   "                // aligned note\n"+
 *    >   "    call: bat\n"+
 *    >   "                // aligned, after a clause with no block\n"+
 *    >   "    call: baz\n"+
 *    >   "// the end\n")); undefined
 *  js> CommentAttacher.dump(t)
 *  2:program leading: 1.0 // header
 *  4:def leading: 3.0 // about foo
 *  4:def trailing: 4.9 trailing // trailing
 *  7:option leading: 6.2 // about the option
 *  9:call trailing: 9.14 trailing // why bar
 *  8:from dangling: 10.4 // end of COUPLE block
 *  13:call leading: 12.16 // aligned note
 *  15:call leading: 14.16 // aligned, after a clause with no block
 *  2:CALLLIST dangling: 16.0 // the end
 * @doc.test Blank lines are recorded as blank comments:
 *  js> CommentAttacher.dump(CommentAttacher.parseCalllist(new CallFileParser(
 *    >   "program: basic\n"+
 *    >   "\n"+
 *    >   "// about foo\n"+
 *    >   "def: foo\n"+
 *    >   "  call: bar\n"+
 *    >   "\n"+
 *    >   "def: bat\n"+
 *    >   "  from: COUPLE\n"+
 *    >   "    call: baz\n"+
 *    >   "\n"+
 *    >   "    // end of COUPLE block\n"+
 *    >   "  from: MINIWAVE\n"+
 *    >   "    call: bat\n"+
 *    >   "\n"+
 *    >   "\n")))
 *  4:def leading: 2.0 <1 blank line>
 *  4:def leading: 3.0 // about foo
 *  7:def leading: 6.0 <1 blank line>
 *  8:from dangling: 10.0 <1 blank line>
 *  8:from dangling: 11.4 // end of COUPLE block
 *  1:CALLLIST dangling: 14.0 <2 blank lines>
 * @doc.test Blank lines before a line with a trailing comment lead that
 *  line's clause:
 *  js> CommentAttacher.dump(CommentAttacher.parseCalllist(new CallFileParser(
 *    >   "program: basic\n"+
 *    >   "def: foo\n"+
 *    >   "  call: bar\n"+
 *    >   "\n"+
 *    >   "def: bat // trailing\n"+
 *    >   "  call: baz\n")))
 *  5:def leading: 4.0 <1 blank line>
 *  5:def trailing: 5.9 trailing // trailing
 * @doc.test The <code>condition</code> clause is an anchor too:
 *  js> CommentAttacher.dump(CommentAttacher.parseCalllist(new CallFileParser(
 *    >   "program: basic\n"+
 *    >   "def: foo\n"+
 *    >   "  // check first\n"+
 *    >   "  condition: true // always\n"+
 *    >   "  call: bar\n")))
 *  4:IF leading: 3.2 // check first
 *  4:IF trailing: 4.18 trailing // always
 * @doc.test Comments on continuation lines trail their logical line:
 *  js> CommentAttacher.dump(CommentAttacher.parseCalllist(new CallFileParser(
 *    >   "program: basic\n"+
 *    >   "def: foo\n"+
 *    >   "  call: _if(true, nothing, \\\n"+
 *    >   "            bar) // tail recursion!\n")))
 *  3:call trailing: 4.17 trailing // tail recursion!
 * @doc.test Every comment (and run of blank lines) in the standard call
 *  lists is attached exactly once, and attaching comments doesn't change
 *  the parse tree:
 *  js> function u(name) {
 *    >   c=java.lang.Class.forName("net.cscott.sdr.calls.parser.CommentAttacher")
 *    >   p="net/cscott/sdr/calls/lists/"+name+".calls"
 *    >   return c.getClassLoader().getResource(p)
 *    > }
 *  js> function check(name) {
 *    >   r = new java.io.InputStreamReader(u(name).openStream(), "utf-8")
 *    >   return name+": "+CommentAttacher.verify(r)
 *    > }
 *  js> for (let l of ['basic','mainstream','plus','a1','a2',
 *    >                'c1','c2','c3a','c3b','c4']) print(check(l))
 *  basic: 386 comments, 192 runs of blank lines
 *  mainstream: 78 comments, 45 runs of blank lines
 *  plus: 75 comments, 40 runs of blank lines
 *  a1: 64 comments, 43 runs of blank lines
 *  a2: 71 comments, 31 runs of blank lines
 *  c1: 52 comments, 34 runs of blank lines
 *  c2: 81 comments, 43 runs of blank lines
 *  c3a: 27 comments, 25 runs of blank lines
 *  c3b: 80 comments, 48 runs of blank lines
 *  c4: 151 comments, 160 runs of blank lines
 */
@Doctests
public abstract class CommentAttacher {
    private CommentAttacher() { }

    /** Parse a call list with the given parser, building a
     *  {@link CommentedTree} with all comments attached.  The result can
     *  be passed to {@link CallFileBuilder} as usual.  As with
     *  {@link CallFileParser#calllist()}, syntax errors are reported but
     *  recovered from. */
    public static Tree parseCalllist(CallFileParser parser)
        throws RecognitionException {
        parser.setTreeAdaptor(new CommentedTreeAdaptor());
        Tree root = (Tree) parser.calllist().getTree();
        CallFileLexer lexer =
            (CallFileLexer) parser.getTokenStream().getTokenSource();
        attach(root, lexer.indentProcessor);
        return root;
    }

    /** An anchor node, with its position and its nearest anchor
     *  ancestor. */
    private static final class Anchor {
        final int line, column;
        final CommentedTree node;
        final Anchor parent;
        /** True if this anchor has anchored descendants, so it ends an
         *  indented block of clauses. */
        boolean isBlock = false;
        Anchor(int line, int column, CommentedTree node, Anchor parent) {
            this.line = line; this.column = column;
            this.node = node; this.parent = parent;
        }
        boolean isAncestorOrSelfOf(Anchor a) {
            for (; a != null; a = a.parent)
                if (a == this) return true;
            return false;
        }
    }

    /** Attach the comments recorded by the given indent processor to the
     *  given tree, which should have been built with a
     *  {@link CommentedTreeAdaptor} from the same input.  If the tree isn't
     *  made of {@link CommentedTree}s (for example, because of a syntax
     *  error at the root) this does nothing. */
    public static void attach(Tree root, CallFileLexer.IndentProcessor ip) {
        if (!(root instanceof CommentedTree)) return;
        CommentedTree croot = (CommentedTree) root;
        TreeMap<Integer,Anchor> anchors = new TreeMap<>();
        findAnchors(root, null, ip, anchors);
        List<Comment> comments = ip.comments;
        for (int i = 0; i < comments.size(); i++) {
            Comment c = comments.get(i);
            // Blank lines immediately followed by a comment on a line of
            // its own go wherever that comment goes, just before it.
            Comment blank = null;
            if (c.isBlank() && i+1 < comments.size() &&
                !comments.get(i+1).isBlank() && !comments.get(i+1).trailing &&
                comments.get(i+1).getLine() == c.getLine() + c.getBlankLines()) {
                blank = c;
                c = comments.get(++i);
            }
            List<Comment> target = target(c, croot, anchors);
            if (blank != null) target.add(blank);
            target.add(c);
        }
    }

    /** Determine which comment list of which node the given comment
     *  belongs in. */
    private static List<Comment> target(Comment c, CommentedTree croot,
                                        TreeMap<Integer,Anchor> anchors) {
        int line = c.getLine();
        if (c.trailing) {
            Map.Entry<Integer,Anchor> e = anchors.floorEntry(line);
            return (e == null) ? croot.dangling : e.getValue().node.trailing;
        }
        Map.Entry<Integer,Anchor> pe = anchors.lowerEntry(line);
        Map.Entry<Integer,Anchor> ne =
            anchors.higherEntry(
                CallFileLexer.IndentProcessor.endLine(c.token) - 1);
        Anchor prev = (pe == null) ? null : pe.getValue();
        Anchor next = (ne == null) ? null : ne.getValue();
        if (next != null && (prev == null || c.column <= next.column))
            return next.node.leading;
        // Indented deeper than the next anchor (or there is no next
        // anchor): find the innermost block which is closing here and
        // whose body this comment is indented into.
        Anchor block = null;
        for (Anchor a = prev; a != null; a = a.parent) {
            if (next != null && a.isAncestorOrSelfOf(next))
                break; // this block isn't closing
            if (a.isBlock && a.column < c.column) { block = a; break; }
        }
        if (block != null) return block.node.dangling;
        else if (next != null) return next.node.leading;
        else return croot.dangling;
    }

    private static void findAnchors(Tree t, Anchor parent,
                                    CallFileLexer.IndentProcessor ip,
                                    TreeMap<Integer,Anchor> anchors) {
        if (t instanceof CommentedTree) {
            CommentedTree ct = (CommentedTree) t;
            Token tok = ct.getToken();
            if (tok != null && isLineStart(tok, ip) &&
                !anchors.containsKey(tok.getLine())) {
                Anchor a = new Anchor(tok.getLine(),
                                      ip.lineStartColumns.get(tok.getLine()),
                                      ct, parent);
                anchors.put(a.line, a);
                if (parent != null) parent.isBlock = true;
                parent = a;
            }
        }
        for (int i = 0; i < t.getChildCount(); i++)
            findAnchors(t.getChild(i), parent, ip, anchors);
    }

    /** Is this token (or a copy of it, made by a rewrite rule) the first
     *  token on its logical line? */
    private static boolean isLineStart(Token tok,
                                       CallFileLexer.IndentProcessor ip) {
        Token first = ip.lineStartTokens.get(tok.getLine());
        if (first == null) return false;
        if (first == tok) return true;
        return (first instanceof CommonToken) && (tok instanceof CommonToken)
            && ((CommonToken) first).getStartIndex() >= 0
            && ((CommonToken) first).getStartIndex()
               == ((CommonToken) tok).getStartIndex();
    }

    /** Return all the comments attached to the given tree, in the order a
     *  pretty-printer would emit them: for each node, its leading comments,
     *  its trailing comments, the comments of its children, and then its
     *  dangling comments. */
    public static List<Comment> attachedComments(Tree t) {
        List<Comment> result = new ArrayList<>();
        collect(t, result);
        return result;
    }
    private static void collect(Tree t, List<Comment> result) {
        CommentedTree ct = CommentedTree.commentsOf(t);
        result.addAll(ct.leading);
        result.addAll(ct.trailing);
        for (int i = 0; i < t.getChildCount(); i++)
            collect(t.getChild(i), result);
        result.addAll(ct.dangling);
    }

    /** Describe the comments attached to the given tree, one line per
     *  node and kind, in pre-order.  For debugging and tests. */
    public static String dump(Tree t) {
        StringBuilder sb = new StringBuilder();
        dump(t, sb);
        return sb.toString().trim();
    }
    private static void dump(Tree t, StringBuilder sb) {
        CommentedTree ct = CommentedTree.commentsOf(t);
        dumpList(t, "leading", ct.leading, sb);
        dumpList(t, "trailing", ct.trailing, sb);
        for (int i = 0; i < t.getChildCount(); i++)
            dump(t.getChild(i), sb);
        dumpList(t, "dangling", ct.dangling, sb);
    }
    private static void dumpList(Tree t, String kind, List<Comment> l,
                                 StringBuilder sb) {
        for (Comment c : l)
            sb.append(t.getLine()).append(':').append(t.getText())
              .append(' ').append(kind).append(": ").append(c).append('\n');
    }

    /** Parse the given call file twice, with and without comment
     *  attachment, and check that every comment (including runs of blank
     *  lines) is attached exactly once
     *  and that the parse trees are identical.  Returns a short summary,
     *  or throws {@link IllegalStateException} describing the problem. */
    public static String verify(java.io.Reader r)
        throws java.io.IOException, RecognitionException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        for (int n; (n = r.read(buf)) > 0; ) sb.append(buf, 0, n);
        String input = sb.toString();

        CallFileParser plain = new CallFileParser(input);
        String expected = ((Tree) plain.calllist().getTree()).toStringTree();

        CallFileParser cfp = new CallFileParser(input);
        Tree t = parseCalllist(cfp);
        if (cfp.getNumberOfSyntaxErrors() != 0)
            throw new IllegalStateException("syntax errors");
        if (!expected.equals(t.toStringTree()))
            throw new IllegalStateException("parse tree changed");
        List<Comment> seen = ((CallFileLexer) cfp.getTokenStream()
                              .getTokenSource()).indentProcessor.comments;
        Map<Comment,Boolean> attached = new IdentityHashMap<>();
        for (Comment c : attachedComments(t))
            if (attached.put(c, true) != null)
                throw new IllegalStateException("attached twice: " + c);
        for (Comment c : seen)
            if (!attached.containsKey(c))
                throw new IllegalStateException("not attached: " + c);
        if (attached.size() != seen.size())
            throw new IllegalStateException("unknown comments attached");
        int blanks = 0;
        for (Comment c : seen) if (c.isBlank()) blanks++;
        return (seen.size() - blanks) + " comments, " + blanks
            + " runs of blank lines";
    }
}
