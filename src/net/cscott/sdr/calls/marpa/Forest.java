package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.marpa.Grammar.Rule;
import net.cscott.sdr.calls.marpa.Grammar.Slot;
import net.cscott.sdr.calls.marpa.Recognizer.Item;
import net.cscott.sdr.calls.marpa.Recognizer.Leo;
import net.cscott.sdr.calls.marpa.Recognizer.Link;
import net.cscott.sdr.calls.marpa.Recognizer.Node;

/**
 * The parses the {@link Recognizer} found, ranked by precedence.
 * <p>
 * The recognizer's nodes and links are a shared parse forest, in the
 * shape of Rascal's: a {@link Node} with more than one completed item, or
 * an item with more than one link, is an ambiguity.  This class walks the
 * forest bottom up, and keeps, for each node, its best {@code limit}
 * parses with different values.  So the number of parses it builds is
 * bounded, however ambiguous the input.
 * </p><p>
 * <b>Ranking.</b>  A parse costs one for each place where a rule has a
 * child its precedence doesn't allow; the cheapest parse comes first.  A
 * rule at level <i>p</i> allows, for a reference to {@code <anything>}:
 * </p><ul>
 * <li>at its left edge ({@code <c> and roll}): a child at level
 *  <i>p</i> or higher;</li>
 * <li>at its right edge ({@code tandem <c>}): a child at level <i>p</i>
 *  or higher, but not a suffix rule at level <i>p</i>, so that a suffix
 *  of the same level attaches outside: "tandem trade and individually
 *  roll" is {@code and individually roll(tandem(trade))};</li>
 * <li>in the middle ({@code <sel> <c> while the ...}): a child at level
 *  <i>p</i>+1 or higher.</li>
 * </ul><p>
 * This is the rule {@code BuildGrammars} compiles into the ANTLR grammar
 * (as {@code anything_p}, {@code anything_p_nosuffix} and
 * {@code anything_p_suffix}), stated as a ranking rather than a
 * restriction.
 * </p><p>
 * <b>Pruning.</b>  An item keeps its best {@code 4*limit} partial
 * parses (more than {@code limit}, because different partials can make
 * the same value).  Its predecessors' partials and its children's parses
 * are sorted by cost, so once the list is full, the search over them
 * stops at the first combination which costs more than the worst kept.
 * Ties keep the order in which they were found, so pruning doesn't
 * change which parses are kept.
 * </p><p>
 * <b>Leo chains.</b>  A link with a {@link Recognizer.Leo} item skips the
 * completed items of a right-recursive chain (see {@link Recognizer}).
 * The forest builds those items, and a node for each, when it reads the
 * link.
 * </p>
 */
public final class Forest {
    /** A parse of a node: its value, its cost, and the rule at its top. */
    public record Parse(int cost, Object value, Rule top) { }
    /** A parse of the first {@code dot} children of an item. */
    private record Partial(int cost, Cons children) { }
    private record Cons(Object head, Cons tail) { }

    /** A partial parse of a completed item, before its action is run. */
    private record Done(Item item, Partial partial) { }
    private static final Comparator<Done> DONE_BY_COST =
        Comparator.comparingInt(d -> d.partial().cost());

    public final Recognizer recognizer;
    private final int limit;
    private final Map<Node,List<Parse>> nodeMemo = new HashMap<>();
    private final Map<Item,List<Partial>> itemMemo = new IdentityHashMap<>();
    private final Set<Object> inProgress = new HashSet<>();
    /** Hash-consed values: equal values have equal keys. */
    private final Map<Object,Integer> keys = new IdentityHashMap<>();
    private final Map<List<Object>,Integer> keyTable = new HashMap<>();

    public Forest(Recognizer recognizer, int limit) {
        this.recognizer = recognizer;
        this.limit = limit;
    }

    /** The parses of the whole input, best first: at most {@code limit}
     *  of them, each with a different value. */
    public List<Parse> parses() {
        Node n = recognizer.parses();
        return n == null ? Collections.emptyList() : parses(n);
    }

    /** The parses of {@code node}, best first. */
    public List<Parse> parses(Node node) {
        List<Parse> result = nodeMemo.get(node);
        if (result != null) return result;
        if (!inProgress.add(node)) return Collections.emptyList(); // a cycle
        List<Done> all = new ArrayList<>();
        for (Item item : node.items)
            for (Partial p : partials(item))
                all.add(new Done(item, p));
        all.sort(DONE_BY_COST); // stable: ties stay in grammar order
        // Run the actions in order of cost, until there are enough values.
        Map<Integer,Parse> byValue = new LinkedHashMap<>();
        for (Done d : all) {
            Item item = d.item();
            Object[] children = new Object[item.rule.rhs.size()];
            int i = children.length;
            for (Cons c = d.partial().children(); c != null; c = c.tail())
                children[--i] = c.head();
            Object value = item.rule.action.apply(children);
            byValue.putIfAbsent(key(value), new Parse(d.partial().cost(),
                                                      value, item.rule));
            if (byValue.size() >= limit) break;
        }
        result = List.copyOf(byValue.values());
        inProgress.remove(node);
        nodeMemo.put(node, result);
        return result;
    }

    private List<Partial> partials(Item item) {
        List<Partial> result = itemMemo.get(item);
        if (result != null) return result;
        if (item.dot == 0) {
            result = List.of(new Partial(0, null));
            itemMemo.put(item, result);
            return result;
        }
        if (!inProgress.add(item)) return Collections.emptyList();
        Best best = new Best(limit * 4);
        int pos = item.dot - 1;
        for (Link link : item.links) {
            List<Partial> preds = partials(link.predecessor());
            if (link.node() == null) {
                Object v = recognizer.tokens.get(link.token()).value();
                for (Partial p : preds) {
                    if (best.worse(p.cost())) break;
                    best.add(new Partial(p.cost(), new Cons(v, p.children())));
                }
                continue;
            }
            List<Parse> kids = parses(link.leo() == null ? link.node()
                                      : leoNode(link.node(), link.leo()));
            if (kids.isEmpty()) continue;
            for (Partial p : preds) {
                if (best.worse(p.cost() + kids.get(0).cost())) break;
                for (Parse k : kids) {
                    int cost = p.cost() + k.cost();
                    if (best.worse(cost)) break;
                    cost += violation(item.rule, pos, k.top());
                    if (best.full() && cost >= best.worst()) continue;
                    best.add(new Partial(cost, new Cons(k.value(),
                                                        p.children())));
                }
            }
        }
        result = List.copyOf(best.list);
        inProgress.remove(item);
        itemMemo.put(item, result);
        return result;
    }

    /** The key of {@code v}, which is equal for equal values: from an
     *  {@link Expr}'s atom and its arguments' keys, or a list's elements'
     *  keys.  Values share their children, so each key costs no more than
     *  the value's own fields. */
    private int key(Object v) {
        if (v == null) return 0;
        Integer k = keys.get(v);
        if (k != null) return k;
        List<Object> sig = new ArrayList<>();
        if (v instanceof Expr e) {
            sig.add(e.atom);
            for (Expr a : e.args) sig.add(key(a));
        } else if (v instanceof List<?> l) {
            sig.add(List.class);
            for (Object o : l) sig.add(key(o));
        } else {
            sig.add(v.getClass());
            sig.add(v.toString());
        }
        k = keyTable.computeIfAbsent(sig, x -> keyTable.size() + 1);
        keys.put(v, k);
        return k;
    }

    /** The best partials found so far, in order of cost, and of discovery
     *  among equal costs. */
    private static final class Best {
        final int size;
        final List<Partial> list = new ArrayList<>();
        Best(int size) { this.size = size; }
        boolean full() { return list.size() >= size; }
        int worst() { return list.get(list.size()-1).cost(); }
        /** True if nothing costing {@code cost} or more can be kept. */
        boolean worse(int cost) { return full() && cost > worst(); }
        void add(Partial p) {
            if (full() && p.cost() >= worst()) return;
            // after the last partial which costs no more than p
            int lo = 0, hi = list.size();
            while (lo < hi) {
                int mid = (lo + hi) >>> 1;
                if (list.get(mid).cost() <= p.cost()) lo = mid + 1;
                else hi = mid;
            }
            list.add(lo, p);
            if (list.size() > size) list.remove(list.size()-1);
        }
    }

    /** The node for the symbol a Leo link skips to, built up the chain
     *  {@code leo} from {@code bottom}: one completed item and node for
     *  each link of the chain below its top. */
    private static Node leoNode(Node bottom, Leo leo) {
        Node n = bottom;
        for (Leo l = leo; l.next != null; l = l.next) {
            Item done = new Item(l.penult.rule, l.penult.dot+1,
                                 l.penult.origin, bottom.end);
            done.links.add(new Link(l.penult, -1, n, null));
            n = new Node(l.penult.rule.lhs, l.penult.origin, bottom.end);
            n.items.add(done);
        }
        return n;
    }

    /** The cost of {@code child} as child {@code pos} of {@code parent}:
     *  1 if precedence doesn't allow it there, else 0. */
    int violation(Rule parent, int pos, Rule child) {
        Slot slot = parent.slots.get(pos);
        if (slot == Slot.NONE) return 0;
        String anything = recognizer.grammar.anything;
        if (!child.lhs.name.equals(anything)) return 0;
        int p = parent.level, q = child.level;
        int need = (slot == Slot.MIDDLE) ? p + 1 : p;
        if (q < need) return 1;
        if (q == p && child.suffix && slot != Slot.MIDDLE &&
            !parent.suffix && parent.lhs.name.equals(anything))
            return 1;
        return 0;
    }
}
