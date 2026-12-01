package net.cscott.sdr.calls.continuation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.cscott.jdoctest.Doctests;
import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.DanceProgram;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.util.Fraction;

/**
 * Keeps track of the calls the caller has given, as the dancers dance
 * them, and joins continuations ("... and roll") to the call they
 * continue.
 * <p>
 * Each call the scheduler {@link #hear hears} becomes a
 * {@link Segment}, which starts when the previous one ends.  A
 * {@link #continueWith continuation} arriving at time {@code t} is joined
 * to the last segment: each {@link Reassociation} strategy proposes
 * readings of the whole call, and the first one which can be danced from
 * the segment's starting formation, without changing anything the dancers
 * danced before {@code t}, replaces the segment's reading.  If none fits,
 * the segment keeps its reading (the dancers dance the part of the call
 * that makes sense, and stop) and an error is recorded, which is scored
 * like any other bad call.
 * </p><p>
 * Words which don't parse as a call by themselves ("cross chain") are kept,
 * in case a continuation makes sense of them ("cross chain ... and
 * roll").
 * </p>
 *
 * @doc.test The dancers have started "chain reaction" when they hear "and
 *  roll"; "chain reaction and roll" starts the same way, so it's accepted:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.util)
 *  js> f = FormationList.RH_QUARTER_TAG.mapStd(); undefined
 *  js> s = new Scheduler(new DanceProgram(Program.A1), f); undefined
 *  js> s.hear("chain reaction"); s
 *  chain reaction(1/4)
 *  js> s.committedEnd()
 *  12/1
 *  js> s.continueWith("and roll", Fraction.valueOf(11)); s
 *  and roll(chain reaction(1/4))
 *  js> s.committedEnd()
 *  13/1
 *  js> s.errors().isEmpty()
 *  true
 * @doc.test A continuation which would change what has been danced is
 *  refused:
 *  js> importPackage(net.cscott.sdr.calls)
 *  js> importPackage(net.cscott.sdr.util)
 *  js> f = FormationList.RH_QUARTER_TAG.mapStd(); undefined
 *  js> s = new Scheduler(new DanceProgram(Program.A1), f); undefined
 *  js> s.hear("chain reaction"); s.continueWith("but turn the star 1/2",
 *    >                                          Fraction.valueOf(11)); s
 *  chain reaction(1/4)
 *  js> s.errors().get(0).getMessage()
 *  Couldn't add 'but turn the star 1/2' to 'chain reaction': it would change what was danced at beat 4 1/4
 */
@Doctests
public class Scheduler {
    /** One call being danced. */
    public static final class Segment {
        /** When the call starts, in beats since the scheduler started. */
        public final Fraction start;
        /** Our current reading of the call. */
        Reading reading;
        Segment(Fraction start, Reading reading) {
            this.start = start;
            this.reading = reading;
        }
        /** Our current reading of the call. */
        public Reading reading() { return reading; }
        /** When the call ends, in beats since the scheduler started. */
        public Fraction end() { return start.add(reading.duration()); }
    }

    private final DanceProgram dance;
    private final Map<String,String> properties;
    private final Formation start;
    private final List<Reassociation> strategies;
    private final List<Segment> segments = new ArrayList<>();
    private final List<BadCallException> errors = new ArrayList<>();
    /** Words heard which aren't (yet) a call, or null. */
    private String pending = null;
    private BadCallException pendingError = null;
    private Fraction now = Fraction.ZERO;

    public Scheduler(DanceProgram dance, Formation start) {
        this(dance, Collections.<String,String>emptyMap(), start,
             Reassociations.STANDARD);
    }
    public Scheduler(DanceProgram dance, Map<String,String> properties,
                     Formation start, List<Reassociation> strategies) {
        this.dance = dance;
        this.properties = properties;
        this.start = start;
        this.strategies = strategies;
    }

    /** The current time, in beats since the scheduler started. */
    public Fraction now() { return now; }
    /** Move the clock forward to {@code time}. */
    public void advanceTo(Fraction time) {
        if (time.compareTo(now) > 0) now = time;
    }
    /** When the dancers will have finished every call they've heard. */
    public Fraction committedEnd() {
        return segments.isEmpty() ? Fraction.ZERO
            : segments.get(segments.size()-1).end();
    }
    /** The calls the dancers are dancing, in order. */
    public List<Segment> segments() {
        return Collections.unmodifiableList(segments);
    }
    /** The calls the dancers are dancing, in order. */
    public List<Apply> calls() {
        List<Apply> result = new ArrayList<>(segments.size());
        for (Segment s : segments) result.add(s.reading.call());
        return result;
    }
    /** Everything which went wrong, in order. */
    public List<BadCallException> errors() {
        List<BadCallException> result = new ArrayList<>(errors);
        if (pendingError != null) result.add(pendingError);
        return Collections.unmodifiableList(result);
    }
    /** The formation the dancers will be in when they have finished. */
    public Formation endFormation() {
        return segments.isEmpty() ? start
            : segments.get(segments.size()-1).reading.ds().currentFormation();
    }
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder();
        for (Segment s : segments) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(s.reading.toShortString());
        }
        return sb.toString();
    }

    private Program program() { return dance.getProgram(); }

    /** Hear a new call, which the dancers will start when they finish
     *  what they are doing. */
    public void hear(String text) {
        hear(Collections.singletonList(text));
    }
    /** Hear a new call: the first of {@code nbest} which can be danced. */
    public void hear(List<String> nbest) {
        flushPending();
        BadCallException first = null;
        for (String text : nbest) {
            try {
                Apply call = CallDB.INSTANCE.parse(program(), text);
                segments.add(new Segment(committedEnd(), Reading.dance
                    (dance, properties, endFormation(), text, call)));
                return;
            } catch (BadCallException e) {
                if (first == null) first = e;
            }
        }
        // keep the words; a continuation might make sense of them
        pending = nbest.isEmpty() ? null : nbest.get(0);
        pendingError = first;
    }
    private void flushPending() {
        if (pendingError != null) errors.add(pendingError);
        pending = null;
        pendingError = null;
    }

    /** Hear a continuation of the last call, at time {@code at}. */
    public void continueWith(String text, Fraction at) {
        continueWith(Collections.singletonList(text), at);
    }
    /** Hear a continuation of the last call, at time {@code at}: the first
     *  of {@code nbest} which fits. */
    public void continueWith(List<String> nbest, Fraction at) {
        advanceTo(at);
        if (pending != null) {
            List<String> joined = new ArrayList<>(nbest.size());
            for (String text : nbest)
                joined.add(pending.trim() + " " + text.trim());
            String words = pending;
            BadCallException error = pendingError;
            pending = null;
            pendingError = null;
            hear(joined);
            if (pending != null) { // still nonsense: keep the first words
                pending = words;
                pendingError = error;
            }
            return;
        }
        if (segments.isEmpty()) {
            errors.add(new BadCallException
                       ("Nothing to continue: "+nbest.get(0)));
            return;
        }
        Segment seg = segments.get(segments.size()-1);
        Fraction arrival = now.subtract(seg.start);
        if (arrival.compareTo(Fraction.ZERO) < 0) arrival = Fraction.ZERO;
        if (arrival.compareTo(seg.reading.duration()) > 0)
            arrival = seg.reading.duration();
        Failure best = null;
        for (String text : nbest) {
            Object result = tryContinuation(seg, text, arrival);
            if (result instanceof Reading r) {
                seg.reading = r;
                return;
            }
            Failure f = (Failure) result;
            if (best == null || f.rank > best.rank) best = f;
        }
        errors.add(new BadCallException
                   ("Couldn't add '"+best.text+"' to '"+
                    seg.reading.text()+"': "+best.reason));
    }

    /** Why a continuation didn't fit, and how interesting that is: we
     *  report the most interesting failure. */
    private record Failure(String text, String reason, int rank) { }
    private static final int PARSE = 0, CHANGES = 1, EVALUATION = 2;

    private Object tryContinuation(Segment seg, String text,
                                   Fraction arrival) {
        Failure best = new Failure(text, "I don't understand it", PARSE);
        Map<String,Apply> candidates = new LinkedHashMap<>();
        for (Reassociation strategy : strategies) {
            try {
                for (Apply a : strategy.readings(program(), seg.reading, text))
                    candidates.putIfAbsent
                        (a.call.simplify().toShortString(), a);
            } catch (BadCallException e) {
                // this strategy doesn't apply
            }
        }
        String words = Reassociations.join(seg.reading, text);
        for (Apply a : candidates.values()) {
            Reading r;
            try {
                r = Reading.dance(dance, properties, seg.reading.start(),
                                  words, a);
            } catch (BadCallException e) {
                if (best.rank < EVALUATION)
                    best = new Failure(text, e.getMessage(), EVALUATION);
                continue;
            }
            Fraction diff = PathComparison.firstDifference
                (seg.reading.ds(), r.ds(), arrival);
            if (diff == null) return r;
            if (best.rank < CHANGES)
                best = new Failure(text, "it would change what was danced "+
                                   "at beat "+diff.toProperString(), CHANGES);
        }
        return best;
    }
}
