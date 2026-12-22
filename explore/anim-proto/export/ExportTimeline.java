import java.io.PrintWriter;
import java.nio.file.*;
import java.util.*;

import net.cscott.sdr.calls.*;
import net.cscott.sdr.calls.ast.*;
import net.cscott.sdr.util.Fraction;

/** Dance a list of calls, and write where every dancer is, and when, as
 *  JSON for the animation prototype.  Usage:
 *  <pre>java -cp ... ExportTimeline.java in.txt out.json</pre>
 *  The input has one call per line (<code>;</code> works as in PMSD);
 *  <code>#</code> starts a comment, and <code>program=PLUS</code> sets the
 *  program.  The dancers start from a squared set at beat 0. */
public class ExportTimeline {
    /** Samples per beat. */
    static final int RATE = 8;

    public static void main(String[] args) throws Exception {
        Program program = Program.PLUS;
        List<String> calls = new ArrayList<>();
        for (String line : Files.readAllLines(Path.of(args[0]))) {
            line = line.replaceFirst("#.*", "").trim();
            if (line.startsWith("program="))
                program = Program.valueOf(line.substring(8).trim());
            else if (!line.isEmpty())
                calls.add(line);
        }
        DanceState ds = new DanceState(new DanceProgram(program),
                                       Formation.SQUARED_SET);
        List<Dancer> dancers = List.of((Dancer[]) StandardDancer.values());
        Map<Dancer, List<DancerBezierPath>> paths = new LinkedHashMap<>();
        for (Dancer d : dancers) paths.put(d, new ArrayList<>());
        List<String> callJson = new ArrayList<>(), segJson = new ArrayList<>();
        Map<Dancer, List<int[]>> hands = new LinkedHashMap<>();
        for (Dancer d : dancers) hands.put(d, new ArrayList<>());
        Fraction offset = Fraction.ZERO;
        for (String call : calls) {
            try {
                Comp c = new Seq(CallDB.INSTANCE.parse(program, call));
                Evaluator.breathedEval(ds.currentFormation(), c)
                    .evaluateAll(ds);
            } catch (BadCallException e) {
                System.err.println("* " + call + ": " + e.getMessage());
                System.err.println(ds.currentFormation().toStringDiagram());
                System.exit(1);
            }
            // The engine packs dancers as tightly as it can; this spaces
            // them for the eye, and routes them round each other.
            Map<Dancer, List<DancerPath>> expanded =
                FormationExpansion.expandedMovements(ds);
            addHands(ds, offset, dancers, hands);
            for (Dancer d : dancers) {
                Fraction start = offset;
                for (DancerPath dp : expanded.get(d)) {
                    if (dp.time.equals(Fraction.ZERO)) continue;
                    paths.get(d).add(dp.bezier(start));
                    segJson.add(String.format(Locale.ROOT,
                        "{\"dancer\":\"%s\",\"start\":%.4f,\"duration\":%.4f,"
                        + "\"still\":%b,\"rotation\":%s,\"flags\":[%s]}",
                        id(d), start.doubleValue(), dp.time.doubleValue(),
                        dp.isStandStill(),
                        dp.pointOfRotation == null ? "null"
                            : "\"" + dp.pointOfRotation + "\"",
                        String.join(",", dp.flags.stream()
                                    .map(f -> "\"" + f + "\"").toList())));
                    start = start.add(dp.time);
                }
            }
            Fraction end = offset.add(ds.currentTime());
            callJson.add(String.format(Locale.ROOT,
                "{\"text\":\"%s\",\"start\":%.4f,\"end\":%.4f}",
                call, offset.doubleValue(), end.doubleValue()));
            System.err.printf("%6.2f %s%n%s%n", offset.doubleValue(), call,
                              ds.currentFormation().toStringDiagram());
            offset = end;
            ds = ds.cloneAndClear(ds.currentFormation());
        }
        int n = (int) Math.ceil(offset.doubleValue() * RATE);
        try (PrintWriter pw = new PrintWriter(args[1], "UTF-8")) {
            pw.printf("{\"beats\":%.4f,\"rate\":%d,%n\"dancers\":[%n",
                      offset.doubleValue(), RATE);
            String sep = "";
            for (Dancer d : dancers) {
                StandardDancer sd = (StandardDancer) d;
                pw.printf("%s{\"id\":\"%s\",\"couple\":%d,\"boy\":%b}", sep,
                          id(d), sd.coupleNumber(), sd.isBoy());
                sep = ",\n";
            }
            pw.printf("],%n\"calls\":[%n%s],%n", String.join(",\n", callJson));
            pw.println("\"samples\":{");
            sep = "";
            for (Dancer d : dancers) {
                StringBuilder sb = new StringBuilder();
                List<DancerBezierPath> ps = paths.get(d);
                int j = 0;
                for (int i = 0; i <= n; i++) {
                    double t = i / (double) RATE;
                    while (j + 1 < ps.size() &&
                           ps.get(j + 1).startTime.doubleValue() <= t) j++;
                    DancerBezierPath p = ps.get(j);
                    // x (east), y (north), and facing: radians clockwise
                    // from north.
                    sb.append(String.format(Locale.ROOT, "%s[%.4f,%.4f,%.4f]",
                        i == 0 ? "" : ",", p.evaluateX(t), p.evaluateY(t),
                        p.evaluateAngle(t)));
                }
                pw.printf("%s\"%s\":[%s]", sep, id(d), sb);
                sep = ",\n";
            }
            // for each sample, whom the left and right hands hold: the
            // dancer's index times 2, plus 1 for its right hand; -1 is nobody
            pw.printf("},%n\"hands\":{%n");
            sep = "";
            for (Dancer d : dancers) {
                pw.printf("%s\"%s\":[%s]", sep, id(d), String.join(",",
                    hands.get(d).stream()
                        .map(h -> "[" + h[0] + "," + h[1] + "]").toList()));
                sep = ",\n";
            }
            pw.printf("},%n\"segments\":[%n%s]}%n", String.join(",\n", segJson));
        }
    }
    /** Add who holds hands with whom at each sample of this call. */
    static void addHands(DanceState ds, Fraction offset, List<Dancer> dancers,
                         Map<Dancer, List<int[]>> hands) {
        Fraction end = offset.add(ds.currentTime());
        for (int i = hands.get(dancers.get(0)).size(); ; i++) {
            Fraction t = Fraction.valueOf(i, RATE);
            if (t.compareTo(end) > 0) break;
            t = t.subtract(offset);
            for (Dancer d : dancers) {
                DanceState.DancerHands h = ds.handholds(d, t);
                hands.get(d).add(new int[] { held(ds, d, h.left(), t, dancers),
                                             held(ds, d, h.right(), t, dancers) });
            }
        }
    }
    static int held(DanceState ds, Dancer d, Dancer other, Fraction t,
                    List<Dancer> dancers) {
        if (other == null) return -1;
        // The other dancer may be in the middle of a path that ends without
        // this hold, and so not agree; then it isn't one.
        DanceState.DancerHands h = ds.handholds(other, t);
        if (d.equals(h.left())) return dancers.indexOf(other) * 2;
        if (d.equals(h.right())) return dancers.indexOf(other) * 2 + 1;
        return -1;
    }
    static String id(Dancer d) {
        StandardDancer sd = (StandardDancer) d;
        return sd.coupleNumber() + (sd.isBoy() ? "B" : "G");
    }
}
