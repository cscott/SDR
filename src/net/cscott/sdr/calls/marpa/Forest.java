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

import net.cscott.sdr.calls.marpa.Grammar.Rule;
import net.cscott.sdr.calls.marpa.Grammar.Slot;
import net.cscott.sdr.calls.marpa.Recognizer.Item;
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
 * </p>
 */
public final class Forest {
    /** A parse of a node: its value, its cost, and the rule at its top. */
    public record Parse(int cost, Object value, Rule top) {
        String key() { return String.valueOf(value); }
    }
    /** A parse of the first {@code dot} children of an item. */
    private record Partial(int cost, Cons children) { }
    private record Cons(Object head, Cons tail) { }

    private static final Comparator<Parse> BY_COST =
        Comparator.comparingInt(Parse::cost);
    private static final Comparator<Partial> PARTIAL_BY_COST =
        Comparator.comparingInt(Partial::cost);

    public final Recognizer recognizer;
    private final int limit;
    private final Map<Node,List<Parse>> nodeMemo = new HashMap<>();
    private final Map<Item,List<Partial>> itemMemo = new IdentityHashMap<>();
    private final Set<Object> inProgress = new HashSet<>();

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
        Map<String,Parse> byValue = new LinkedHashMap<>();
        List<Parse> all = new ArrayList<>();
        for (Item item : node.items) {
            for (Partial p : partials(item)) {
                Object[] children = new Object[item.rule.rhs.size()];
                int i = children.length;
                for (Cons c = p.children(); c != null; c = c.tail())
                    children[--i] = c.head();
                all.add(new Parse(p.cost(),
                                  item.rule.action.apply(children),
                                  item.rule));
            }
        }
        all.sort(BY_COST); // stable: ties stay in grammar order
        for (Parse p : all) {
            byValue.putIfAbsent(p.key(), p);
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
        List<Partial> all = new ArrayList<>();
        int pos = item.dot - 1;
        for (Link link : item.links) {
            List<Partial> preds = partials(link.predecessor());
            if (link.node() == null) {
                Object v = recognizer.tokens.get(link.token()).value();
                for (Partial p : preds)
                    all.add(new Partial(p.cost(), new Cons(v, p.children())));
            } else {
                List<Parse> kids = parses(link.node());
                for (Partial p : preds)
                    for (Parse k : kids)
                        all.add(new Partial
                            (p.cost() + k.cost() +
                             violation(item.rule, pos, k.top()),
                             new Cons(k.value(), p.children())));
            }
        }
        all.sort(PARTIAL_BY_COST);
        if (all.size() > limit * 4) all = all.subList(0, limit * 4);
        result = List.copyOf(all);
        inProgress.remove(item);
        itemMemo.put(item, result);
        return result;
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
