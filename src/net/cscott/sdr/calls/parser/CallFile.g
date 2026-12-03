// Grammar for call definition files (*.calls)
/**
 * Parser for call definition files (<code>*.calls</code>).
 * @doc.test Trivial call file:
 *  js> new CallFileParser("program: basic").calllist().getTree().toStringTree()
 *  (CALLLIST (program basic))
 *  js> new CallFileParser("program: basic\ndef: _courtesy turn 4/4\n  in:8\n  call: wheelaround").calllist().getTree().toStringTree()
 *  (CALLLIST (program basic (def (ITEM _courtesy turn 4/4) (in (EXPR (ITEM 8)) (SEQ (call (EXPR (ITEM wheelaround))))))))
 * @doc.test The 'and' concept is applied to successive calls joined by commas:
 *  js> new CallFileParser("program: basic\ndef: foo\n call: bar,bat").calllist().getTree().toStringTree()
 *  (CALLLIST (program basic (def (ITEM foo) (SEQ (call (EXPR (ITEM and) LPAREN (EXPR (ITEM bar)) (EXPR (ITEM bat))))))))
 * @doc.test Order of option/spoken is normalized:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp("def: foo\n option: REVERSE\n spoken: [10] foo\n call: bar")
 *  (def (ITEM foo) (option REVERSE) (spoken 10 foo) (SEQ (call (EXPR (ITEM bar)))))
 *  js> cp("def: foo\n spoken: [10] foo\n option: REVERSE\n call: bar()")
 *  (def (ITEM foo) (option REVERSE) (spoken 10 foo) (SEQ (call (EXPR (ITEM bar) ())))
 *  js> cp("def: foo\n spoken: [-20, 1] foo\n call: bar")
 *  (def (ITEM foo) (spoken -20 1 foo) (SEQ (call (EXPR (ITEM bar)))))
 * @doc.test Example and figure clauses:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp("def: foo\n call: bar\n example: foo\n  before:\n  ! diagram here\n  after:\n  ! more diagram")
 *  (def (ITEM foo) (example (EXPR (ITEM foo)) before  diagram here
 *   after  more diagram
 *  ) (SEQ (call (EXPR (ITEM bar)))))
 * @doc.test Longer example clause:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp('def: ferris wheel\n'+
 *    >    '  call: stretch(wheel and deal)\n'+
 *    >    '  example: ferris wheel\n'+
 *    >    '    before:\n'+
 *    >    '    !  ^ ^\n'+
 *    >    '    !  A a c C\n'+
 *    >    '    !  ^ ^ v v\n'+
 *    >    '    !  B b d D\n'+
 *    >    '    !      v v\n'+
 *    >    '    after:\n'+
 *    >    '    !  a A\n'+
 *    >    '    !  v v\n'+
 *    >    '    !  b B\n'+
 *    >    '    !  v v\n'+
 *    >    '    !  ^ ^\n'+
 *    >    '    !  C c\n'+
 *    >    '    !  ^ ^\n'+
 *    >    '    !  D d\n')
 *  (def (ITEM ferris wheel) (example (EXPR (ITEM ferris wheel)) before   ^ ^
 *    A a c C
 *    ^ ^ v v
 *    B b d D
 *        v v
 *   after   a A
 *    v v
 *    b B
 *    v v
 *    ^ ^
 *    C c
 *    ^ ^
 *    D d
 *  ) (SEQ (call (EXPR (ITEM stretch) ( (EXPR (ITEM wheel and deal))))))
 * @doc.test Grammar precedence 1: INs bind tightly, FROMs do not:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp("def:foo\n in: 8\n in: 4\n call: bar")
 *  (def (ITEM foo) (in (EXPR (ITEM 8)) (in (EXPR (ITEM 4)) (SEQ (call (EXPR (ITEM bar)))))))
 *  js> cp("def:foo\n in: 4\n from: RH BOX\n  call: bar\n from: LH BOX\n  call: bat")
 *  (def (ITEM foo) (in (EXPR (ITEM 4)) (OPT (from (EXPR (ITEM RH BOX)) (SEQ (call (EXPR (ITEM bar))))) (from (EXPR (ITEM LH BOX)) (SEQ (call (EXPR (ITEM bat))))))))
 * @doc.test Grammar precedence: SEQs bind least tightly:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp("def:foo\n in: 4\n from: RH MINIWAVE\n call: trade\n from: RH BOX\n call: bar")
 *  (def (ITEM foo) (in (EXPR (ITEM 4)) (OPT (from (EXPR (ITEM RH MINIWAVE)) (SEQ (call (EXPR (ITEM trade))))) (from (EXPR (ITEM RH BOX)) (SEQ (call (EXPR (ITEM bar))))))))
 * @doc.test FROM(CONDITION..) requires indentation.
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cfp=new CallFileParser("def:foo\n in:4\n from:RH BOX\n condition:true\n call: bar")
*   net.cscott.sdr.calls.parser.CallFileParser@12a0f6c
 *  js> cfp.def() ; undefined
 *  js> cfp.getNumberOfSyntaxErrors()
 *  1
 * @doc.test PRIMs with numbers:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp("def:foo\n prim: 1 1/2, 1/2, left")
 *  (def (ITEM foo) (SEQ (prim 1 1/2 1/2 left 1/4 ATTRIBS)))
 *  js> cp("def:foo\n prim: 1 1/2, 1/2, left 1/8, force-arc pass-left")
 *  (def (ITEM foo) (SEQ (prim 1 1/2 1/2 left 1/8 (ATTRIBS force-arc pass-left))))
 *  js> cp("def:foo\n prim: -1 1/2, -1/2, none, pass-left")
 *  (def (ITEM foo) (SEQ (prim -1 1/2 -1/2 none 0 (ATTRIBS pass-left))))
 *  js> cp("def:foo\n prim: in -1 1/2, out -1/2, in, pass-left")
 *  (def (ITEM foo) (SEQ (prim in -1 1/2 out -1/2 in 1/4 (ATTRIBS pass-left))))
 * @doc.test Default values for call arguments:
 *  js> function cp(s) { return new CallFileParser(s).def().getTree().toStringTree() }
 *  js> cp("def:foo(a, b=nothing)\n call: bar([a],[b])")
 *  (def (ITEM foo) (ARG (ITEM a)) (ARG (ITEM b) (ITEM nothing)) (SEQ (call (EXPR (ITEM bar) ( (EXPR a) (EXPR b)))))
 *  js> // (note that (EXPR a) and (EXPR b) are actually (EXPR REF[a]) etc
 * @doc.test Spoken language grammar rules, w/ precedence:
 *  js> function g(s) { return new CallFileParser(s).grm_rule().getTree().toStringTree() }
 *  js> g("foo bar|bat? baz")
 *  (| (ADJ foo bar) (ADJ (? bat) baz))
 *  js> g("two <sel=genders> chain")
 *  (ADJ two (REF genders sel) chain)
 *  js> g("two <1=genders> chain")
 *  (ADJ two (REF genders 1) chain)
 *  js> g("two <genders> chain")
 *  (ADJ two (REF genders) chain)
 *  js> g("square thru <n=number> (hands (around|round)?)?")
 *  (ADJ square thru (REF number n) (? (ADJ hands (? (| around round)))))
 */
grammar CallFile;
options {
// parser options
  k=2;
  output=AST;
  //tokenVocab = Ast;
}
tokens {
    CALLLIST;
    BODY;
    ITEM;
    NUMBER;
    ATTRIBS;
    REF;
    ADJ;
    IF;
    OPT;
    SEQ;
    PAR;
    APPLY;
    ARG;
    EXPR;
}
@parser::header {
    package net.cscott.sdr.calls.parser;
    import java.util.ArrayList;
    import java.util.List;
    import org.antlr.runtime.tree.Tree;
    import org.antlr.runtime.CommonToken;

    import net.cscott.sdr.calls.ast.Prim;

    import net.cscott.jdoctest.Doctests;
}
@parser::members {
    public CallFileParser(String s) {
        this(new CommonTokenStream(new CallFileLexer(s)));
    }
}

@lexer::header {
    package net.cscott.sdr.calls.parser;

    import static net.cscott.sdr.util.StringEscapeUtils.unescapeJava;

    import java.util.HashMap;
    import java.util.Map;

    import net.cscott.jdoctest.Doctests;
}
@lexer::members {
    /** Have we seen the line-initial whitespace yet? */
    private boolean afterIndent=false;
    /** Have we seen a colon on this line? */
    private boolean beforeColon=true;
    /** Are we inside a 'prim' operation? */
    private boolean afterPrim=false;
    /** Set the lexer state to begin parsing a grammar rule. */
    public void setToRuleStart() {
        afterIndent=true; beforeColon=false; afterPrim=false;
    }
    // this is a little bit sketchy!
    /** Override superclass' nextToken to insert the IndentProcessor */
    @Override
    public Token nextToken() { return indentProcessor.nextToken(); }
    protected Token superNextToken() { return super.nextToken(); }
    public final IndentProcessor indentProcessor;
    {
        indentProcessor = new IndentProcessor(new TokenSource() {
                public String getSourceName() {
                    return CallFileLexer.this.getSourceName();
                }
                public Token nextToken() {
                    return superNextToken();
                }
            });
    }
    // this constructor is primarily for test suite use, but it's a
    // convenient place to put the doctests.  Pity that ANTLR doesn't
    // let me generate a proper top-level lexer doc comment.
    /**
      * Call file lexer.
      * Call files are indent-sensitive, like Python.  An inner
      * IndentProcessor is used to convert leading whitespace into
      * synthetic INDENT/DEDENT tokens, where appropriate.
      * @doc.test Simple tokens:
      *  js> new CallFileLexer("program: basic").tokensToString()
      *  1.0: "program"
      *  1.7: ":"
      *  1.9: "basic"
      *  1.14: <EOF>
      * @doc.test INITIAL_WS should trigger at the beginning of every line:
      *  js> new CallFileLexer("+", false).tokensToString() // length-1 match
      *  1.0: <INITIAL_WS>""
      *  1.0: "+"
      *  1.1: <EOF>
      *  js> new CallFileLexer("// foo", false).tokensToString() // comments
      *  1.0: <INITIAL_WS>""
      *  1.6: <EOF>
      *  js> new CallFileLexer("program: basic", false).tokensToString() //IDENT
      *  1.0: <INITIAL_WS>""
      *  1.0: "program"
      *  1.7: ":"
      *  1.9: "basic"
      *  1.14: <EOF>
      *  js> new CallFileLexer("don't", false).tokensToString() // apostrophe
      *  1.0: <INITIAL_WS>""
      *  1.0: "don't"
      *  1.5: <EOF>
      * @doc.test Indent processing with spaces:
      *  js> new CallFileLexer("program: basic\n def: foo").tokensToString()
      *  1.0: "program"
      *  1.7: ":"
      *  1.9: "basic"
      *  2.1: "<indent>"
      *  2.1: "def"
      *  2.4: ":"
      *  2.6: "foo"
      *  2.9: "<dedent>"
      *  2.9: <EOF>
      * @doc.test Tab stops at 8-character boundaries:
      *  js> new CallFileLexer("foo\n \tbar\n        bat").tokensToString()
      *  1.0: "foo"
      *  2.2: "<indent>"
      *  2.2: "bar"
      *  3.8: "bat"
      *  3.11: "<dedent>"
      *  3.11: <EOF>
      * @doc.test Multiple indentation levels:
      *  js> new CallFileLexer("foo\n bar\n\tbat\nbaz").tokensToString()
      *  1.0: "foo"
      *  2.1: "<indent>"
      *  2.1: "bar"
      *  3.1: "<indent>"
      *  3.1: "bat"
      *  4.0: "<dedent>"
      *  4.0: "<dedent>"
      *  4.0: "baz"
      *  4.3: <EOF>
      *  js> new CallFileLexer("foo\n bar\n\tbat\n baz").tokensToString()
      *  1.0: "foo"
      *  2.1: "<indent>"
      *  2.1: "bar"
      *  3.1: "<indent>"
      *  3.1: "bat"
      *  4.1: "<dedent>"
      *  4.1: "baz"
      *  4.4: "<dedent>"
      *  4.4: <EOF>
      * @doc.test Keywords only apply before colons:
      *  js> cl = new CallFileLexer("def: def")
      *  net.cscott.sdr.calls.parser.CallFileLexer@ce5b1c
      *  js> cl.nextToken().getType() == cl.DEF
      *  true
      *  js> cl.nextToken().getType() == cl.COLON
      *  true
      *  js> cl.nextToken().getType() == cl.IDENT
      *  true
      *  js> cl.nextToken().getType()
      *  -1
      * @doc.test Comment match is non-greedy:
      *  js> new CallFileLexer("/* foo *"+"/ bar /* bat *"+"/").tokensToString()
      *  1.10: "bar"
      *  1.23: <EOF>
      * @doc.test Special keywords available only after 'prim':
      *  js> cl = new CallFileLexer("out", false)
      *  net.cscott.sdr.calls.parser.CallFileLexer@1f3aa07
      *  js> cl.nextToken().getType() == cl.INITIAL_WS
      *  true
      *  js> cl.nextToken().getType() == cl.IDENT
      *  true
      *  js> cl.nextToken().getType()
      *  -1
      *  js> cl = new CallFileLexer("prim: out", false)
      *  net.cscott.sdr.calls.parser.CallFileLexer@1fc2fb
      *  js> cl.nextToken().getType() == cl.INITIAL_WS
      *  true
      *  js> cl.nextToken().getType() == cl.PRIM
      *  true
      *  js> cl.nextToken().getType() == cl.COLON
      *  true
      *  js> cl.nextToken().getType() == cl.OUT
      *  true
      *  js> cl.nextToken().getType()
      *  -1
      */
    public CallFileLexer(String s) {
        this(s, true);
    }
    public CallFileLexer(String s, boolean useIndentProcessor) {
        this(new ANTLRStringStream(s));
        indentProcessor.disabled = !useIndentProcessor;
    }
    /** For testing. */
    public String tokensToString() {
        StringBuilder sb=new StringBuilder();
        Token t;
        do {
            if (sb.length() > 0) sb.append('\n');
            t = nextToken();
            sb.append(t.getLine());
            sb.append('.');
            sb.append(t.getCharPositionInLine());
            sb.append(": ");
            if (t.getType()==Token.EOF) sb.append("<EOF>");
            else {
                if (t.getType() == INITIAL_WS) sb.append("<INITIAL_WS>");
                sb.append('"');
                for (char c: t.getText().toCharArray())
                    switch (c) {
                    case '\n': sb.append("\\n"); break;
                    case '\r': sb.append("\\r"); break;
                    case '\t': sb.append("\\t"); break;
                    default: sb.append(c); break;
                    }
                sb.append('"');
            }
        } while (t.getType() != Token.EOF);
        return sb.toString();
    }

    /////////////////////////////////////////////////
    /** Inner class: a token stream filter to implement
     * INDENT/DEDENT processing. */
    public static class IndentProcessor
        implements TokenSource {
        protected TokenSource input;
        private final List<Token> pushBack = new ArrayList<>();
        private final List<Integer> stack = new ArrayList<>();

        /** Stream to read tokens from */
        public IndentProcessor(TokenSource in) {
            input = in;
            pushTab(0);
        }
        /** Set to true to disable the IndentProcessor. */
        public boolean disabled = false;
        public String getSourceName() { return input.getSourceName(); }

        /** All comments seen in the input, in source order, including
         *  runs of blank lines (see {@link Comment#isBlank()}).  The parser
         *  never sees comments; {@link CommentAttacher} uses this list to
         *  attach them to the tree after parsing. */
        public final List<Comment> comments = new ArrayList<>();
        /** The first token on each logical line (that is, excluding
         *  backslash-continued lines), indexed by line number. */
        public final Map<Integer,Token> lineStartTokens = new HashMap<>();
        /** The visual (tab-expanded) indentation of each logical line,
         *  indexed by line number. */
        public final Map<Integer,Integer> lineStartColumns = new HashMap<>();
        /** Line number of the most recent real (non-hidden) token. */
        private int lastRealLine = -1;
        /** Last line occupied by the most recent real token or comment. */
        private int lastEndLine = 0;

        private Token pullToken() {
            if (pushBack.isEmpty()) {
                Token t;
                do { // skip hidden tokens from input source.
                    t = input.nextToken();
                    noteToken(t);
                } while (t.getChannel()==Token.HIDDEN_CHANNEL);
                return t;
            }
            else return pushBack.remove(pushBack.size()-1);
        }
        /** Record comments, and track the positions of the real tokens
         *  around them. */
        private void noteToken(Token t) {
            int type = t.getType();
            if (type == COMMENT) {
                noteBlankLines(t);
                comments.add(new Comment(t, t.getLine() == lastRealLine,
                                         visualColumn(t)));
                lastEndLine = endLine(t);
            } else if (type == Token.EOF) {
                if (!sawEOF) noteBlankLines(t);
                sawEOF = true;
            } else if (t.getChannel() != Token.HIDDEN_CHANNEL &&
                       type != INITIAL_WS) {
                noteBlankLines(t);
                lastRealLine = t.getLine();
                lastEndLine = endLine(t);
            }
        }
        private boolean sawEOF = false;
        /** Record any blank lines between the previous real token or
         *  comment and the given token. */
        private void noteBlankLines(Token t) {
            int n = t.getLine() - lastEndLine - 1;
            if (n > 0) comments.add(Comment.blankLines(lastEndLine + 1, n));
        }
        /** Visual column of the start of the given token, with tabs
         *  expanded as for indentation. */
        static int visualColumn(Token t) {
            if (t instanceof CommonToken) {
                CommonToken ct = (CommonToken) t;
                CharStream cs = ct.getInputStream();
                int start = ct.getStartIndex(), pos = ct.getCharPositionInLine();
                if (cs != null && start >= pos && pos > 0)
                    return countWhiteSpace(cs.substring(start - pos, start - 1));
            }
            return Math.max(0, t.getCharPositionInLine());
        }
        /** Last line occupied by the given token. */
        static int endLine(Token t) {
            int line = t.getLine();
            if (t instanceof CommonToken) {
                CommonToken ct = (CommonToken) t;
                CharStream cs = ct.getInputStream();
                if (cs != null && ct.getStopIndex() >= ct.getStartIndex()) {
                    String s = cs.substring(ct.getStartIndex(), ct.getStopIndex());
                    for (int i = 0; i < s.length(); i++)
                        if (s.charAt(i) == '\n') line++;
                }
            }
            return line;
        }
        private void pushToken(Token t) { pushBack.add(t); }

        private void pushTab(int i) { stack.add(i); }
        private int peekTab() { return stack.get(stack.size()-1); }
        private int popTab() { return stack.remove(stack.size()-1); }

        /** This function implements tab expansion.  We use 8-space tabs. */
        private static int countWhiteSpace(String s) {
            int t = 8; // 8-space tabs.
            int cnt=0;
            for (char c : s.toCharArray())
                switch(c) {
                case '\t': // ma
                    cnt = ((cnt/t)+1)*t; break;
                default:
                    cnt++; break;
                }
            return cnt;
        }

        /** This makes us a {@link TokenSource}. */
        public Token nextToken() {
            Token t = pullToken();
            if (disabled) return t; // allow bypass for testing.
            if (t.getType()==INITIAL_WS) {
                Token tt = t;
                // replace this with the appropriate INDENT/DEDENT
                // token.
                t = pullToken(); // use the column of next.
                if (t.getType()==INITIAL_WS) {
                    // discard original token: it was an empty line
                    pushToken(t); // try this one again
                    return nextToken(); // by tail-recursing
                }
                int column = countWhiteSpace(tt.getText());
                if (t.getType() != Token.EOF) {
                    // 't' is the first token on a logical line
                    lineStartTokens.put(t.getLine(), t);
                    lineStartColumns.put(t.getLine(), column);
                }
                if (column < peekTab()) {
                    pushToken(t); pushToken(tt);
                    popTab();
                    return buildToken(t, DEDENT);
                }
                if (column > peekTab()) {
                    pushToken(t); pushToken(tt);
                    pushTab(column);
                    return buildToken(t, INDENT);
                }
            }
            if (t.getType()==Token.EOF && peekTab()>0) {
                // make sure we emit all necessary dedents
                pushToken(t);
                popTab();
                return buildToken(t, DEDENT);
            }
            return t; // "short circuit"
        }
        private Token buildToken(Token source, int type) {
            Token t = new CommonToken
                (type, (type==INDENT)?"<indent>":(type==DEDENT)?"<dedent>":
                       "<unk>");
            t.setCharPositionInLine(source.getCharPositionInLine());
            t.setLine(source.getLine());
            return t;
        }
    }
}

// -------------------------------------------------------------------
// The parser
// -------------------------------------------------------------------

// start production for call list.
calllist
    : ( program )*
      EOF // end-of-file
        -> ^(CALLLIST program*)
    ;
// another start production for parsing grammar rules
grammar_start
    : grm_rule EOF!
    ;

program
    : PROGRAM^ COLON! IDENT ( def )*
    ;

def
    : DEF COLON name_and_args INDENT os? pieces example* DEDENT
        -> ^(DEF name_and_args os? example* pieces)
    ;
name_and_args
    : simple_words ( LPAREN! decl_args RPAREN! )?
    ;
decl_args
    : decl_arg (COMMA! decl_arg)*
    ;
decl_arg!
    : simple_words (EQUALS simple_words)? /* optional default value */
        -> ^(ARG simple_words simple_words?)
    ;
os  : option (spoken)?
    | spoken (option)?
        -> option? spoken
    ;
option
    : OPTION^ COLON! IDENT ( COMMA! IDENT )*
    ;
spoken
    : SPOKEN^ COLON! (priority)? grm_rule
    ;
// [prec] or [prec, priority]: see Rule
priority
    : LBRACK! number (COMMA! number)? RBRACK!
    ;
example
    : EXAMPLE^ COLON! and_body_seq
      INDENT! BEFORE COLON! figure AFTER COLON! figure DEDENT!
    ;
figure
    @init { StringBuilder sb=new StringBuilder(); }
    : ( FIGURE { sb.append($FIGURE.getText()); sb.append('\n'); } )+
       -> ^(FIGURE[sb.toString()])
    ;

// note that 'opt' productions (for example) can end with 'pieces', so
// there's an ambiguity here.  Given:
//  def: trade
//    from: COUPLE
//      in: 6
//      select: BEAU
//      ...
//    from: RH MINIWAVE, LH MINIWAVE
//      ...
// we want to parse this as
//   (DEF (EXPR trade) (OPT (FROM ...) (FROM ...)))
// not:
//   (DEF (EXPR trade) (OPT (FROM ... (OPT (FROM ...)))))
// But for 'res' productions such as 'in' and 'condition', we do want
//   (IN (SEQ ...))
// not:
//   (IN (SEQ ...)) (SEQ ...)
//
// We factor the grammar and use precedence to resolve the ambiguity.

pieces
    : res // restriction
    | opt
    | par
    | pieces_term
    ;
fragment pieces_term
    : seq
    | pieces_factor
    ;
fragment pieces_factor
    : INDENT! pieces DEDENT!
    ;

/// restrictions/timing
res
    : IN^ COLON! expr_body pieces
    // the IF node takes its source position from the keyword, so that
    // comments can be attached to it
    | CONDITION COLON expr_body cond_msg pieces
        -> ^(IF[$CONDITION, "IF"] BEFORE expr_body cond_msg pieces)
    | ENDS IN COLON expr_body cond_msg pieces
        -> ^(IF[$ENDS, "IF"] AFTER expr_body cond_msg pieces)
    ;

// informational
// XXX not yet integrated into grammar
// (we'd rather ENDS IN to come last, as a suffix to a one_opt, but that
// causes ambiguities)
// ASSERT is very similar to CONDITION except that it
// indicates a programmer error, rather than a simple "can't do that
// from here"
assertion
    : ASSERT^ COLON! expr_body cond_msg
    ;

// options (exactly one of the list must be selected)
opt
    : ( options {greedy=true;} : one_opt)+
        -> ^(OPT one_opt+)
    ;
fragment one_opt
    : FROM^ COLON! or_body_seq pieces_term
    ;

seq
    : ( options {greedy=true;} : one_seq)+
        -> ^(SEQ one_seq+)
    ;
fragment one_seq
    : PRIM^ COLON! prim_body
    | CALL^ COLON! and_body_seq
    | PART^ COLON! how_many pieces_factor
    | IPART^ COLON! how_many pieces_factor
    | XPART^ COLON! how_many pieces_factor
    ;
fragment how_many
    : expr_body
    // if not present, default is 1
    | -> ^(EXPR ^(ITEM ^(NUMBER["1"])))
    ;

par
    : ( options {greedy=true;} : one_par)+
        -> ^(PAR one_par+)
    ;

fragment one_par
    : SELECT^ COLON! or_body_seq pieces_term
    ;

simple_word
    : IDENT
    | number
    ;
simple_words
    : simple_word+
        -> ^(ITEM simple_word+)
    ;
words_or_ref
    : simple_words
    | ref
    ;
ref!
    : LBRACK IDENT RBRACK
        -> ^(REF[$IDENT.getText()])
    ;
and_body_seq
    : (expr_body COMMA expr_body) =>
       expr_body (COMMA expr_body)+
        -> ^(EXPR ^(ITEM IDENT["and"]) LPAREN expr_body+)
    | expr_body
    ;

or_body_seq
    : (expr_body COMMA expr_body) =>
       expr_body (COMMA expr_body)+
        -> ^(EXPR ^(ITEM IDENT["or"]) LPAREN expr_body+)
    | expr_body
    ;

cond_msg
    : COMMA! LBRACK! number^ RBRACK! simple_words
    | COMMA simple_words -> ^(NUMBER["1"] simple_words)
    | -> ^(NUMBER["0"])
    ;

expr_body
    : words_or_ref (LPAREN expr_args? RPAREN)?
        -> ^(EXPR words_or_ref LPAREN? expr_args?)
    ;
expr_args
    : expr_body (COMMA! expr_body)*
    ;

prim_body
    : in_out_num COMMA! in_out_num COMMA! turn opt_prim_attrib
    ;
in_out_num
    : (IN | OUT | ROLL | SWEEP)? number
    ;
turn
    : (IN | OUT | RIGHT | LEFT | ROLL | SWEEP) opt_turn_amt
    | NONE -> NONE ^(NUMBER["0"])
    ;
opt_turn_amt
    // default amount is one-quarter
    : -> ^(NUMBER["1/4"])
    | number
    ;
opt_prim_attrib!
    : COMMA prim_flag+
        -> ^(ATTRIBS prim_flag+)
    |
        -> ^(ATTRIBS)
    ;
fragment
prim_flag
    : {Prim.Flag.contains(Prim.Flag.canon(input.LT(1).getText()))}?
        IDENT
    ;

number
    @init { String nstr=null; }
    : ( opt_sign (INTEGER)? INTEGER SLASH INTEGER ) =>
      s=opt_sign (p=INTEGER)? n=INTEGER SLASH d=INTEGER
        {nstr = $s.s+(p==null?"":(p.getText()+" "))+n.getText()+"/"+d.getText();}
        -> ^(NUMBER[nstr])
    | s=opt_sign i=INTEGER
        { nstr = $s.s+i.getText(); }
        -> ^(NUMBER[nstr])
    ;
opt_sign returns [String s]
    : MINUS { $opt_sign.s="-";}
    | PLUS { $opt_sign.s="+"; }
    | /* nothing */ { $opt_sign.s=""; };

// Rule Grammar forms, from highest to lowest precedence
// <bar> <foo=bar>
// x? x+ x*
// x x x
// x | y
// ( x )

grm_rule
    : (grm_term VBAR grm_term) =>
      grm_term ( VBAR grm_term )+
        -> ^(VBAR grm_term+)
    | grm_term
    ;
grm_term
    : (grm_factor grm_factor) =>
      grm_factor ( grm_factor )+
        -> ^(ADJ grm_factor+)
    | grm_factor
    ;
grm_factor
    : (grm_exp grm_mult) =>
      grm_exp grm_mult
        -> ^(grm_mult grm_exp)
    | grm_exp
    ;
grm_exp
    : LPAREN! grm_rule RPAREN!
    | IDENT
    | LANGLE ( ref_or_int EQUALS )? IDENT RANGLE
        -> ^(REF IDENT ref_or_int?)
    ;
ref_or_int
    : IDENT | INTEGER ;
grm_mult
    : PLUS | QUESTION | STAR ;

//----------------------------------------------------------------------------
// The scanner
//----------------------------------------------------------------------------

// whitespace at start of line used for INDENT processing
// first rule; will always match if afterIndent is false.
INITIAL_WS
    : {!afterIndent}?=> // at start of line.
    ( ' ' | '\t' )*
    { afterIndent=true; }
    ;

COMMENT
    // Single-line comments
    : {afterIndent}?=>
      '//' (~('\n'|'\r'))* { $channel=HIDDEN; }
    // Block comments
    | {afterIndent}?=>
      '/*' .* '*/' // NOTE: we're not calling NL here; & .* is magically ungreedy
      { $channel=HIDDEN; }
    ;

// Literals

INTEGER
    : {afterIndent}?=>
      ('0'..'9')+
    ;

// newline processing
fragment NL
    : // handle newlines
      ( '\r\n' // DOS/Windows (greedy match, comes first)
      | '\r' // Macintosh
      | '\n' // Unix
      )
      // increment the line count in the scanner
      { this.afterIndent=false; this.beforeColon=true; this.afterPrim=false; }
    ;

// Whitespace -- ignored
WS
    : {afterIndent}?=> // not start-of-line whitespace
      ( ' ' | '\t' )
      { $channel=HIDDEN; }
    ;
WSNL
    : '\\' (' '|'\t')* ('\r\n' | '\r' | '\n' )
      { $channel=HIDDEN; /* an escaped newline: no NL processing */ }
    | NL
      { $channel=HIDDEN; }
    ;

// Parse formation figure
FIGURE
    : {afterIndent}?=>
      '!' (~('\n'|'\r'))*
      { setText(getText().substring(1)); }
    ;

// keywords
DEF :      {afterIndent && beforeColon}?=> 'def' ;
FROM:      {afterIndent && beforeColon}?=> 'from' ;
IN:        {(afterIndent && beforeColon) || afterPrim}?=> 'in' ;
SELECT:    {afterIndent && beforeColon}?=> 'select' ;
CONDITION: {afterIndent && beforeColon}?=> 'condition' ;
CALL:      {afterIndent && beforeColon}?=> 'call' ;
PART:      {afterIndent && beforeColon}?=> 'part' ;
IPART:     {afterIndent && beforeColon}?=> 'ipart' ;
XPART:     {afterIndent && beforeColon}?=> 'xpart' ;
PRIM:      {afterIndent && beforeColon}?=> 'prim' { afterPrim=true;};
PROGRAM:   {afterIndent && beforeColon}?=> 'program' ;
OPTION:    {afterIndent && beforeColon}?=> 'option' ;
SPOKEN:    {afterIndent && beforeColon}?=> 'spoken' ;
EXAMPLE:   {afterIndent && beforeColon}?=> 'example' ;
BEFORE:    {afterIndent && beforeColon}?=> 'before' ;
AFTER:     {afterIndent && beforeColon}?=> 'after' ;
ENDS:      {afterIndent && beforeColon}?=> 'ends' ;
ASSERT:    {afterIndent && beforeColon}?=> 'assert' ;
// special keywords for PRIM statements
OUT:       {afterPrim}?=> 'out';
LEFT:      {afterPrim}?=> 'left';
RIGHT:     {afterPrim}?=> 'right';
ROLL:      {afterPrim}?=> 'roll';
SWEEP:     {afterPrim}?=> 'sweep';
NONE:      {afterPrim}?=> 'none';

IDENT
  : {afterIndent}?=>
    // an apostrophe, as in "don't", but not at the start of a word
    ('_'|'a'..'z'|'A'..'Z') ('_'|'a'..'z'|'A'..'Z'|'0'..'9'|'-'|'\'')*
  | {afterIndent}?=>
    '"' ((~('\\'|'"'))|('\\' . ))* '"'
        { setText(unescapeJava(getText().substring(1,getText().length()-1))); }
  ;

// Operators
COMMA      : {afterIndent}?=> ','   ;
COLON      : {afterIndent}?=> ':' { this.beforeColon=false; }  ;
LPAREN     : {afterIndent}?=> '('   ;
RPAREN     : {afterIndent}?=> ')'   ;
LBRACK     : {afterIndent}?=> '['   ;
RBRACK     : {afterIndent}?=> ']'   ;
SLASH      : {afterIndent}?=> '/'   ;
QUESTION   : {afterIndent}?=> '?'   ;
LANGLE     : {afterIndent}?=> '<'   ;
RANGLE     : {afterIndent}?=> '>'   ;
EQUALS     : {afterIndent}?=> '='   ;
VBAR       : {afterIndent}?=> '|'   ;
PLUS       : {afterIndent}?=> '+'   ;
MINUS      : {afterIndent}?=> '-'   ;
STAR       : {afterIndent}?=> '*'   ;

// real (stub) definitions for imaginary lexer tokens (blah)
// synthetic tokens
fragment INDENT : {false}?=> '\t';
fragment DEDENT : {false}?=> '\t';

// that's all, folks!
