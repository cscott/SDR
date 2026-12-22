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
            ds.syncDancers();
            for (Dancer d : dancers) {
                Fraction start = offset;
                for (DancerPath dp : ds.movements(d)) {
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
            ds = ds.cloneAndClear();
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
            pw.printf("},%n\"segments\":[%n%s]}%n", String.join(",\n", segJson));
        }
    }
    static String id(Dancer d) {
        StandardDancer sd = (StandardDancer) d;
        return sd.coupleNumber() + (sd.isBoy() ? "B" : "G");
    }
}
