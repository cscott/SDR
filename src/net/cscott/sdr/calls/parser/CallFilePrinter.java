package net.cscott.sdr.calls.parser;

import static net.cscott.sdr.calls.parser.CallFileLexer.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.antlr.runtime.RecognitionException;
import org.antlr.runtime.tree.Tree;

import net.cscott.jdoctest.Doctests;

/**
 * Pretty-prints a call definition file from the {@link CommentedTree}
 * built by {@link CommentAttacher#parseCalllist(CallFileParser)}.
 * <p>
 * The output uses two spaces per indentation level and a canonical
 * spelling for each construct.  Clauses longer than {@link #WIDTH} are
 * wrapped with backslash continuations, using a hanging indent of 4 per
 * level: call arguments are put one per line, and other lists (such as
 * the formations of a <code>from:</code> clause, the fields of a
 * <code>prim:</code>, or the parts of a <code>spoken:</code> rule) are
 * filled.  Comments are printed where
 * {@link CommentAttacher} attached them: leading comments at the
 * indentation of their clause, trailing comments at the end of the
 * clause's last line (aligned within runs of consecutive lines), and
 * dangling comments at the indentation of the block they end.  Runs of
 * blank lines are collapsed to one, and every definition is preceded by
 * exactly one blank line.
 * <p>
 * Reparsing the output gives the same parse tree as the input, and
 * printing is idempotent: <code>print(parse(print(parse(f))))</code>
 * equals <code>print(parse(f))</code>.  The first print of a hand-written
 * file may move some comments to these standard positions.
 *
 * @doc.test Canonical spacing, indentation and spelling (the
 *  <code>show</code> helper marks blank lines):
 *  js> function show(s) {
 *    >   print(String(s).replace(/\n$/, '').replace(/^$/mg, '(blank)'))
 *    > }
 *  js> show(CallFilePrinter.format(
 *    >   "program:basic\n"+
 *    >   "def: foo( a,b=1 ) // the foo call\n"+
 *    >   "    spoken: foo (<0=anything>|bar (bat|\"don't\")?)\n"+
 *    >   "    option: LEFT\n"+
 *    >   "    from: COUPLE,MINIWAVE\n"+
 *    >   "        part: 1\n"+
 *    >   "            prim: in 1,1 , right 1/4, force-arc\n"+
 *    >   "        part: 2\n"+
 *    >   "            call: bar(\"two words\"), [a]\n"+
 *    >   "    from: ANY\n"+
 *    >   "        condition: true, [2] \"a message\"\n"+
 *    >   "            call: bat\n"))
 *  program: basic
 *  (blank)
 *  def: foo(a, b=1) // the foo call
 *    option: LEFT
 *    spoken: foo (<0=anything> | bar (bat | don't)?)
 *    from: COUPLE, MINIWAVE
 *      part:
 *        prim: in 1, 1, right, force-arc
 *      part: 2
 *        call: bar("two words"), [a]
 *    from: ANY
 *      condition: true, [2] "a message"
 *      call: bat
 * @doc.test Comments and blank lines:
 *  js> function show(s) {
 *    >   print(String(s).replace(/\n$/, '').replace(/^$/mg, '(blank)'))
 *    > }
 *  js> show(CallFilePrinter.format(
 *    >   "// header\n"+
 *    >   "program: basic\n"+
 *    >   "def: foo\n"+
 *    >   "  from: COUPLE\n"+
 *    >   "      // about bar\n"+
 *    >   "      prim: 1, 1, none // first\n"+
 *    >   "      prim: 1, 2, right     // second\n"+
 *    >   "\n\n\n"+
 *    >   "      // end of COUPLE\n"+
 *    >   "  from: MINIWAVE\n"+
 *    >   "    call: bat\n"+
 *    >   "\n"+
 *    >   "\n"+
 *    >   "def: bar\n"+
 *    >   "  call: bat\n"+
 *    >   "// the end\n\n"))
 *  // header
 *  program: basic
 *  (blank)
 *  def: foo
 *    from: COUPLE
 *      // about bar
 *      prim: 1, 1, none  // first
 *      prim: 1, 2, right // second
 *  (blank)
 *      // end of COUPLE
 *    from: MINIWAVE
 *      call: bat
 *  (blank)
 *  def: bar
 *    call: bat
 *  // the end
 * @doc.test Long clauses are wrapped with a hanging indent; call
 *  arguments go one per line, and other lists are filled:
 *  js> function show(s) {
 *    >   print(String(s).replace(/\n$/, '').replace(/^$/mg, '(blank)'))
 *    > }
 *  js> show(CallFilePrinter.format(
 *    >   "program: basic\n"+
 *    >   "def: foo(sel, c1, c2)\n"+
 *    >   "  spoken: [-20] <sel=anyone> <c1=anything> (while the (others | <anyone>) <c2=anything>)?\n"+
 *    >   "  from: TWIN DIAMONDS, TWIN FACING DIAMONDS, POINT TO POINT DIAMONDS, POINT TO POINT FACING DIAMONDS\n"+
 *    >   "    condition: equal num(NUM DANCERS(DESIGNATED), 1), \"Exactly one end in each line must be facing out.\"\n"+
 *    >   "    call: _with designated(match groups(_facing pattern, \"(.)..(.)\", POINT), _designated straight(_from(TWIN GENERAL DIAMONDS, _with designated(match groups(_facing pattern, \".(..).\", POINT), _designated straight([c1])))))\n"+
 *    >   "    prim: in 1, 0, none, sashay-start sashay-finish preserve-roll preserve-sweep force-arc\n"))
 *  program: basic
 *  (blank)
 *  def: foo(sel, c1, c2)
 *    spoken: [-20] <sel=anyone> <c1=anything> \
 *        (while the (others | <anyone>) <c2=anything>)?
 *    from: TWIN DIAMONDS, TWIN FACING DIAMONDS, POINT TO POINT DIAMONDS, \
 *        POINT TO POINT FACING DIAMONDS
 *      condition: equal num(NUM DANCERS(DESIGNATED), 1), \
 *          "Exactly one end in each line must be facing out."
 *      call: _with designated( \
 *          match groups(_facing pattern, "(.)..(.)", POINT), \
 *          _designated straight( \
 *              _from( \
 *                  TWIN GENERAL DIAMONDS, \
 *                  _with designated( \
 *                      match groups(_facing pattern, ".(..).", POINT), \
 *                      _designated straight([c1])))))
 *      prim: in 1, 0, none, \
 *          sashay-start sashay-finish preserve-roll preserve-sweep force-arc
 */
@Doctests
public class CallFilePrinter {
    /** Maximum width of code on a line, not counting a trailing
     *  backslash continuation (" \") or a trailing comment. */
    public static final int WIDTH = 78;
    private static final int INDENT = 2;

    /** Parse and pretty-print the given call file text.
     *  @throws IllegalArgumentException if the input has syntax errors */
    public static String format(String input) throws RecognitionException {
        CallFileParser parser = new CallFileParser(input);
        Tree tree = CommentAttacher.parseCalllist(parser);
        if (parser.getNumberOfSyntaxErrors() != 0)
            throw new IllegalArgumentException("syntax errors in input");
        return print(tree);
    }

    /** Pretty-print the given tree, which should have been built by
     *  {@link CommentAttacher#parseCalllist(CallFileParser)}. */
    public static String print(Tree root) {
        CallFilePrinter p = new CallFilePrinter();
        p.calllist(root);
        return p.finish();
    }

    // ---------------------------------------------------------------
    // Output lines

    private static final class Line {
        final String code;      // null for a blank line
        String comment;         // trailing comment, or null
        final boolean verbatim; // don't strip trailing whitespace
        Line(String code, boolean verbatim) {
            this.code = code; this.verbatim = verbatim;
        }
        boolean isBlank() { return code == null; }
    }
    private final List<Line> out = new ArrayList<>();
    private boolean pendingBlank = false;

    private Line last() { return out.isEmpty() ? null : out.get(out.size()-1); }
    private void flushBlank() {
        if (pendingBlank && !out.isEmpty() && !last().isBlank())
            out.add(new Line(null, false));
        pendingBlank = false;
    }
    private void emit(String code, boolean verbatim) {
        flushBlank();
        out.add(new Line(code, verbatim));
    }

    private String finish() {
        // align trailing comments in runs of consecutive commented lines
        for (int i = 0; i < out.size(); ) {
            if (!aligns(out.get(i))) { i++; continue; }
            int j = i, width = 0;
            for (; j < out.size() && aligns(out.get(j)); j++)
                width = Math.max(width, out.get(j).code.length());
            for (int k = i; k < j; k++) {
                Line l = out.get(k);
                l.comment = spaces(width - l.code.length()) + " " + l.comment;
            }
            i = j;
        }
        StringBuilder sb = new StringBuilder();
        for (Line l : out) {
            if (l.isBlank()) { sb.append('\n'); continue; }
            String code = l.verbatim ? l.code : stripTrailing(l.code);
            if (l.comment != null && !aligned(l))
                code = stripTrailing(code) + " " + l.comment;
            else if (l.comment != null)
                code = code + l.comment;
            sb.append(code).append('\n');
        }
        return sb.toString();
    }
    private static boolean aligns(Line l) {
        return !l.isBlank() && l.comment != null && l.comment.indexOf('\n') < 0
            && !l.verbatim;
    }
    private boolean aligned(Line l) { return aligns(l); }

    // ---------------------------------------------------------------
    // Comments

    private void comments(List<Comment> cs, int indent) {
        for (Comment c : cs) {
            if (c.isBlank()) { pendingBlank = true; continue; }
            String[] lines = c.getText().split("\n", -1);
            int delta = indent - c.column;
            emit(spaces(indent) + lines[0], true);
            for (int i = 1; i < lines.length; i++)
                emit(shift(lines[i], delta), true);
        }
    }
    private static String shift(String s, int delta) {
        if (delta > 0) return spaces(delta) + s;
        int lead = 0;
        while (lead < s.length() && lead < -delta && s.charAt(lead) == ' ')
            lead++;
        return s.substring(lead);
    }

    /** Print a clause: its leading comments, its (possibly wrapped) line,
     *  and its trailing comments.  The caller prints its children, then
     *  calls {@link #dangling}. */
    private void clause(Tree node, int indent, Doc line) {
        CommentedTree ct = CommentedTree.commentsOf(node);
        comments(ct.leading, indent);
        List<String> lines = render(new Seq(new Text(spaces(indent)), line));
        for (String l : lines) emit(l, false);
        if (!ct.trailing.isEmpty()) {
            StringBuilder sb = new StringBuilder();
            for (Comment c : ct.trailing) {
                if (c.isBlank()) continue;
                if (sb.length() > 0) sb.append(' ');
                sb.append(c.getText());
            }
            if (sb.length() > 0) last().comment = sb.toString();
        }
    }
    private void dangling(Tree node, int indent) {
        comments(CommentedTree.commentsOf(node).dangling, indent);
    }

    // ---------------------------------------------------------------
    // Structure

    private void calllist(Tree root) {
        for (int i = 0; i < root.getChildCount(); i++)
            program(root.getChild(i));
        comments(CommentedTree.commentsOf(root).leading, 0);
        comments(CommentedTree.commentsOf(root).dangling, 0);
    }

    private void program(Tree p) {
        clause(p, 0, new Text("program: " + word(p.getChild(0))));
        for (int i = 1; i < p.getChildCount(); i++)
            def(p.getChild(i), 0);
        dangling(p, INDENT);
    }

    private void def(Tree d, int indent) {
        pendingBlank = true; // exactly one blank line before each def
        List<Doc> args = new ArrayList<>();
        List<Tree> body = new ArrayList<>(), examples = new ArrayList<>();
        for (int i = 1; i < d.getChildCount(); i++) {
            Tree c = d.getChild(i);
            switch (c.getType()) {
            case ARG:
                args.add(new Text(words(c.getChild(0)) +
                    (c.getChildCount() > 1 ? "=" + words(c.getChild(1)) : "")));
                break;
            case EXAMPLE: examples.add(c); break;
            default: body.add(c); break;
            }
        }
        Doc head = new Text("def: " + words(d.getChild(0)));
        if (!args.isEmpty()) head = new Seq(head, new Group("(", args, ")"));
        clause(d, indent, head);
        int in = indent + INDENT;
        for (Tree c : body) {
            switch (c.getType()) {
            case OPTION: option(c, in); break;
            case SPOKEN: spoken(c, in); break;
            default: pieces(c, in); break;
            }
        }
        for (Tree e : examples) example(e, in);
        dangling(d, in);
    }

    private void option(Tree o, int indent) {
        List<Doc> ids = new ArrayList<>();
        for (int i = 0; i < o.getChildCount(); i++)
            ids.add(new Text(word(o.getChild(i))));
        clause(o, indent, new Seq(new Text("option: "), new Group("", ids, "")));
        dangling(o, indent + INDENT);
    }

    private void spoken(Tree s, int indent) {
        StringBuilder sb = new StringBuilder("spoken: ");
        int i = 0;
        if (s.getChild(0).getType() == NUMBER)
            sb.append('[').append(s.getChild(i++).getText()).append("] ");
        clause(s, indent, new Seq(new Text(sb.toString()), grmDoc(s.getChild(i))));
        dangling(s, indent + INDENT);
    }

    private void example(Tree e, int indent) {
        // (example EXPR before FIGURE after FIGURE)
        clause(e, indent, new Seq(new Text("example: "),
                                  sugar(e.getChild(0))));
        int in = indent + INDENT;
        for (int i = 1; i + 1 < e.getChildCount(); i += 2) {
            Tree label = e.getChild(i), fig = e.getChild(i+1);
            clause(label, in, new Text(label.getText() + ":"));
            String text = fig.getText();
            if (text.endsWith("\n")) text = text.substring(0, text.length()-1);
            for (String l : text.split("\n", -1))
                emit(spaces(in) + "!" + l, true);
            dangling(label, in + INDENT);
        }
        dangling(e, in);
    }

    private void pieces(Tree p, int indent) {
        int in = indent + INDENT;
        switch (p.getType()) {
        case IN:
            // the body of a restriction applies to the rest of the block,
            // and is written at the same indentation
            clause(p, indent, new Seq(new Text("in: "), expr(p.getChild(0))));
            pieces(p.getChild(1), indent);
            dangling(p, in);
            break;
        case IF: {
            // (IF BEFORE|AFTER EXPR NUMBER[msg] pieces)
            String kw = p.getChild(0).getType() == BEFORE
                ? "condition: " : "ends in: ";
            List<Doc> items = new ArrayList<>();
            items.add(expr(p.getChild(1)));
            Tree msg = p.getChild(2);
            if (msg.getChildCount() > 0)
                items.add(new Text((msg.getText().equals("1") ? "" :
                                    "[" + msg.getText() + "] ") +
                                   words(msg.getChild(0))));
            clause(p, indent, new Seq(new Text(kw), new Group("", items, "")));
            pieces(p.getChild(3), indent);
            dangling(p, in);
            break;
        }
        case OPT: case PAR:
            for (int i = 0; i < p.getChildCount(); i++) {
                Tree c = p.getChild(i);
                clause(c, indent, new Seq(new Text(c.getText() + ": "),
                                          sugar(c.getChild(0))));
                pieces(c.getChild(1), in);
                dangling(c, in);
            }
            break;
        case SEQ:
            for (int i = 0; i < p.getChildCount(); i++)
                seqItem(p.getChild(i), indent);
            break;
        default:
            throw new IllegalArgumentException("unexpected node " + p);
        }
    }

    private void seqItem(Tree s, int indent) {
        switch (s.getType()) {
        case PRIM:
            clause(s, indent, new Seq(new Text("prim: "), prim(s)));
            dangling(s, indent + INDENT);
            break;
        case CALL:
            clause(s, indent, new Seq(new Text("call: "), sugar(s.getChild(0))));
            dangling(s, indent + INDENT);
            break;
        case PART: case IPART: case XPART: {
            Tree howMany = s.getChild(0);
            Doc line = isDefaultPart(howMany) ? new Text(s.getText() + ":")
                : new Seq(new Text(s.getText() + ": "), expr(howMany));
            clause(s, indent, line);
            pieces(s.getChild(1), indent + INDENT);
            dangling(s, indent + INDENT);
            break;
        }
        default:
            throw new IllegalArgumentException("unexpected node " + s);
        }
    }
    /** The parser supplies "1" when a part has no explicit count. */
    private static boolean isDefaultPart(Tree e) {
        return e.getType() == EXPR && e.getChildCount() == 1
            && e.getChild(0).getType() == ITEM
            && e.getChild(0).getChildCount() == 1
            && e.getChild(0).getChild(0).getType() == NUMBER
            && e.getChild(0).getChild(0).getText().equals("1");
    }

    private static Doc prim(Tree p) {
        // [IN|OUT|ROLL|SWEEP]? NUMBER, [IN|OUT|ROLL|SWEEP]? NUMBER,
        // (turn NUMBER), ATTRIBS
        List<Doc> fields = new ArrayList<>();
        int i = 0;
        for (int k = 0; k < 2; k++) {
            Tree t = p.getChild(i++);
            String f = "";
            if (t.getType() != NUMBER) {
                f = t.getText() + " ";
                t = p.getChild(i++);
            }
            fields.add(new Text(f + t.getText()));
        }
        Tree turn = p.getChild(i++), amount = p.getChild(i++);
        String f = turn.getText();
        if (turn.getType() != NONE && !amount.getText().equals("1/4"))
            f += " " + amount.getText();
        fields.add(new Text(f));
        Tree attribs = p.getChild(i);
        if (attribs.getChildCount() > 0) {
            List<Doc> flags = new ArrayList<>();
            for (int k = 0; k < attribs.getChildCount(); k++)
                flags.add(new Text(attribs.getChild(k).getText()));
            fields.add(new Group("", flags, "", " ", false));
        }
        return new Group("", fields, "");
    }

    // ---------------------------------------------------------------
    // Expressions

    /** An expression where "a, b" sugar for and(a, b) / or(a, b) is
     *  allowed (call, example, from, select). */
    private static Doc sugar(Tree e) { return expr(e); }

    private static Doc expr(Tree e) {
        // (EXPR ITEM|REF LPAREN? args...)
        Tree head = e.getChild(0);
        String h = head.getType() == REF ? "[" + head.getText() + "]"
            : words(head);
        if (e.getChildCount() < 2) return new Text(h);
        Tree paren = e.getChild(1);
        List<Doc> args = new ArrayList<>();
        for (int i = 2; i < e.getChildCount(); i++)
            args.add(expr(e.getChild(i)));
        if (paren.getText().equals("LPAREN")) // "a, b" sugar
            return new Group("", args, "");
        return new Seq(new Text(h), new Group("(", args, ")", ", ", true));
    }

    private static String words(Tree item) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < item.getChildCount(); i++) {
            if (i > 0 && !joins(item.getChild(i-1), item.getChild(i)))
                sb.append(' ');
            sb.append(word(item.getChild(i)));
        }
        return sb.toString();
    }
    /** "2x4" and "4s" lex as a number followed by a word; print them
     *  without the space. */
    private static boolean joins(Tree a, Tree b) {
        return a.getType() == NUMBER && a.getText().matches("[0-9]+")
            && b.getType() == IDENT && b.getText().matches("x[0-9]+s?|s");
    }

    /** Print a single word, quoting it if it isn't a valid identifier. */
    static String word(Tree t) {
        String s = t.getText();
        if (t.getType() == NUMBER || t.getType() == INTEGER) return s;
        if (s.matches("[_A-Za-z][_A-Za-z0-9'-]*")) return s;
        return quote(s);
    }
    static String quote(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
            case '\\': sb.append("\\\\"); break;
            case '"': sb.append("\\\""); break;
            case '\n': sb.append("\\n"); break;
            case '\r': sb.append("\\r"); break;
            case '\t': sb.append("\\t"); break;
            default:
                if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                else sb.append(c);
            }
        }
        return sb.append('"').toString();
    }

    // ---------------------------------------------------------------
    // Grammar rules (spoken:)

    private static int prec(Tree t) {
        switch (t.getType()) {
        case VBAR: return 1;
        case ADJ: return 2;
        case PLUS: case QUESTION: case STAR: return 3;
        default: return 4;
        }
    }
    /** Print a grammar rule, parenthesizing it if its precedence is
     *  lower than <code>min</code>. */
    private static String grm(Tree t, int min) {
        String s;
        switch (t.getType()) {
        case VBAR: s = join(t, " | ", 2); break;
        case ADJ: s = join(t, " ", 3); break;
        case PLUS: case QUESTION: case STAR:
            s = grm(t.getChild(0), 4) + t.getText(); break;
        case REF:
            s = "<" + (t.getChildCount() > 1 ? t.getChild(1).getText() + "=" : "")
                + t.getChild(0).getText() + ">";
            break;
        default: s = word(t); break;
        }
        return prec(t) < min ? "(" + s + ")" : s;
    }
    /** A top-level grammar rule, breakable between its alternatives or
     *  between the parts of a sequence. */
    private static Doc grmDoc(Tree t) {
        int min; String sep;
        switch (t.getType()) {
        case VBAR: min = 2; sep = " | "; break;
        case ADJ: min = 3; sep = " "; break;
        default: return new Text(grm(t, 1));
        }
        List<Doc> items = new ArrayList<>();
        for (int i = 0; i < t.getChildCount(); i++)
            items.add(new Text(grm(t.getChild(i), min)));
        return new Group("", items, "", sep, false);
    }
    private static String join(Tree t, String sep, int min) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < t.getChildCount(); i++) {
            if (i > 0) sb.append(sep);
            sb.append(grm(t.getChild(i), min));
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------
    // Line wrapping

    private interface Doc { String flat(); }
    private static final class Text implements Doc {
        final String s;
        Text(String s) { this.s = s; }
        public String flat() { return s; }
    }
    private static final class Seq implements Doc {
        final List<Doc> docs;
        Seq(Doc... docs) { this.docs = Arrays.asList(docs); }
        public String flat() {
            StringBuilder sb = new StringBuilder();
            for (Doc d : docs) sb.append(d.flat());
            return sb.toString();
        }
    }
    /** A comma-separated list, which can be broken after any comma;
     *  continuation lines align with the first item. */
    /** A list which can be broken between items.  A broken list uses a
     *  hanging indent: continuation lines are indented 4 more than the
     *  line on which the list starts.  Normally each line is filled with
     *  as many items as fit; a "one per line" list (used for call
     *  arguments) instead breaks right after its opening parenthesis and
     *  puts each item on a line of its own. */
    private static final class Group implements Doc {
        final String open, close, sep;
        final List<Doc> items;
        final boolean onePerLine;
        Group(String open, List<Doc> items, String close) {
            this(open, items, close, ", ", false);
        }
        /** @param sep separates items on one line: ", ", " " or " | ";
         *  a line broken after an item ends with the separator's
         *  non-blank part, if any. */
        Group(String open, List<Doc> items, String close, String sep,
              boolean onePerLine) {
            this.open = open; this.items = items; this.close = close;
            this.sep = sep; this.onePerLine = onePerLine;
        }
        public String flat() {
            StringBuilder sb = new StringBuilder(open);
            for (int i = 0; i < items.size(); i++) {
                if (i > 0) sb.append(sep);
                sb.append(items.get(i).flat());
            }
            return sb.append(close).toString();
        }
    }


    private static List<String> render(Doc d) {
        List<String> lines = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        render(d, lines, cur, 0);
        lines.add(cur.toString());
        return lines;
    }
    /** Render <code>d</code>, which will be followed by
     *  <code>after</code> more characters on its last line. */
    private static void render(Doc d, List<String> lines, StringBuilder cur,
                               int after) {
        if (d instanceof Text) { cur.append(((Text) d).s); return; }
        if (d instanceof Seq) {
            List<Doc> ds = ((Seq) d).docs;
            for (int i = 0; i < ds.size(); i++) {
                int rest = after;
                for (int j = i + 1; j < ds.size(); j++)
                    rest += ds.get(j).flat().length();
                render(ds.get(i), lines, cur, rest);
            }
            return;
        }
        Group g = (Group) d;
        if (cur.length() + g.flat().length() + after <= WIDTH) {
            cur.append(g.flat());
            return;
        }
        cur.append(g.open);
        int align = cur.length();
        int lineIndent = 0;
        while (lineIndent < cur.length() && cur.charAt(lineIndent) == ' ')
            lineIndent++;
        int hang = lineIndent + 4;
        int col = Math.min(hang, align);
        int firstLen = g.items.get(0).flat().length() +
            (g.items.size() == 1 ? g.close.length() + after : 1);
        boolean onePerLine = g.onePerLine;
        if (!g.open.isEmpty() && hang < align &&
            (onePerLine || align + firstLen > WIDTH))
            newline(lines, cur, col);
        String brk = stripTrailing(g.sep);
        for (int i = 0; i < g.items.size(); i++) {
            boolean lastItem = i == g.items.size() - 1;
            int suffix = lastItem ? g.close.length() + after : brk.length();
            Doc item = g.items.get(i);
            if (i > 0) {
                if (!onePerLine &&
                    cur.length() + g.sep.length() - brk.length()
                    + item.flat().length() + suffix <= WIDTH) {
                    cur.append(g.sep.substring(brk.length()));
                } else {
                    newline(lines, cur, col);
                }
            }
            render(item, lines, cur, suffix);
            cur.append(lastItem ? g.close : brk);
        }
    }

    /** End the current line with a backslash continuation. */
    private static void newline(List<String> lines, StringBuilder cur,
                                int col) {
        if (cur.length() > 0 && cur.charAt(cur.length()-1) != ' ')
            cur.append(' ');
        cur.append("\\");
        lines.add(cur.toString());
        cur.setLength(0);
        cur.append(spaces(col));
    }

    // ---------------------------------------------------------------
    // Utilities

    private static String spaces(int n) {
        return n <= 0 ? "" : " ".repeat(n);
    }
    private static String stripTrailing(String s) {
        int e = s.length();
        while (e > 0 && (s.charAt(e-1) == ' ' || s.charAt(e-1) == '\t')) e--;
        return s.substring(0, e);
    }

    /**
     * Command-line interface: <code>CallFilePrinter [--check | --write]
     * file...</code>.  With no option, prints the formatted files to
     * standard output.  <code>--write</code> rewrites each file in place;
     * <code>--check</code> rewrites nothing, but lists the files which
     * aren't already formatted and exits with status 1 if there are any.
     */
    public static void main(String[] args) throws Exception {
        boolean check = false, write = false;
        List<Path> files = new ArrayList<>();
        for (String a : args) {
            if (a.equals("--check")) check = true;
            else if (a.equals("--write")) write = true;
            else files.add(Paths.get(a));
        }
        boolean dirty = false;
        for (Path f : files) {
            String in = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
            String result;
            try {
                result = format(in);
            } catch (IllegalArgumentException | RecognitionException e) {
                System.err.println(f + ": " + e.getMessage());
                dirty = true;
                continue;
            }
            if (check) {
                if (!result.equals(in)) { System.out.println(f); dirty = true; }
            } else if (write) {
                if (!result.equals(in))
                    Files.write(f, result.getBytes(StandardCharsets.UTF_8));
            } else {
                System.out.print(result);
            }
        }
        if (dirty) System.exit(1);
    }
}
