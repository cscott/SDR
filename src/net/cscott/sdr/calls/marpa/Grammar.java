package net.cscott.sdr.calls.marpa;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A context-free grammar in BNF, with no empty rules, for the
 * {@link Recognizer}.  Each rule has an {@link Action} which builds its
 * value from its children's, and a {@linkplain Rule#priority priority},
 * which the {@link Forest} uses to rank ambiguous parses.
 * <p>
 * The grammar has no empty rules: {@link CallGrammar} expands optional
 * parts into separate rules, as Aycock and Horspool's "nihilist normal
 * form" does.  So no symbol is nullable.
 */
public final class Grammar {
    /** A terminal or nonterminal symbol. */
    public static final class Symbol {
        public final String name;
        public final boolean terminal;
        public final int id;
        final List<Rule> rules = new ArrayList<>();
        Symbol(String name, boolean terminal, int id) {
            this.name = name;
            this.terminal = terminal;
            this.id = id;
        }
        /** The rules with this symbol on their left-hand side. */
        public List<Rule> rules() { return Collections.unmodifiableList(rules); }
        @Override
        public String toString() {
            return terminal ? name : "<"+name+">";
        }
    }

    /** Builds a rule's value from its children's. */
    @FunctionalInterface
    public interface Action {
        /** {@code children} has one entry for each symbol on the rule's
         *  right-hand side: the child's value for a nonterminal, the
         *  token's value for a terminal. */
        Object apply(Object[] children);
    }

    /** A BNF rule. */
    public static final class Rule {
        public final int id;
        public final Symbol lhs;
        public final List<Symbol> rhs;
        public final Action action;
        /** The {@linkplain net.cscott.sdr.calls.grm.Rule#priority priority}
         *  of the call rule this rule came from, or 0. */
        public final int priority;
        /** Where the rule came from, for messages. */
        public final String source;
        Rule(int id, Symbol lhs, List<Symbol> rhs, Action action,
             int priority, String source) {
            assert !rhs.isEmpty() : "empty rule for "+lhs;
            this.id = id;
            this.lhs = lhs;
            this.rhs = List.copyOf(rhs);
            this.action = action;
            this.priority = priority;
            this.source = source;
        }
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();
            sb.append(lhs).append(" ::=");
            for (Symbol s : rhs) sb.append(' ').append(s);
            if (priority != 0) sb.append("  [priority ").append(priority).append(']');
            return sb.toString();
        }
    }

    private final Map<String,Symbol> nonterminals = new LinkedHashMap<>();
    private final Map<String,Symbol> terminals = new LinkedHashMap<>();
    private final List<Rule> rules = new ArrayList<>();
    private int nextSymbol = 0;
    private Symbol start;

    public Symbol nonterminal(String name) {
        return nonterminals.computeIfAbsent
            (name, n -> new Symbol(n, false, nextSymbol++));
    }
    public Symbol terminal(String name) {
        return terminals.computeIfAbsent
            (name, n -> new Symbol(n, true, nextSymbol++));
    }
    /** The terminal for {@code name}, or null if the grammar doesn't use
     *  that word. */
    public Symbol lookupTerminal(String name) {
        return terminals.get(name);
    }
    public Rule addRule(Symbol lhs, List<Symbol> rhs, Action action,
                        int priority, String source) {
        Rule r = new Rule(rules.size(), lhs, rhs, action, priority, source);
        rules.add(r);
        lhs.rules.add(r);
        return r;
    }
    /** Add a rule written as a string: {@code <name>} is a nonterminal,
     *  {@code INT} an integer, anything else a word. */
    public Rule rule(String lhs, String rhs, Action action, int priority) {
        List<Symbol> syms = new ArrayList<>();
        for (String w : rhs.trim().split("\\s+")) {
            if (w.startsWith("<") && w.endsWith(">"))
                syms.add(nonterminal(w.substring(1, w.length()-1)));
            else if (w.equals("INT"))
                syms.add(terminal(Token.INT));
            else
                syms.add(terminal(w));
        }
        return addRule(nonterminal(lhs), syms, action, priority,
                       lhs+" ::= "+rhs);
    }
    public void setStart(Symbol start) { this.start = start; }
    public Symbol start() { return start; }
    public List<Rule> rules() { return Collections.unmodifiableList(rules); }
    public int numSymbols() { return nextSymbol; }
}
