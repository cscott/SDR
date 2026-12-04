package net.cscott.sdr.calls.grm;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.grm.Grm.Alt;
import net.cscott.sdr.calls.grm.Grm.Concat;
import net.cscott.sdr.calls.grm.Grm.Mult;
import net.cscott.sdr.calls.grm.Grm.Nonterminal;
import net.cscott.sdr.calls.grm.Grm.Terminal;
import net.cscott.sdr.util.LL;
import net.cscott.sdr.util.Tools;

/**
 * Uses {@link Grm#grammar(Program)} to compute possible completions for a
 * partially-input call.
 * <p>
 * We are careful about expanding "+" and "*" to avoid generating an
 * infinite list of options.  We only expand once past the end of the
 * given input.
 *
 * @doc.test Get completions for partial phrases, based on the grammar:
 *  js> importPackage(net.cscott.sdr.calls);
 *  js> function c(txt) {
 *    >   for (let s of CompletionEngine.complete(Program.PLUS, txt, 100)) {
 *    >     print(s);
 *    >   }
 *    > }
 *  js> c("sq");
 *  square thru
 *  square thru and roll
 *  square thru and spread
 *  square thru and sweep <fraction>
 *  square thru and <anything>
 *  square thru <number>
 *  square thru <number> and roll
 *  square thru <number> and spread
 *  square thru <number> and sweep <fraction>
 *  square thru <number> and <anything>
 *  square thru <number> hands
 *  square thru <number> hands and roll
 *  square thru <number> hands and spread
 *  square thru <number> hands and sweep <fraction>
 *  square thru <number> hands and <anything>
 *  square thru <number> hands around
 *  square thru <number> hands around and roll
 *  square thru <number> hands around and spread
 *  square thru <number> hands around and sweep <fraction>
 *  square thru <number> hands around and <anything>
 *  square thru <number> hands around <times>
 *  square thru <number> hands round
 *  square thru <number> hands round and roll
 *  square thru <number> hands round and spread
 *  square thru <number> hands round and sweep <fraction>
 *  square thru <number> hands round and <anything>
 *  square thru <number> hands round <times>
 *  square thru <number> hands <times>
 *  square thru <number> <times>
 *  square thru <times>
 *  square your set
 *  square your set and roll
 *  square your set and spread
 *  square your set and sweep <fraction>
 *  square your set and <anything>
 *  square your set <times>
 *  js> c("square thru 1 1/2 h");
 *  square thru 1 1/2 hands
 *  square thru 1 1/2 hands and roll
 *  square thru 1 1/2 hands and spread
 *  square thru 1 1/2 hands and sweep <fraction>
 *  square thru 1 1/2 hands and <anything>
 *  square thru 1 1/2 hands around
 *  square thru 1 1/2 hands around and roll
 *  square thru 1 1/2 hands around and spread
 *  square thru 1 1/2 hands around and sweep <fraction>
 *  square thru 1 1/2 hands around and <anything>
 *  square thru 1 1/2 hands around <times>
 *  square thru 1 1/2 hands round
 *  square thru 1 1/2 hands round and roll
 *  square thru 1 1/2 hands round and spread
 *  square thru 1 1/2 hands round and sweep <fraction>
 *  square thru 1 1/2 hands round and <anything>
 *  square thru 1 1/2 hands round <times>
 *  square thru 1 1/2 hands <times>
 *  js> c("tr");
 *  track <number>
 *  track <number> and roll
 *  track <number> and spread
 *  track <number> and sweep <fraction>
 *  track <number> and <anything>
 *  track <number> <times>
 *  trade
 *  trade and roll
 *  trade and spread
 *  trade and sweep <fraction>
 *  trade and <anything>
 *  trade by
 *  trade by and roll
 *  trade by and spread
 *  trade by and sweep <fraction>
 *  trade by and <anything>
 *  trade by the left
 *  trade by the left and roll
 *  trade by the left and spread
 *  trade by the left and sweep <fraction>
 *  trade by the left and <anything>
 *  trade by the left <times>
 *  trade by the right
 *  trade by the right and roll
 *  trade by the right and spread
 *  trade by the right and sweep <fraction>
 *  trade by the right and <anything>
 *  trade by the right <times>
 *  trade by <times>
 *  trade the wave
 *  trade the wave and roll
 *  trade the wave and spread
 *  trade the wave and sweep <fraction>
 *  trade the wave and <anything>
 *  trade the wave <times>
 *  trade <times>
 *  triple trade
 *  triple trade and roll
 *  triple trade and spread
 *  triple trade and sweep <fraction>
 *  triple trade and <anything>
 *  triple trade <times>
 *  js> c("trade")
 *  trade
 *  trade and roll
 *  trade and spread
 *  trade and sweep <fraction>
 *  trade and <anything>
 *  trade by
 *  trade by and roll
 *  trade by and spread
 *  trade by and sweep <fraction>
 *  trade by and <anything>
 *  trade by the left
 *  trade by the left and roll
 *  trade by the left and spread
 *  trade by the left and sweep <fraction>
 *  trade by the left and <anything>
 *  trade by the left <times>
 *  trade by the right
 *  trade by the right and roll
 *  trade by the right and spread
 *  trade by the right and sweep <fraction>
 *  trade by the right and <anything>
 *  trade by the right <times>
 *  trade by <times>
 *  trade the wave
 *  trade the wave and roll
 *  trade the wave and spread
 *  trade the wave and sweep <fraction>
 *  trade the wave and <anything>
 *  trade the wave <times>
 *  trade <times>
 *  js> c("trade a");
 *  trade and all <anything>
 *  trade and all <anything> <times>
 *  trade and all <anything> and <anything>
 *  trade and all <anything> and roll
 *  trade and all <anything> and spread
 *  trade and all <anything> and sweep <fraction>
 *  trade and all <anything> <times> <times>
 *  trade and all <anything> <times> and <anything>
 *  trade and all <anything> <times> and roll
 *  trade and all <anything> <times> and spread
 *  trade and all <anything> <times> and sweep <fraction>
 *  trade and all <anything> and <anything> <times>
 *  trade and all <anything> and <anything> and <anything>
 *  trade and all <anything> and <anything> and roll
 *  trade and all <anything> and <anything> and spread
 *  trade and all <anything> and <anything> and sweep <fraction>
 *  trade and all <anything> and roll <times>
 *  trade and all <anything> and roll and <anything>
 *  trade and all <anything> and roll and roll
 *  trade and all <anything> and roll and spread
 *  trade and all <anything> and roll and sweep <fraction>
 *  trade and all <anything> and spread <times>
 *  trade and all <anything> and spread and <anything>
 *  trade and all <anything> and spread and roll
 *  trade and all <anything> and spread and spread
 *  trade and all <anything> and spread and sweep <fraction>
 *  trade and all <anything> and sweep <fraction> <times>
 *  trade and all <anything> and sweep <fraction> and <anything>
 *  trade and all <anything> and sweep <fraction> and roll
 *  trade and all <anything> and sweep <fraction> and spread
 *  trade and all <anything> and sweep <fraction> and sweep <fraction>
 *  trade and all <anything> while the <anyone> <anything>
 *  trade and all <anything> while the <anyone> <anything> <times>
 *  trade and all <anything> while the <anyone> <anything> and <anything>
 *  trade and all <anything> while the <anyone> <anything> and roll
 *  trade and all <anything> while the <anyone> <anything> and spread
 *  trade and all <anything> while the <anyone> <anything> and sweep <fraction>
 *  trade and all <anything> while the <anyone> <anything> <times> <times>
 *  trade and all <anything> while the <anyone> <anything> <times> and <anything>
 *  trade and all <anything> while the <anyone> <anything> <times> and roll
 *  trade and all <anything> while the <anyone> <anything> <times> and spread
 *  trade and all <anything> while the <anyone> <anything> <times> and sweep <fraction>
 *  trade and all <anything> while the <anyone> <anything> and <anything> <times>
 *  trade and all <anything> while the <anyone> <anything> and <anything> and <anything>
 *  trade and all <anything> while the <anyone> <anything> and <anything> and roll
 *  trade and all <anything> while the <anyone> <anything> and <anything> and spread
 *  trade and all <anything> while the <anyone> <anything> and <anything> and sweep <fraction>
 *  trade and all <anything> while the <anyone> <anything> and roll <times>
 *  trade and all <anything> while the <anyone> <anything> and roll and <anything>
 *  trade and all <anything> while the <anyone> <anything> and roll and roll
 *  trade and all <anything> while the <anyone> <anything> and roll and spread
 *  trade and all <anything> while the <anyone> <anything> and roll and sweep <fraction>
 *  trade and all <anything> while the <anyone> <anything> and spread <times>
 *  trade and all <anything> while the <anyone> <anything> and spread and <anything>
 *  trade and all <anything> while the <anyone> <anything> and spread and roll
 *  trade and all <anything> while the <anyone> <anything> and spread and spread
 *  trade and all <anything> while the <anyone> <anything> and spread and sweep <fraction>
 *  trade and all <anything> while the <anyone> <anything> and sweep <fraction> <times>
 *  trade and all <anything> while the <anyone> <anything> and sweep <fraction> and <anything>
 *  trade and all <anything> while the <anyone> <anything> and sweep <fraction> and roll
 *  trade and all <anything> while the <anyone> <anything> and sweep <fraction> and spread
 *  trade and all <anything> while the <anyone> <anything> and sweep <fraction> and sweep <fraction>
 *  trade and all <anything> while the others <anything>
 *  trade and all <anything> while the others <anything> <times>
 *  trade and all <anything> while the others <anything> and <anything>
 *  trade and all <anything> while the others <anything> and roll
 *  trade and all <anything> while the others <anything> and spread
 *  trade and all <anything> while the others <anything> and sweep <fraction>
 *  trade and all <anything> while the others <anything> <times> <times>
 *  trade and all <anything> while the others <anything> <times> and <anything>
 *  trade and all <anything> while the others <anything> <times> and roll
 *  trade and all <anything> while the others <anything> <times> and spread
 *  trade and all <anything> while the others <anything> <times> and sweep <fraction>
 *  trade and all <anything> while the others <anything> and <anything> <times>
 *  trade and all <anything> while the others <anything> and <anything> and <anything>
 *  trade and all <anything> while the others <anything> and <anything> and roll
 *  trade and all <anything> while the others <anything> and <anything> and spread
 *  trade and all <anything> while the others <anything> and <anything> and sweep <fraction>
 *  trade and all <anything> while the others <anything> and roll <times>
 *  trade and all <anything> while the others <anything> and roll and <anything>
 *  trade and all <anything> while the others <anything> and roll and roll
 *  trade and all <anything> while the others <anything> and roll and spread
 *  trade and all <anything> while the others <anything> and roll and sweep <fraction>
 *  trade and all <anything> while the others <anything> and spread <times>
 *  trade and all <anything> while the others <anything> and spread and <anything>
 *  trade and all <anything> while the others <anything> and spread and roll
 *  trade and all <anything> while the others <anything> and spread and spread
 *  trade and all <anything> while the others <anything> and spread and sweep <fraction>
 *  trade and all <anything> while the others <anything> and sweep <fraction> <times>
 *  trade and all <anything> while the others <anything> and sweep <fraction> and <anything>
 *  trade and all <anything> while the others <anything> and sweep <fraction> and roll
 *  trade and all <anything> while the others <anything> and sweep <fraction> and spread
 *  trade and all <anything> while the others <anything> and sweep <fraction> and sweep <fraction>
 *  trade and every body <anything>
 *  trade and every body <anything> <times>
 *  trade and every body <anything> and <anything>
 *  trade and every body <anything> and roll
 *  trade and every body <anything> and spread
 *  trade and every body <anything> and sweep <fraction>
 *  trade and every body <anything> <times> <times>
 *  js> c("trade and roll");
 *  trade and roll
 *  trade and roll and roll
 *  trade and roll and roll and roll
 *  trade and roll and roll and spread
 *  trade and roll and roll and sweep <fraction>
 *  trade and roll and roll and <anything>
 *  trade and roll and roll <times>
 *  trade and roll and spread
 *  trade and roll and spread and roll
 *  trade and roll and spread and spread
 *  trade and roll and spread and sweep <fraction>
 *  trade and roll and spread and <anything>
 *  trade and roll and spread <times>
 *  trade and roll and sweep <fraction>
 *  trade and roll and sweep <fraction> and roll
 *  trade and roll and sweep <fraction> and spread
 *  trade and roll and sweep <fraction> and sweep <fraction>
 *  trade and roll and sweep <fraction> and <anything>
 *  trade and roll and sweep <fraction> <times>
 *  trade and roll and <anything>
 *  trade and roll and <anything> and roll
 *  trade and roll and <anything> and spread
 *  trade and roll and <anything> and sweep <fraction>
 *  trade and roll and <anything> and <anything>
 *  trade and roll and <anything> <times>
 *  trade and roll away
 *  trade and roll away and roll
 *  trade and roll away and roll and roll
 *  trade and roll away and roll and spread
 *  trade and roll away and roll and sweep <fraction>
 *  trade and roll away and roll and <anything>
 *  trade and roll away and roll <times>
 *  trade and roll away and spread
 *  trade and roll away and spread and roll
 *  trade and roll away and spread and spread
 *  trade and roll away and spread and sweep <fraction>
 *  trade and roll away and spread and <anything>
 *  trade and roll away and spread <times>
 *  trade and roll away and sweep <fraction>
 *  trade and roll away and sweep <fraction> and roll
 *  trade and roll away and sweep <fraction> and spread
 *  trade and roll away and sweep <fraction> and sweep <fraction>
 *  trade and roll away and sweep <fraction> and <anything>
 *  trade and roll away and sweep <fraction> <times>
 *  trade and roll away and <anything>
 *  trade and roll away and <anything> and roll
 *  trade and roll away and <anything> and spread
 *  trade and roll away and <anything> and sweep <fraction>
 *  trade and roll away and <anything> and <anything>
 *  trade and roll away and <anything> <times>
 *  trade and roll away <times>
 *  trade and roll away <times> and roll
 *  trade and roll away <times> and spread
 *  trade and roll away <times> and sweep <fraction>
 *  trade and roll away <times> and <anything>
 *  trade and roll away <times> <times>
 *  trade and roll <times>
 *  trade and roll <times> and roll
 *  trade and roll <times> and spread
 *  trade and roll <times> and sweep <fraction>
 *  trade and roll <times> and <anything>
 *  trade and roll <times> <times>
 *  js> c("trade and roll a");
 *  trade and roll away
 *  trade and roll away <times>
 *  trade and roll away and <anything>
 *  trade and roll away and roll
 *  trade and roll away and spread
 *  trade and roll away and sweep <fraction>
 *  trade and roll away <times> <times>
 *  trade and roll away <times> and <anything>
 *  trade and roll away <times> and roll
 *  trade and roll away <times> and spread
 *  trade and roll away <times> and sweep <fraction>
 *  trade and roll away and <anything> <times>
 *  trade and roll away and <anything> and <anything>
 *  trade and roll away and <anything> and roll
 *  trade and roll away and <anything> and spread
 *  trade and roll away and <anything> and sweep <fraction>
 *  trade and roll away and roll <times>
 *  trade and roll away and roll and <anything>
 *  trade and roll away and roll and roll
 *  trade and roll away and roll and spread
 *  trade and roll away and roll and sweep <fraction>
 *  trade and roll away and spread <times>
 *  trade and roll away and spread and <anything>
 *  trade and roll away and spread and roll
 *  trade and roll away and spread and spread
 *  trade and roll away and spread and sweep <fraction>
 *  trade and roll away and sweep <fraction> <times>
 *  trade and roll away and sweep <fraction> and <anything>
 *  trade and roll away and sweep <fraction> and roll
 *  trade and roll away and sweep <fraction> and spread
 *  trade and roll away and sweep <fraction> and sweep <fraction>
 *  trade and roll and all <anything>
 *  trade and roll and all <anything> <times>
 *  trade and roll and all <anything> and <anything>
 *  trade and roll and all <anything> and roll
 *  trade and roll and all <anything> and spread
 *  trade and roll and all <anything> and sweep <fraction>
 *  trade and roll and all <anything> <times> <times>
 *  trade and roll and all <anything> <times> and <anything>
 *  trade and roll and all <anything> <times> and roll
 *  trade and roll and all <anything> <times> and spread
 *  trade and roll and all <anything> <times> and sweep <fraction>
 *  trade and roll and all <anything> and <anything> <times>
 *  trade and roll and all <anything> and <anything> and <anything>
 *  trade and roll and all <anything> and <anything> and roll
 *  trade and roll and all <anything> and <anything> and spread
 *  trade and roll and all <anything> and <anything> and sweep <fraction>
 *  trade and roll and all <anything> and roll <times>
 *  trade and roll and all <anything> and roll and <anything>
 *  trade and roll and all <anything> and roll and roll
 *  trade and roll and all <anything> and roll and spread
 *  trade and roll and all <anything> and roll and sweep <fraction>
 *  trade and roll and all <anything> and spread <times>
 *  trade and roll and all <anything> and spread and <anything>
 *  trade and roll and all <anything> and spread and roll
 *  trade and roll and all <anything> and spread and spread
 *  trade and roll and all <anything> and spread and sweep <fraction>
 *  trade and roll and all <anything> and sweep <fraction> <times>
 *  trade and roll and all <anything> and sweep <fraction> and <anything>
 *  trade and roll and all <anything> and sweep <fraction> and roll
 *  trade and roll and all <anything> and sweep <fraction> and spread
 *  trade and roll and all <anything> and sweep <fraction> and sweep <fraction>
 *  trade and roll and all <anything> while the <anyone> <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> <times>
 *  trade and roll and all <anything> while the <anyone> <anything> and <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> and roll
 *  trade and roll and all <anything> while the <anyone> <anything> and spread
 *  trade and roll and all <anything> while the <anyone> <anything> and sweep <fraction>
 *  trade and roll and all <anything> while the <anyone> <anything> <times> <times>
 *  trade and roll and all <anything> while the <anyone> <anything> <times> and <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> <times> and roll
 *  trade and roll and all <anything> while the <anyone> <anything> <times> and spread
 *  trade and roll and all <anything> while the <anyone> <anything> <times> and sweep <fraction>
 *  trade and roll and all <anything> while the <anyone> <anything> and <anything> <times>
 *  trade and roll and all <anything> while the <anyone> <anything> and <anything> and <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> and <anything> and roll
 *  trade and roll and all <anything> while the <anyone> <anything> and <anything> and spread
 *  trade and roll and all <anything> while the <anyone> <anything> and <anything> and sweep <fraction>
 *  trade and roll and all <anything> while the <anyone> <anything> and roll <times>
 *  trade and roll and all <anything> while the <anyone> <anything> and roll and <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> and roll and roll
 *  trade and roll and all <anything> while the <anyone> <anything> and roll and spread
 *  trade and roll and all <anything> while the <anyone> <anything> and roll and sweep <fraction>
 *  trade and roll and all <anything> while the <anyone> <anything> and spread <times>
 *  trade and roll and all <anything> while the <anyone> <anything> and spread and <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> and spread and roll
 *  trade and roll and all <anything> while the <anyone> <anything> and spread and spread
 *  trade and roll and all <anything> while the <anyone> <anything> and spread and sweep <fraction>
 *  trade and roll and all <anything> while the <anyone> <anything> and sweep <fraction> <times>
 *  trade and roll and all <anything> while the <anyone> <anything> and sweep <fraction> and <anything>
 *  trade and roll and all <anything> while the <anyone> <anything> and sweep <fraction> and roll
 *  trade and roll and all <anything> while the <anyone> <anything> and sweep <fraction> and spread
 *  trade and roll and all <anything> while the <anyone> <anything> and sweep <fraction> and sweep <fraction>
 *  trade and roll and all <anything> while the others <anything>
 *  trade and roll and all <anything> while the others <anything> <times>
 *  trade and roll and all <anything> while the others <anything> and <anything>
 *  trade and roll and all <anything> while the others <anything> and roll
 *  trade and roll and all <anything> while the others <anything> and spread
 *  trade and roll and all <anything> while the others <anything> and sweep <fraction>
 *  trade and roll and all <anything> while the others <anything> <times> <times>
 *  js> c("scoot back once a");
 *  scoot back once and a half
 *  scoot back once and a half and roll
 *  scoot back once and a half and spread
 *  scoot back once and a half and sweep <fraction>
 *  scoot back once and a half and <anything>
 *  scoot back once and a half <times>
 *  scoot back once and a quarter
 *  scoot back once and a quarter and roll
 *  scoot back once and a quarter and spread
 *  scoot back once and a quarter and sweep <fraction>
 *  scoot back once and a quarter and <anything>
 *  scoot back once and a quarter <times>
 *  scoot back once and a third
 *  scoot back once and a third and roll
 *  scoot back once and a third and spread
 *  scoot back once and a third and sweep <fraction>
 *  scoot back once and a third and <anything>
 *  scoot back once and a third <times>
 *  scoot back once and one half
 *  scoot back once and one half and roll
 *  scoot back once and one half and spread
 *  scoot back once and one half and sweep <fraction>
 *  scoot back once and one half and <anything>
 *  scoot back once and one half <times>
 *  scoot back once and one quarter
 *  scoot back once and one quarter and roll
 *  scoot back once and one quarter and spread
 *  scoot back once and one quarter and sweep <fraction>
 *  scoot back once and one quarter and <anything>
 *  scoot back once and one quarter <times>
 *  scoot back once and one third
 *  scoot back once and one third and roll
 *  scoot back once and one third and spread
 *  scoot back once and one third and sweep <fraction>
 *  scoot back once and one third and <anything>
 *  scoot back once and one third <times>
 *  scoot back once and three quarters
 *  scoot back once and three quarters and roll
 *  scoot back once and three quarters and spread
 *  scoot back once and three quarters and sweep <fraction>
 *  scoot back once and three quarters and <anything>
 *  scoot back once and three quarters <times>
 *  scoot back once and two quarters
 *  scoot back once and two quarters and roll
 *  scoot back once and two quarters and spread
 *  scoot back once and two quarters and sweep <fraction>
 *  scoot back once and two quarters and <anything>
 *  scoot back once and two quarters <times>
 *  scoot back once and two thirds
 *  scoot back once and two thirds and roll
 *  scoot back once and two thirds and spread
 *  scoot back once and two thirds and sweep <fraction>
 *  scoot back once and two thirds and <anything>
 *  scoot back once and two thirds <times>
 */
@Doctests
public class CompletionEngine {
    /**
     * Return an iterator over the possible completions for the input string
     * at the given dance program.
     */
    public static Iterator<String> complete(Program program, String input) {
        return new CompletionIterator(program, input.replace('-',' '));
    }
    /** Return a size-limited list of possible completions for the input string
     * at the given dance program. */
    public static List<String> complete(Program program, String input,
                                        int limit) {
        Iterator<String> it = complete(program, input);
        List<String> result = new ArrayList<>(limit);
        for (int i=0; i<limit && it.hasNext(); i++)
            result.add(it.next());
        if (!it.hasNext())
            // sort, putting non-terminals last
            result.sort(Comparator.comparing(s -> s.replace('<', '~')));
        return result;
    }
    static class CompletionIterator implements Iterator<String>{
        final Program program;
        final List<Token> input;
        List<Integer> lastState;
        /** The completions returned so far: the grammar is ambiguous, so
         *  ("trade and all <anything> and roll") one can come twice. */
        final Set<String> seen = new HashSet<>();
        String next;
        boolean needNext, hasNext;
        public CompletionIterator(Program program, String partial) {
            this.program = program;
            this.input = CompletionTokenizer.tokenize(partial);
            this.lastState = Collections.emptyList();
            this.needNext = true;
        }
        /** This method does the real work, invoking a CompleteVisitor on the
         *  nextState from last time. */
        @Override
        public boolean hasNext() {
            while (needNext) {
                CompleteVisitor cv = new CompleteVisitor
                    (Grm.grammar(program), new CompleteState
                        (LL.create(input), LL.create(lastState),
                         LL.<Integer>NULL(), LL.<String>NULL(), false));
                Grm g = cv.rules.get("start");
                this.hasNext = g.accept(cv);
                StringBuilder sb = new StringBuilder();
                for (Iterator<String> it=cv.cs.completion.reverse().iterator();
                     it.hasNext(); ) {
                    sb.append(it.next());
                    if (it.hasNext()) sb.append(' ');
                }
                this.next = sb.toString();
                this.lastState = cv.cs.nextState.toList();
                this.needNext = this.hasNext && !seen.add(this.next);
            }
            return this.hasNext;
        }
        /** This just returns the results of the call to {@link #hasNext()}. */
        @Override
        public String next() {
            if (this.needNext) hasNext();
            this.needNext = true;
            return this.next;
        }
    }

    /** Types of tokens we'll lex from the partial input string. */
    static class Token {
        enum TokenType {
            FRAGMENT, STRING, FRACTION;
        }
        final String text;
        final TokenType type;
        Token(String text, TokenType type) { this.text=text; this.type=type; }
        boolean matches(String literal) {
            return switch(type) {
            case STRING -> literal.equalsIgnoreCase(text);
            case FRAGMENT ->
                literal.toLowerCase().startsWith(text.toLowerCase());
            case FRACTION -> false;
            };
        }
        public String toString() {
            return "<"+this.text+","+this.type+">";
        }
    }

    /** Tracks the state of the grammar match. */
    private static class CompleteState implements Cloneable {
        LL<Token> partialInput;
        LL<Integer> lastState;
        LL<Integer> nextState;
        LL<String> completion;
        boolean matchedTerminal;
        CompleteState(LL<Token> partialInput,
                      LL<Integer> lastState, LL<Integer> nextState,
                      LL<String> completion, boolean matchedTerminal) {
            this.partialInput = partialInput;
            this.lastState = lastState;
            this.nextState = nextState;
            this.completion = completion;
            this.matchedTerminal = matchedTerminal;
        }
        public CompleteState clone() {
            return new CompleteState(partialInput, lastState, nextState,
                                     completion, matchedTerminal);
        }
        void popInput() {
            if (!partialInput.isEmpty())
                partialInput = partialInput.pop();
        }
        int popState() {
            if (lastState.isEmpty()) return 0;
            int v = lastState.head;
            lastState = lastState.pop();
            // increment the state by one if this is the last state, that
            // ensures that our invocation returns the 'next' completion, not
            // the same completion as last time.
            return (lastState.isEmpty()) ? (v+1) : v;
        }
        void pushState(int v) {
            this.nextState = this.nextState.push(v);
        }
        void pushCompletion(String s) {
            this.completion = this.completion.push(s);
        }
    }
    /** Attempt to match the partial input against the call grammar. */
    static final class CompleteVisitor extends GrmVisitor<Boolean> {
        final Map<String,Grm> rules;
        CompleteState cs;
        CompleteVisitor(Map<String,Grm> rules, CompleteState cs) {
            this.rules = rules;
            this.cs = cs;
        }

        @Override
        public Boolean visit(Alt alt) {
            // try choices in order
            int i=cs.popState();
            CompleteState saved = this.cs.clone();
            saved.lastState = LL.NULL(); // if we fail, don't try to use the
                                         // rest of the saved state.
            for ( ; i<alt.alternates.size(); i++) {
                Grm g = alt.alternates.get(i);
                if (g.accept(this)) {
                    cs.pushState(i); // record where we were
                    return true; // got one!
                }
                this.cs = saved.clone();
            }
            // none matched.
            return false;
        }
        @Override
        public Boolean visit(Concat concat) {
            CompleteState saved = this.cs.clone();
            List<Integer> n = new ArrayList<>();
            assert this.cs.nextState.isEmpty();
            // no choices here, either we match or we don't.
            AGAIN: while (true) {
                for (Grm g : concat.sequence) {
                    if (g.accept(this)) {
                        // add nextState to n; clear n for next g
                        transferNextTo(n);
                    } else {
                        this.cs = saved.clone();
                        this.cs.lastState = LL.create(n);
                        n.clear();
                        if (!this.cs.lastState.isEmpty())
                            // retry a different alternative
                            continue AGAIN;
                        // no chance this will work
                        return false;
                    }
                }
                // well, i guess this worked!
                this.cs.nextState = LL.create(n);
                return true;
            }
        }
        @Override
        public Boolean visit(Mult mult) {
            // desugar '+' into Concat(x, Mult(x, STAR))
            if (mult.type == Mult.Type.PLUS)
                return new Concat(Tools.l
                        (mult.operand, new Mult(mult.operand, Mult.Type.STAR)))
                        .accept(this);
            // desugar '?' into Alt(<NULL>, x)
            // also, make * into ? if partialInput.isEmpty()
            if (mult.type == Mult.Type.QUESTION || cs.partialInput.isEmpty())
                return new Alt(Tools.l(new Nonterminal("<NULL>", -1),
                                       mult.operand)).accept(this);
            // otherwise, '*' desugars to Alt(<NULL>, Mult(x, PLUS))
            return new Alt(Tools.l(new Nonterminal("<NULL>", -1),
                                   new Mult(mult.operand, Mult.Type.PLUS)))
                        .accept(this);
        }
        @Override
        public Boolean visit(Nonterminal nonterm) {
            // for <NUMBER> look also for <digit> (<digit> / <digit>)?
            // note that we don't try to match <number> or <fraction> or
            // <digit_greater_than_two> here; <NUMBER> is the only thing
            // which can match a TokenType.FRACTION
            if ((!cs.partialInput.isEmpty()) &&
                cs.partialInput.head.type==Token.TokenType.FRACTION &&
                nonterm.ruleName.equals("NUMBER")) {
                matchterm(cs.partialInput.head.text);
                return true;
            }
            // special match for <digit>, <EOF> (others?)
            // these are 'pseudo-terminals'
            if (nonterm.ruleName.equals("EOF"))
                // <EOF> matches iff we've grabbed all the partial input.
                return cs.partialInput.isEmpty();
            if (nonterm.ruleName.equals("VOID"))
                return false; // trivial match
            if (nonterm.ruleName.equals("<NULL>"))
                return true; // trivial match
            if (nonterm.ruleName.equals("NUMBER"))
                // we would have matched it against FRACTION token above.
                return false;
            // if "no terminals past partialInput yet" then we'll grab the
            // nt from the GrmDB and recurse; otherwise we'll return
            // "<"+nonterm.prettyname+">" in the completion string & true.
            // prettyName==null means "never show this nonterminal to the user
            // in a completion"
            boolean expandNT = true;
            // don't expand non terminal if we can make progress without it
            if (cs.matchedTerminal) expandNT = false;
            // don't expand non terminal if it's a number
            if (cs.partialInput.isEmpty()) {
                if (nonterm.ruleName.equals("number") ||
                    nonterm.ruleName.equals("times") ||
                    nonterm.ruleName.equals("digit_greater_than_two"))
                    expandNT = false;
            }
            // always expand non terminal if the pretty name is null
            if (nonterm.prettyName==null) expandNT = true;
            // okay, what's the verdict?
            if (!expandNT) {
                cs.pushCompletion("<"+nonterm.prettyName+">");
                return true;
            }
            Grm g = rules.get(nonterm.ruleName);
            if (g==null) {
                assert false : "missing rule: "+nonterm.ruleName;
                return false;
            }
            return g.accept(this);
        }
        @Override
        public Boolean visit(Terminal term) {
            // do we match the nonterminal, or not?
            if (cs.partialInput.isEmpty() ||
                cs.partialInput.head.matches(term.literal)) {
                // okay, we match.
                matchterm(term.literal);
                return true;
            }
            // not a match
            return false;
        }
        // helper function for Concat (and for Mult, where + and * turns
        // into Concat)
        private void transferNextTo(List<Integer> n) {
            for (Integer i: this.cs.nextState)
                n.add(i);
            this.cs.nextState = LL.NULL();
        }
        // helper function for Terminal/Nonterminal matches
        private void matchterm(String s) {
            if (cs.partialInput.isEmpty()) cs.matchedTerminal=true;
            cs.popInput(); // safe even if cs.partialInput.isEmpty()
            cs.pushCompletion(s);
        }
    }
}
