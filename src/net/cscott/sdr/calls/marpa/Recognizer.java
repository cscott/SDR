package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
 * the effect of Aycock and Horspool's rewriting.  Leo's optimization for
 * right recursion is not implemented yet: calls are short, so the
 * quadratic cost of long right-recursive chains doesn't matter.
 * </p>
 */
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
     *  index) or a completed nonterminal ({@code node}). */
    record Link(Item predecessor, int token, Node node) { }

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
    }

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
                        .links.add(new Link(item, j, null));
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
        List<Item> waiting = sets.get(item.origin).waiting.get(lhs);
        if (waiting == null) return;
        for (Item w : waiting)
            add(set, w.rule, w.dot+1, w.origin, j)
                .links.add(new Link(w, -1, node));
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
    /** The number of Earley items, for statistics. */
    public int size() {
        int n = 0;
        for (EarleySet s : sets) n += s.order.size();
        return n;
    }
}
