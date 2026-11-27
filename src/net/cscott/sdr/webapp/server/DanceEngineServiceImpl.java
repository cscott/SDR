package net.cscott.sdr.webapp.server;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.DanceProgram;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Dancer;
import net.cscott.sdr.calls.DancerPath;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.FormationExpansion;
import net.cscott.sdr.calls.StandardDancer;
import net.cscott.sdr.calls.ast.Seq;
import net.cscott.sdr.toolbox.Ngon;
import net.cscott.sdr.util.Fraction;
import net.cscott.sdr.webapp.client.DanceEngineService;
import net.cscott.sdr.webapp.client.EngineResults;
import net.cscott.sdr.webapp.client.Sequence;
import net.cscott.sdr.webapp.client.Sequence.StartingFormationType;

import com.google.gwt.user.server.rpc.jakarta.RemoteServiceServlet;

@SuppressWarnings("serial")
public class DanceEngineServiceImpl extends RemoteServiceServlet
    implements DanceEngineService {

    /** Reload call definitions.  Allowed only if the
     *  <code>sdr.allowReload</code> context parameter is
     *  <code>true</code>, so that a public server can't be made to
     *  reload over and over. */
    public void reloadDB() {
        if (!isReloadAllowed())
            throw new UnsupportedOperationException
                ("Reloading call definitions is disabled on this server");
        CallDB.INSTANCE.reload();
    }

    public boolean isReloadAllowed() {
        return Boolean.parseBoolean
            (getServletContext().getInitParameter("sdr.allowReload"));
    }

    /** The n-gon transformation for this dance type, or null for a
     *  squared set or two-couple dancing. */
    public static Ngon ngon(StartingFormationType sft) {
        switch(sft) {
        case BIGON: return Ngon.BIGON;
        case HEXAGON: return Ngon.HEXAGON;
        case OCTAGON: return Ngon.OCTAGON;
        default: return null;
        }
    }
    public static int ngonDancerNum(StartingFormationType sft, int dn, int shadow) {
        switch (sft) {
        case OCTAGON: return dn + 8*shadow;
        default: return dn + 4*shadow;
        }
    }
    public static Formation baseFormation(StartingFormationType sft) {
        switch (sft) {
        case TWO_COUPLE:
            return Formation.FOUR_SQUARE;
        case BIGON:
        case HEXAGON:
        case OCTAGON:
            // We do the 8-person calls from a squared set and then
            // transform the formation
            // fall through.
        case SQUARED_SET:
            return Formation.SQUARED_SET;
        default:
            throw new Error("Unknown starting formation");
        }
    }
    /** Attempt to dance the given sequence, and return the dancer paths
     *  which result.
     */
    public EngineResults dance(Sequence s, final int sequenceNumber) {
        // okay, first create the starting formation.
        Formation startF = baseFormation(s.startingFormation);
        DanceState ds = new DanceState(new DanceProgram(s.program), startF);
        // now dance each call
        int currentCall=0;
        List<String> messages = new ArrayList<String>
            (Collections.nCopies(s.calls.size(), (String)null));
        List<EngineResults.DancerPath> movements =
            new ArrayList<EngineResults.DancerPath>();
        List<Double> timing = new ArrayList<Double>
            (Collections.nCopies(s.calls.size(), Double.valueOf(0)));
        Map<Dancer,Fraction> winding = new HashMap<Dancer,Fraction>();
        Map<Dancer,Double> correction = new HashMap<Dancer,Double>();
        Ngon ngon = ngon(s.startingFormation);
        for (Dancer d : ds.dancers()) {
            Fraction w = Ngon.initialWinding(startF.location(d));
            winding.put(d, w);
            if (ngon != null)
                correction.put(d, ngon.correction(w));
        }
        Fraction totalBeats = Fraction.ZERO;
        try {
            List<String> calls = s.calls;
            if (calls.isEmpty()) calls = Collections.singletonList("nothing");
            for (String call: calls) {
                Seq callAst = new Seq(CallDB.INSTANCE.parse(ds.dance.getProgram(), call));
                Evaluator.breathedEval(ds.currentFormation(), callAst)
                    .evaluateAll(ds);
                List<EngineResults.DancerPath> someMoves =
                    new ArrayList<EngineResults.DancerPath>();
                Fraction duration = ds.currentTime();
                Map<Dancer,List<DancerPath>> paths =
                    FormationExpansion.expandedMovements(ds);
                for (Dancer d : ds.dancers()) {
                    Fraction time = Fraction.ZERO; // within this call
                    for (DancerPath dp : paths.get(d)) {
                        Fraction windingStart = winding.get(d);
                        Fraction windingEnd = Ngon.updateWinding(windingStart, dp);
                        DanceState.DancerHands startHands =
                            ds.handholds(d, time);
                        DanceState.DancerHands endHands =
                            ds.handholds(d, time.add(dp.time));
                        someMoves.addAll(convert(d, s.startingFormation, totalBeats.add(time), dp, correction.get(d), windingStart, windingEnd, startHands, endHands));
                        time = time.add(dp.time);
                        winding.put(d, windingEnd);
                    }
                }
                ds = ds.cloneAndClear(ds.currentFormation());
                totalBeats = totalBeats.add(duration);
                // make sure timing and movements don't get set unless all of
                // the above succeeded.
                if (!s.calls.isEmpty())
                    timing.set(currentCall, duration.doubleValue());
                movements.addAll(someMoves);
                currentCall++;
            }
        } catch (BadCallException e) {
            messages.set(currentCall, e.getMessage());
        } catch (Throwable t) {
            messages.set(currentCall, t.toString());
        }
        if (s.calls.isEmpty()) {
            totalBeats = Fraction.ZERO;
            currentCall = 0;
        }
        // construct an EngineResults
        EngineResults results = new EngineResults
            (sequenceNumber, currentCall, messages, movements, timing,
             totalBeats.doubleValue());
        return results;
    }
    /** The number of the given dancer, before n-gon shadows. */
    private static int dancerNum(Dancer d, StartingFormationType sft) {
        // eventually we'll construct a dancer->dancernum map including
        // phantoms, but XXX we don't support phantoms yet.
        assert d.primitiveTag() != null;
        int dancerNum = ((StandardDancer)d).ordinal();
        if (sft==StartingFormationType.TWO_COUPLE && dancerNum > 1)
            dancerNum -= 2; // two couple we use couple 1 and 3, weird but true
        return dancerNum;
    }
    /** Whose hand a dancer holds, as an {@link EngineResults.DancerPath}
     *  records it.  On an n-gon we don't know which shadow's hand it is. */
    private static int handhold(Dancer o, StartingFormationType sft) {
        if (o == null) return EngineResults.NO_DANCER;
        if (ngon(sft) != null) return EngineResults.SOME_DANCER;
        return dancerNum(o, sft);
    }
    /** Convert a {@link DancerPath} to a simplified JavaScript-friendly
     *  version. */
    private static List<EngineResults.DancerPath>
    convert(Dancer d, StartingFormationType sft, Fraction startTime,
            DancerPath dp, Double correction,
            Fraction windingStart, Fraction windingEnd,
            DanceState.DancerHands startHands,
            DanceState.DancerHands endHands) {
        int dancerNum = dancerNum(d, sft);
        // for bigons and hexagons, everyone is couple #1 or #2
        if (dancerNum > 3 &&
            (sft==StartingFormationType.BIGON ||
             sft==StartingFormationType.HEXAGON ))
            return Collections.emptyList();
        // ok, now...
        List<EngineResults.DancerPath> result = new ArrayList<EngineResults.DancerPath>(3);
        Ngon ngon = ngon(sft);
        int shadows = (ngon == null) ? 1 : ngon.shadows;
        for (int i=0; i < shadows; i++) {
            double[][] path = Ngon.controlPoints(dp.bezierPath());
            double[][] dir = Ngon.controlPoints(dp.bezierDirection());
            if (ngon != null) {
                path = ngon.path(path, windingStart, i);
                dir = ngon.direction(dir, correction,
                                     windingStart, windingEnd, i);
            }
            EngineResults.DancerPath dpath = new EngineResults.DancerPath
                (ngonDancerNum(sft, dancerNum, i),
                 startTime.doubleValue(), dp.time.doubleValue(),
                 convert(path), convert(dir),
                 handhold(startHands.left(), sft),
                 handhold(startHands.right(), sft),
                 handhold(endHands.left(), sft),
                 handhold(endHands.right(), sft));
            result.add(dpath);
        }
        return result;
    }
    /** Convert cubic bezier control points to a simplified
     *  JavaScript-friendly version. */
    private static EngineResults.Bezier convert(double[][] cp) {
        return new EngineResults.Bezier
            (convert(cp[0]), convert(cp[1]), convert(cp[2]), convert(cp[3]));
    }
    private static EngineResults.Point convert(double[] p) {
        return new EngineResults.Point(p[0], p[1]);
    }
}
