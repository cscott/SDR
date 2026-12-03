package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.marpa.Grammar.Rule;
import net.cscott.sdr.calls.marpa.Grammar.Symbol;

/**
 * The recognizer: an Earley parser, after Kegler's Marpa ("Marpa, a
 * practical general parser: the recognizer", arXiv:1910.08129).
 * <p>
 * It reads every token of the input, and keeps, for each position, the
 * Earley set of the rules that are under way there.  From these it
 * answers, for each prefix of the input, whether the prefix is a whole
 * parse ({@link #complete}) and which terminals could come next
 * ({@link #expected}).  Each Earley item keeps its <i>links</i>: how it
 * was reached.  The {@link Forest} reads the parses from those.
 * </p><p>
 * The grammar has no nullable symbols (see {@link Grammar}), which is
 * the effect of Aycock and Horspool's rewriting.  This makes completion
 * simple: a rule always ends after it starts, so the Earley set where it
 * started is finished, and the items waiting there for its symbol are
 * advanced once for each new {@link Node}.
 * </p><p>
 * <b>Leo's optimization.</b>  Without it, right recursion costs
 * quadratic time: in "tandem tandem ... trade and roll and roll ...",
 * each "roll" completes every pending "tandem".  Following Leo (1991)
 * and Marpa, if exactly one item of set <i>i</i> waits for symbol
 * <i>A</i>, and <i>A</i> is the last symbol of its rule, completing
 * <i>A</i> from <i>i</i> would complete that rule, and perhaps a chain
 * of such rules above it.  A {@link Leo} item for <i>A</i> in set
 * <i>i</i> remembers that chain, and completing <i>A</i> adds only the
 * item at its top, with a link which names the chain.  The
 * {@link Forest} builds the items and nodes in between when it needs
 * them.  The recognizer is then linear for every LR-regular grammar.
 * </p><p>
 * In the call grammar Leo's optimization seldom applies.  Where
 * {@code <anything>} is predicted, so are the suffix rules
 * ({@code <anything> and roll}), and they wait for {@code <anything>}
 * too, so no item waits for it alone.  And the grammar is ambiguous on
 * purpose: in "tandem tandem trade and roll and roll", each "and roll"
 * can attach at any level, so there is a node for each (start, end)
 * pair, and nested prefixes with suffixes cost quadratic time however
 * they are parsed.  Nested prefixes alone, nested suffixes alone, and
 * {@code ;} lists are linear: the first completes its chain once, at
 * the end, and the others are left recursive.
 * </p>
 * @doc.test Leo's optimization makes right recursion linear, and the
 *  forest builds the chain it skipped:
 *  js> importPackage(net.cscott.sdr.calls.marpa)
 *  js> g = new Grammar("S"); undefined
 *  js> g.rule("S", "a <S>", function(k) { return "(a"+k[1]+")"; }, 0); undefined
 *  js> g.rule("S", "a", function(k) { return "a"; }, 0); undefined
 *  js> g.setStart(g.nonterminal("S"))
 *  js> function run(n) {
 *    >   var a = []; for (var i=0; i<n; i++) a.push("a");
 *    >   return new Recognizer(g, Token.tokenize(a.join(" ")));
 *    > }
 *  js> [run(10).size(), run(20).size(), run(40).size()]
 *  51,101,201
 *  js> run(40).leoItems()
 *  39
 *  js> new Forest(run(5), 8).parses().get(0).value()
 *  (a(a(a(aa))))
 */
@Doctests
public final class Recognizer {
    /** An Earley item: {@code rule} with {@code dot} symbols of its
     *  right-hand side read, started at {@code origin}, in the set of
     *  {@code end}. */
    public static final class Item {
        public final Rule rule;
        public final int dot, origin, end;
        /** How this item was reached, if {@code dot > 0}. */
        final List<Link> links = new ArrayList<>(1);
        Item(Rule rule, int dot, int origin, int end) {
            this.rule = rule;
            this.dot = dot;
            this.origin = origin;
            this.end = end;
        }
        public boolean isComplete() { return dot == rule.rhs.size(); }
        Symbol next() { return isComplete() ? null : rule.rhs.get(dot); }
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append('[').append(rule.lhs).append(" ::=");
            for (int i = 0; i <= rule.rhs.size(); i++) {
                if (i == dot) sb.append(" .");
                if (i < rule.rhs.size()) sb.append(' ').append(rule.rhs.get(i));
            }
            sb.append(", ").append(origin).append('-').append(end).append(']');
            return sb.toString();
        }
    }
    /** One way of reaching an item: from {@code predecessor} (the same
     *  rule, one symbol earlier), by reading a token ({@code token} is its
     *  index) or a completed nonterminal ({@code node}).  If {@code leo}
     *  is not null, {@code node} is the bottom of the chain {@code leo}
     *  names, and the node for {@code predecessor}'s symbol is built from
     *  it (see {@link Forest}). */
    record Link(Item predecessor, int token, Node node, Leo leo) { }

    /** A Leo item: in some Earley set, {@code penult} is the only item
     *  waiting for {@code symbol}, and {@code symbol} is the last symbol
     *  of its rule.  {@code next} is the Leo item for {@code penult}'s
     *  own symbol in the set where {@code penult} started, if there is
     *  one: the next link up the chain. */
    static final class Leo {
        final Symbol symbol;
        final Item penult;
        final Leo next;
        Leo(Symbol symbol, Item penult, Leo next) {
            this.symbol = symbol;
            this.penult = penult;
            this.next = next;
        }
        /** The item at the top of the chain, which is completed when the
         *  bottom is. */
        Item top() {
            Leo l = this;
            while (l.next != null) l = l.next;
            return l.penult;
        }
    }

    /** All the completed items for {@code symbol} from {@code start} to
     *  {@code end}: the ways of reading those tokens as that symbol. */
    public static final class Node {
        public final Symbol symbol;
        public final int start, end;
        final List<Item> items = new ArrayList<>(1);
        Node(Symbol symbol, int start, int end) {
            this.symbol = symbol;
            this.start = start;
            this.end = end;
        }
        @Override
        public String toString() {
            return symbol+"["+start+"-"+end+"]";
        }
    }

    private static final class EarleySet {
        final Map<Long,Item> items = new HashMap<>();
        final List<Item> order = new ArrayList<>();
        /** Items waiting for each nonterminal. */
        final Map<Symbol,List<Item>> waiting = new HashMap<>();
        /** Completed nodes ending here, by symbol and start. */
        final Map<Long,Node> nodes = new HashMap<>();
        final Set<Symbol> predicted = new java.util.HashSet<>();
        /** Leo items, by symbol; null where there is none. */
        final Map<Symbol,Leo> leo = new HashMap<>();
    }
    /** Marks a Leo item under construction, to stop unit-rule cycles. */
    private static final Leo IN_PROGRESS = new Leo(null, null, null);

    public final Grammar grammar;
    public final List<Token> tokens;
    private final List<EarleySet> sets = new ArrayList<>();
    /** The index of the first token which no parse can read, or -1. */
    private int errorAt = -1;

    public Recognizer(Grammar grammar, List<Token> tokens) {
        this.grammar = grammar;
        this.tokens = List.copyOf(tokens);
        run();
    }

    private static long key(Rule r, int dot, int origin) {
        return (((long) r.id) << 32) | (((long) dot) << 20) | origin;
    }

    private void run() {
        EarleySet s0 = new EarleySet();
        sets.add(s0);
        predict(s0, 0, grammar.start());
        for (int j = 0; j <= tokens.size(); j++) {
            EarleySet set = sets.get(j);
            EarleySet nextSet = new EarleySet();
            Token tok = j < tokens.size() ? tokens.get(j) : null;
            for (int i = 0; i < set.order.size(); i++) {
                Item item = set.order.get(i);
                if (item.isComplete()) {
                    complete(set, j, item);
                    continue;
                }
                Symbol x = item.next();
                if (!x.terminal) {
                    predict(set, j, x);
                } else if (tok != null && x.name.equals(tok.terminal())) {
                    add(nextSet, item.rule, item.dot+1, item.origin, j+1)
                        .links.add(new Link(item, j, null, null));
                }
            }
            if (tok == null) break;
            if (nextSet.order.isEmpty()) {
                errorAt = j;
                break;
            }
            sets.add(nextSet);
        }
    }
    private Item add(EarleySet set, Rule r, int dot, int origin, int end) {
        long k = key(r, dot, origin);
        Item it = set.items.get(k);
        if (it == null) {
            it = new Item(r, dot, origin, end);
            set.items.put(k, it);
            set.order.add(it);
            Symbol next = it.next();
            if (next != null && !next.terminal)
                set.waiting.computeIfAbsent(next, x -> new ArrayList<>()).add(it);
        }
        return it;
    }
    private void predict(EarleySet set, int j, Symbol x) {
        if (!set.predicted.add(x)) return;
        for (Rule r : x.rules)
            add(set, r, 0, j, j);
    }
    private void complete(EarleySet set, int j, Item item) {
        Symbol lhs = item.rule.lhs;
        long k = (((long) lhs.id) << 32) | item.origin;
        Node node = set.nodes.get(k);
        boolean fresh = node == null;
        if (fresh) {
            node = new Node(lhs, item.origin, j);
            set.nodes.put(k, node);
        }
        node.items.add(item);
        if (!fresh) return; // the waiting items have been advanced already
        // No rule is empty, so origin < j, and the set at origin is final.
        Leo leo = leo(item.origin, lhs);
        if (leo != null) {
            Item top = leo.top();
            add(set, top.rule, top.dot+1, top.origin, j).links.add
                (new Link(top, -1, node, leo.next == null ? null : leo));
            return;
        }
        List<Item> waiting = sets.get(item.origin).waiting.get(lhs);
        if (waiting == null) return;
        for (Item w : waiting)
            add(set, w.rule, w.dot+1, w.origin, j)
                .links.add(new Link(w, -1, node, null));
    }
    /** The Leo item for {@code x} in the finished set {@code i}, or
     *  null. */
    private Leo leo(int i, Symbol x) {
        EarleySet set = sets.get(i);
        if (set.leo.containsKey(x)) {
            Leo l = set.leo.get(x);
            return l == IN_PROGRESS ? null : l;
        }
        Leo result = null;
        List<Item> waiting = set.waiting.get(x);
        if (waiting != null && waiting.size() == 1 &&
            waiting.get(0).dot == waiting.get(0).rule.rhs.size() - 1) {
            Item penult = waiting.get(0);
            // In a cycle of unit rules, the chain stops where it meets
            // itself: it is shorter, and still right.
            set.leo.put(x, IN_PROGRESS);
            result = new Leo(x, penult, leo(penult.origin, penult.rule.lhs));
        }
        set.leo.put(x, result);
        return result;
    }

    /** The number of tokens read: the length of the input, unless there
     *  is a syntax error. */
    public int length() { return sets.size()-1; }
    /** The index of the first token no parse can read, or -1 if every
     *  token was read. */
    public int errorAt() { return errorAt; }
    /** The parses of the first {@code n} tokens as the start symbol, or
     *  null if there are none. */
    public Node parses(int n) {
        if (n >= sets.size()) return null;
        return sets.get(n).nodes.get((((long) grammar.start().id) << 32) | 0);
    }
    /** The parses of the whole input, or null if there are none. */
    public Node parses() {
        return errorAt >= 0 ? null : parses(tokens.size());
    }
    /** True if the first {@code n} tokens are a whole parse. */
    public boolean complete(int n) { return parses(n) != null; }
    /** The terminals which could follow the first {@code n} tokens. */
    public Set<String> expected(int n) {
        if (n >= sets.size()) return Collections.emptySet();
        Set<String> result = new LinkedHashSet<>();
        for (Item it : sets.get(n).order) {
            Symbol x = it.next();
            if (x != null && x.terminal) result.add(x.name);
        }
        return result;
    }
    /** The number of Leo items, for statistics. */
    public int leoItems() {
        int n = 0;
        for (EarleySet s : sets)
            for (Leo l : s.leo.values()) if (l != null) n++;
        return n;
    }
    /** The number of Earley items, for statistics. */
    public int size() {
        int n = 0;
        for (EarleySet s : sets) n += s.order.size();
        return n;
    }
}
