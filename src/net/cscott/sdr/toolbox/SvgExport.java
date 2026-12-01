package net.cscott.sdr.toolbox;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.DanceProgram;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Dancer;
import net.cscott.sdr.calls.DancerPath;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.Formation;
import net.cscott.sdr.calls.FormationExpansion;
import net.cscott.sdr.calls.FormationList;
import net.cscott.sdr.calls.Position;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.StandardDancer;
import net.cscott.sdr.calls.ast.Seq;
import net.cscott.sdr.util.Bezier;
import net.cscott.sdr.util.Fraction;

/**
 * Write an SVG picture of the paths the dancers take through a sequence:
 * each dancer's path, dots along it (by default at each whole beat) with
 * an arrow the way the dancer faces, and where each dancer ends up, with a mark on the side
 * it faces.  The paths are the beziers
 * of {@link DancerPath#bezierPath()}, after the formations are expanded
 * by {@link FormationExpansion} and moved onto the n-gon by {@link Ngon},
 * as SDRweb animates them.
 * <p>
 * Usage: {@code SvgExport [-f FORMATION] [-p PROGRAM] [-m MARKS] [-d DOTS] [-n] CALL...},
 * which writes the SVG to standard output.  FORMATION is
 * {@code SQUARED_SET} (the default), {@code FOUR_SQUARE}, an
 * {@link Ngon}, or the name of a formation in {@link FormationList}
 * (such as {@code "FACING LINES"}), with standard dancers filled in by
 * {@link Formation#mapStd}; PROGRAM a {@link Program} (default C4), and MARKS one of
 * {@link Marks} (default {@code dancers}), and DOTS one of {@link Dots}
 * (default {@code beats}).  Unless {@code -n} is given,
 * a line joins the centers of each pair of dancers
 * {@link DanceState#handholds holding hands} at the start or end of a
 * path, under the dancers, with a dot halfway.  On an n-gon, where a
 * handhold can join three or four dancers, or a dancer to itself, each
 * dancer holding hands gets half of the line instead, out to the dot 1
 * unit away, on the side of the hand.  {@code -h} or {@code --help}
 * prints a usage message.
 * @author C. Scott Ananian
 */
public class SvgExport {
    /** Pixels per unit of floor; dancers are 2 units apart. */
    private static final double SCALE = 30;
    private static final String[] COUPLE_COLORS =
        { "#d62728", "#2ca02c", "#1f77b4", "#c9a400" };

    /** How to mark where each dancer starts and ends. */
    enum Marks {
        /** A full dancer symbol at the end. */
        DANCERS,
        /** A faint dancer symbol at the end, so the paths show through. */
        FADED,
        /** A small hollow mark at the start and a filled one at the end,
         *  each with a tick on the side the dancer faces. */
        DOTS
    }

    /** Where to put the dots along each dancer's path. */
    enum Dots {
        /** At each whole beat. */
        BEATS,
        /** At each moment: each time at which every dancer is at the end
         *  of one of its {@link DancerPath}s (as the call is defined,
         *  before {@link FormationExpansion}), so that the formation is
         *  well-defined. */
        MOMENTS,
        /** At the end of each of the dancer's own {@link DancerPath}s (as
         *  the call is defined, before {@link FormationExpansion}). */
        PATHS
    }

    /** One drawn dancer: its cubic path segments and their durations. */
    private static class Track {
        final int coupleNumber;
        final boolean isBoy;
        final List<double[][]> paths = new ArrayList<double[][]>();
        /** The facing direction of each path, as a cubic bezier. */
        final List<double[][]> dirs = new ArrayList<double[][]>();
        final List<Double> times = new ArrayList<Double>();
        /** The times (from the start of the sequence) of the dots. */
        final List<Double> dots = new ArrayList<Double>();
        /** The total of {@link #times}. */
        double totalTime = 0;
        /** Facing direction at the start of the first segment. */
        double[] startFacing;
        /** Facing direction at the end of the last segment. */
        double[] facing;
        Track(int coupleNumber, boolean isBoy) {
            this.coupleNumber = coupleNumber;
            this.isBoy = isBoy;
        }
    }

    private static final String USAGE =
        "Usage: run-svg-export.sh [-f FORMATION] [-p PROGRAM] [-m MARKS] [-d DOTS] [-n] CALL... > out.svg\n" +
        "Write an SVG of the dancers' paths through a sequence to standard output.\n" +
        "  -f FORMATION  the starting formation: SQUARED_SET (the default),\n" +
        "                FOUR_SQUARE, BIGON, HEXAGON, OCTAGON, or the name of a\n" +
        "                formation in FormationList, such as \"FACING LINES\"\n" +
        "  -p PROGRAM    the program, such as MAINSTREAM or C1 (default C4)\n" +
        "  -m MARKS      how to mark where the dancers end up: dancers (the\n" +
        "                default), faded (dancers at 30% opacity, so the paths\n" +
        "                show through), or dots (small marks at start and end)\n" +
        "  -d DOTS       where to put dots along the paths: beats (each whole\n" +
        "                beat, the default), moments (each time every dancer\n" +
        "                ends a path, so the formation is well-defined), or\n" +
        "                paths (the end of each of the dancer's own paths)\n" +
        "  -n            don't draw where dancers hold hands\n" +
        "  -h, --help    show this message\n";

    /** Print the usage message and exit with the given status. */
    private static void usage(int status) {
        (status == 0 ? System.out : System.err).print(USAGE);
        System.exit(status);
    }

    public static void main(String[] args) {
        String formation = "SQUARED_SET";
        Program program = Program.C4;
        Marks marks = Marks.DANCERS;
        Dots dots = Dots.BEATS;
        List<double[][]> hands = new ArrayList<double[][]>();
        int i = 0;
        for (; i < args.length && args[i].startsWith("-"); i++) {
            String opt = args[i];
            if (opt.equals("-h") || opt.equals("--help"))
                usage(0);
            else if (opt.equals("-n"))
                hands = null;
            else if (i + 1 == args.length)
                usage(2); // missing argument (or unknown option)
            else if (opt.equals("-f"))
                formation = args[++i];
            else if (opt.equals("-p"))
                program = Program.valueOf(args[++i]);
            else if (opt.equals("-m"))
                marks = Marks.valueOf(args[++i].toUpperCase(Locale.ROOT));
            else if (opt.equals("-d"))
                dots = Dots.valueOf(args[++i].toUpperCase(Locale.ROOT));
            else
                usage(2);
        }
        List<String> calls = Arrays.asList(args).subList(i, args.length);
        try {
            System.out.print(toSvg(dance(formation, program, calls, hands,
                                         dots),
                                   hands, formation + ": " +
                                   String.join("; ", calls), marks));
        } catch (BadCallException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        }
    }

    /** Dance the given calls, and return the path of each dancer drawn,
     *  with its dots placed as {@code dots} says.
     *  Unless {@code hands} is null, add to it each handhold, as by
     *  {@link #addHands}, or each half handhold on an n-gon. */
    private static List<Track>
    dance(String formation, Program program, List<String> calls,
          List<double[][]> hands, Dots dots) {
        Ngon ngon = null;
        Formation f = Formation.SQUARED_SET;
        if (formation.equals("FOUR_SQUARE"))
            f = Formation.FOUR_SQUARE;
        else if (isNgon(formation))
            ngon = Ngon.valueOf(formation);
        else if (!formation.equals("SQUARED_SET"))
            f = standardDancers(FormationList.valueOf(formation));
        DanceState ds = new DanceState(new DanceProgram(program), f);
        Map<Dancer,Fraction> winding = new HashMap<Dancer,Fraction>();
        Map<Dancer,Double> correction = new HashMap<Dancer,Double>();
        Map<Dancer,List<Track>> tracks =
            new LinkedHashMap<Dancer,List<Track>>();
        int shadows = (ngon == null) ? 1 : ngon.shadows;
        for (Dancer d : ds.dancers()) {
            StandardDancer sd = (StandardDancer) d;
            Fraction w = Ngon.initialWinding(f.location(d));
            winding.put(d, w);
            if (ngon != null)
                correction.put(d, ngon.correction(w));
            // as in SDRweb: bigons and hexagons use only couples 1 and 2,
            // and the shadows are numbered as the following couples
            if (ngon != null && ngon != Ngon.OCTAGON && sd.coupleNumber() > 2)
                continue;
            int couplesPerShadow = (ngon == Ngon.OCTAGON) ? 4 : 2;
            List<Track> ts = new ArrayList<Track>();
            for (int i = 0; i < shadows; i++)
                ts.add(new Track((sd.coupleNumber() - 1 +
                                  couplesPerShadow * i) % 4 + 1, sd.isBoy()));
            tracks.put(d, ts);
        }
        for (String call : calls) {
            Seq callAst = new Seq(CallDB.INSTANCE.parse(program, call));
            Evaluator.breathedEval(ds.currentFormation(), callAst)
                .evaluateAll(ds);
            Map<Dancer,List<DancerPath>> paths =
                FormationExpansion.expandedMovements(ds);
            if (hands != null && ngon == null)
                addHands(ds, paths, hands);
            Set<Fraction> moments = (dots == Dots.MOMENTS) ? moments(ds) : null;
            for (Dancer d : ds.dancers()) {
                if (tracks.containsKey(d)) {
                    for (Track t : tracks.get(d))
                        addDots(t, dots, moments != null ? moments :
                                pathEnds(ds.movements(d)), paths.get(d));
                }
                Fraction time = Fraction.ZERO;
                for (DancerPath dp : paths.get(d)) {
                    Fraction start = time;
                    time = time.add(dp.time);
                    Fraction windStart = winding.get(d);
                    Fraction windEnd = Ngon.updateWinding(windStart, dp);
                    winding.put(d, windEnd);
                    if (!tracks.containsKey(d)) continue;
                    for (int i = 0; i < shadows; i++) {
                        double[][] path = Ngon.controlPoints(dp.bezierPath());
                        double[][] dir =
                            Ngon.controlPoints(dp.bezierDirection());
                        if (ngon != null) {
                            path = ngon.path(path, windStart, i);
                            dir = ngon.direction(dir, correction.get(d),
                                                 windStart, windEnd, i);
                        }
                        Track t = tracks.get(d).get(i);
                        t.paths.add(path);
                        t.dirs.add(dir);
                        t.times.add(dp.time.doubleValue());
                        t.totalTime += dp.time.doubleValue();
                        if (t.startFacing == null) t.startFacing = dir[0];
                        t.facing = dir[3];
                        if (hands != null && ngon != null) {
                            if (start.equals(Fraction.ZERO))
                                addHalfHands(ds.handholds(d, start),
                                             path[0], dir[0], hands);
                            addHalfHands(ds.handholds(d, time),
                                         path[3], dir[3], hands);
                        }
                    }
                }
            }
            ds = ds.cloneAndClear(ds.currentFormation());
        }
        List<Track> result = new ArrayList<Track>();
        for (List<Track> ts : tracks.values())
            result.addAll(ts);
        return result;
    }

    /** The start of the call, and the end of each of the given paths. */
    private static Set<Fraction> pathEnds(List<DancerPath> paths) {
        Set<Fraction> result = new TreeSet<Fraction>();
        Fraction time = Fraction.ZERO;
        result.add(time);
        for (DancerPath dp : paths) {
            time = time.add(dp.time);
            result.add(time);
        }
        return result;
    }

    /** The moments of the call: the times at which every dancer is at
     *  the end of one of its paths (or the start of the call). */
    private static Set<Fraction> moments(DanceState ds) {
        Set<Fraction> result = null;
        for (Dancer d : ds.dancers()) {
            Set<Fraction> ends = pathEnds(ds.movements(d));
            if (result == null) result = ends;
            else result.retainAll(ends);
        }
        return result;
    }

    /** Add to track {@code t} the dots for a call, which it is about to
     *  dance along the (expanded) {@code paths}: at each whole beat, or at
     *  each of the given {@code times} from the start of the call.  The
     *  end of the call gets no dot, as the next call starts with one (and
     *  the dancer is marked where it ends up). */
    private static void addDots(Track t, Dots dots, Set<Fraction> times,
                                List<DancerPath> paths) {
        double start = t.totalTime, len = 0;
        for (DancerPath dp : paths) len += dp.time.doubleValue();
        if (dots == Dots.BEATS) {
            for (double beat = Math.ceil(start); beat < start + len; beat++)
                t.dots.add(beat);
            return;
        }
        for (Fraction time : times)
            if (time.doubleValue() < len)
                t.dots.add(start + time.doubleValue());
    }

    /** Add each pair of dancers holding hands at the start or end of one
     *  of their paths, as drawn by the expanded {@code paths}: the two
     *  centers, and the point halfway. */
    private static void addHands(DanceState ds,
                                 Map<Dancer,List<DancerPath>> paths,
                                 List<double[][]> hands) {
        // where each dancer is drawn, and faces, at each end of its paths
        Map<Dancer,Map<Fraction,double[][]>> ends =
            new HashMap<Dancer,Map<Fraction,double[][]>>();
        for (Dancer d : ds.dancers()) {
            Map<Fraction,double[][]> m = new LinkedHashMap<Fraction,double[][]>();
            Fraction t = Fraction.ZERO;
            for (DancerPath dp : paths.get(d)) {
                double[][] path = Ngon.controlPoints(dp.bezierPath());
                double[][] dir = Ngon.controlPoints(dp.bezierDirection());
                m.put(t, new double[][] { path[0], dir[0] });
                t = t.add(dp.time);
                m.put(t, new double[][] { path[3], dir[3] });
            }
            ends.put(d, m);
        }
        List<Dancer> dancers = new ArrayList<Dancer>(ds.dancers());
        for (Dancer d : dancers) {
            for (Map.Entry<Fraction,double[][]> e : ends.get(d).entrySet()) {
                Fraction t = e.getKey();
                DanceState.DancerHands h = ds.handholds(d, t);
                for (Dancer o : new Dancer[] { h.left(), h.right() }) {
                    // each pair once, and only when both hold on
                    if (o == null || dancers.indexOf(o) < dancers.indexOf(d))
                        continue;
                    double[][] oe = ends.get(o).get(t);
                    if (oe == null) continue;
                    DanceState.DancerHands oh = ds.handholds(o, t);
                    if (oh.left() != d && oh.right() != d) continue;
                    double[] p = e.getValue()[0], q = oe[0];
                    hands.add(new double[][] { p, q, {
                        (p[0] + q[0]) / 2, (p[1] + q[1]) / 2 } });
                }
            }
        }
    }

    /** Add half a handhold for each hand {@code h} holds, from the center
     *  p of a dancer facing f out to 1 unit on that side. */
    private static void addHalfHands(DanceState.DancerHands h, double[] p,
                                     double[] f, List<double[][]> hands) {
        double flen = Math.hypot(f[0], f[1]);
        for (int s : new int[] { -1, 1 }) {
            if ((s < 0 ? h.left() : h.right()) == null) continue;
            double[] q = { p[0] + s * f[1] / flen, p[1] - s * f[0] / flen };
            hands.add(new double[][] { p, q, q });
        }
    }

    /** Fill the formation with standard dancers, by a rule the
     *  Taminations exporter shares, so the two pictures match: of each
     *  pair of opposite dancers, the one below the x axis (or on it, to
     *  the right) is couple 1 or 2, and its opposite 3 or 4.  These four,
     *  by angle from the origin and then by distance, are the boy and
     *  girl of couple 1 and then of couple 2. */
    private static Formation standardDancers(Formation f) {
        final Map<Dancer,double[]> prim = new LinkedHashMap<Dancer,double[]>();
        final Map<Dancer,Boolean> isPrim = new HashMap<Dancer,Boolean>();
        for (Dancer d : f.dancers()) {
            Position p = f.location(d);
            double scale = p.flags.contains(Position.Flag.ROT8) ?
                Math.sqrt(0.5) : 1;
            double x = p.x.doubleValue() * scale, y = p.y.doubleValue() * scale;
            boolean pr = y < 0 || (y == 0 && x > 0);
            isPrim.put(d, pr);
            if (pr) prim.put(d, new double[] { x, y });
        }
        List<Dancer> order = new ArrayList<Dancer>(prim.keySet());
        order.sort(Comparator.comparingDouble(
                       (Dancer d) -> Math.atan2(prim.get(d)[1], prim.get(d)[0]))
                   .thenComparingDouble(
                       d -> Math.hypot(prim.get(d)[0], prim.get(d)[1])));
        Map<Dancer,Dancer> m = new LinkedHashMap<Dancer,Dancer>();
        for (int i = 0; i < order.size(); i++) {
            Dancer d = order.get(i);
            m.put(d, StandardDancer.values()[i]);
            Position p = f.location(d);
            for (Dancer o : f.dancers())
                if (!isPrim.get(o) &&
                    f.location(o).x.equals(p.x.negate()) &&
                    f.location(o).y.equals(p.y.negate()))
                    m.put(o, StandardDancer.values()[i + 4]);
        }
        assert m.size() == f.dancers().size() : f;
        return f.map(m);
    }

    private static boolean isNgon(String name) {
        for (Ngon n : Ngon.values())
            if (n.name().equals(name)) return true;
        return false;
    }

    /** Return an SVG document showing the given tracks. */
    private static String toSvg(List<Track> tracks, List<double[][]> hands,
                                String title, Marks marks) {
        // find the bounds of every control point
        double minX = -4, maxX = 4, minY = -4, maxY = 4;
        for (Track t : tracks) {
            for (double[][] path : t.paths) {
                for (double[] p : path) {
                    minX = Math.min(minX, p[0]); maxX = Math.max(maxX, p[0]);
                    minY = Math.min(minY, p[1]); maxY = Math.max(maxY, p[1]);
                }
            }
        }
        double m = 1.5;
        minX = Math.floor(minX - m); maxX = Math.ceil(maxX + m);
        minY = Math.floor(minY - m); maxY = Math.ceil(maxY + m + 1); // title
        maxX = Math.max(maxX, Math.ceil(minX + 0.6 + 0.33 * title.length()));
        StringBuilder sb = new StringBuilder();
        sb.append(fmt("<svg xmlns=\"http://www.w3.org/2000/svg\" " +
                      "width=\"%s\" height=\"%s\" viewBox=\"%s %s %s %s\">\n",
                      (maxX-minX)*SCALE, (maxY-minY)*SCALE,
                      minX, -maxY, maxX-minX, maxY-minY));
        sb.append(fmt("<rect x=\"%s\" y=\"%s\" width=\"%s\" height=\"%s\" " +
                      "fill=\"white\"/>\n", minX, -maxY, maxX-minX, maxY-minY));
        sb.append(fmt("<text x=\"%s\" y=\"%s\" font-family=\"sans-serif\" " +
                      "font-size=\"0.6\">%s</text>\n",
                      minX + 0.3, -maxY + 0.8, escape(title)));
        // grid: a line every unit, darker on the axes
        sb.append("<g stroke-width=\"0.02\">\n");
        for (double x = minX; x <= maxX; x++)
            sb.append(fmt("<line x1=\"%s\" y1=\"%s\" x2=\"%s\" y2=\"%s\" " +
                          "stroke=\"%s\"/>\n", x, -maxY + 1, x, -minY,
                          x == 0 ? "#888" : "#ddd"));
        for (double y = minY; y <= maxY - 1; y++)
            sb.append(fmt("<line x1=\"%s\" y1=\"%s\" x2=\"%s\" y2=\"%s\" " +
                          "stroke=\"%s\"/>\n", minX, -y, maxX, -y,
                          y == 0 ? "#888" : "#ddd"));
        sb.append("</g>\n");
        // the handholds, under the dancers: a line from center to center
        // (or half of one), with a dot where the hands meet
        if (hands != null) {
            sb.append("<g stroke=\"black\" stroke-width=\"0.05\" " +
                      "fill=\"black\">\n");
            Set<String> drawn = new HashSet<String>();
            for (double[][] h : hands) {
                String line = fmt("<line x1=\"%s\" y1=\"%s\" x2=\"%s\" " +
                                  "y2=\"%s\"/>\n", h[0][0], -h[0][1],
                                  h[1][0], -h[1][1]);
                // a hold that ends one call usually starts the next
                if (!drawn.add(line)) continue;
                sb.append(line);
                sb.append(fmt("<circle cx=\"%s\" cy=\"%s\" r=\"0.1\"/>\n",
                              h[2][0], -h[2][1]));
            }
            sb.append("</g>\n");
        }
        // paths, dots, and final positions for each dancer
        for (Track t : tracks) {
            if (t.paths.isEmpty()) continue;
            String color = COUPLE_COLORS[t.coupleNumber - 1];
            // the path
            StringBuilder d = new StringBuilder();
            double[] p0 = t.paths.get(0)[0];
            d.append(fmt("M%s,%s", p0[0], -p0[1]));
            for (double[][] b : t.paths)
                d.append(fmt(" C%s,%s %s,%s %s,%s", b[1][0], -b[1][1],
                             b[2][0], -b[2][1], b[3][0], -b[3][1]));
            sb.append(fmt("<path d=\"%s\" fill=\"none\" stroke=\"%s\" " +
                          "stroke-width=\"0.06\"%s/>\n", d, color,
                          t.isBoy ? "" : " stroke-dasharray=\"0.2,0.1\""));
            // the dots, in time order, each in the path it falls in
            double start = 0;
            int i = 0;
            for (double dot : t.dots) {
                while (i < t.paths.size() - 1 &&
                       dot >= start + t.times.get(i))
                    start += t.times.get(i++);
                double[][] b = t.paths.get(i);
                double len = t.times.get(i);
                double u = (len == 0) ? 0 : Math.min(1, (dot - start) / len);
                double[] p = { cubic(b, u, 0), cubic(b, u, 1) };
                double[][] f = t.dirs.get(i);
                sb.append(arrow(p, new double[] { cubic(f, u, 0),
                                                  cubic(f, u, 1) },
                                color));
                sb.append(fmt("<circle cx=\"%s\" cy=\"%s\" r=\"0.08\" " +
                              "fill=\"%s\"/>\n", p[0], -p[1], color));
            }
            // where the dancer starts and ends up
            double[] first = t.paths.get(0)[0];
            double[] last = t.paths.get(t.paths.size() - 1)[3];
            String label = Integer.toString(t.coupleNumber);
            switch (marks) {
            case DANCERS:
                sb.append(dancer(last, t.facing, color, t.isBoy, label));
                break;
            case FADED:
                sb.append("<g opacity=\"0.3\">\n");
                sb.append(dancer(last, t.facing, color, t.isBoy, label));
                sb.append("</g>\n");
                break;
            case DOTS:
                sb.append(mark(first, t.startFacing, color, t.isBoy, false));
                sb.append(mark(last, t.facing, color, t.isBoy, true));
                break;
            }
        }
        sb.append("</svg>\n");
        return sb.toString();
    }

    /** Evaluate coordinate {@code c} of the cubic bezier {@code b} at
     *  {@code u}. */
    private static double cubic(double[][] b, double u, int c) {
        return Bezier.cubicInterp(b[0][c], b[1][c], b[2][c], b[3][c], u);
    }

    /** Draw a dancer at p, facing f, with a nose on the side it faces and
     *  its couple number inside.  The body is turned to face f, so the
     *  nose is always in the middle of a side. */
    private static String dancer(double[] p, double[] f, String color,
                                 boolean isBoy, String label) {
        double r = 0.5, x = p[0], y = -p[1];
        StringBuilder sb = new StringBuilder();
        sb.append(rotate(x, y, f));
        if (isBoy)
            sb.append(fmt("<rect x=\"%s\" y=\"%s\" width=\"%s\" " +
                          "height=\"%s\"", x - r, y - r, 2*r, 2*r));
        else
            sb.append(fmt("<circle cx=\"%s\" cy=\"%s\" r=\"%s\"", x, y, r));
        sb.append(fmt(" fill=\"white\" stroke=\"%s\" stroke-width=\"0.08\"/>\n",
                      color));
        sb.append(fmt("<line x1=\"%s\" y1=\"%s\" x2=\"%s\" y2=\"%s\" " +
                      "stroke=\"%s\" stroke-width=\"0.2\"/>\n</g>\n",
                      x, y - r, x, y - r - 0.3, color));
        sb.append(fmt("<text x=\"%s\" y=\"%s\" font-family=\"sans-serif\" " +
                      "font-size=\"0.6\" text-anchor=\"middle\">%s</text>\n",
                      x, y + 0.2, label));
        return sb.toString();
    }

    /** Draw a small arrow from p in direction f. */
    private static String arrow(double[] p, double[] f, String color) {
        double x = p[0], y = -p[1];
        double flen = Math.hypot(f[0], f[1]);
        if (flen == 0) return "";
        // in SVG's axes, with y down
        double fx = f[0] / flen, fy = -f[1] / flen;
        double tx = x + fx * 0.4, ty = y + fy * 0.4;
        double bx = tx - fx * 0.15, by = ty - fy * 0.15;
        return fmt("<line x1=\"%s\" y1=\"%s\" x2=\"%s\" y2=\"%s\" " +
                   "stroke=\"%s\" stroke-width=\"0.03\"/>\n" +
                   "<polygon points=\"%s,%s %s,%s %s,%s\" fill=\"%s\"/>\n",
                   x, y, bx, by, color, tx, ty,
                   bx - fy * 0.08, by + fx * 0.08,
                   bx + fy * 0.08, by - fx * 0.08, color);
    }

    /** Draw a small mark at p, facing f: a square for a boy and a circle
     *  for a girl, filled or hollow, turned to face f, with a tick on the
     *  side it faces. */
    private static String mark(double[] p, double[] f, String color,
                               boolean isBoy, boolean filled) {
        double r = 0.15, x = p[0], y = -p[1];
        StringBuilder sb = new StringBuilder();
        sb.append(rotate(x, y, f));
        sb.append(fmt("<line x1=\"%s\" y1=\"%s\" x2=\"%s\" y2=\"%s\" " +
                      "stroke=\"%s\" stroke-width=\"0.06\"/>\n",
                      x, y, x, y - 0.4, color));
        if (isBoy)
            sb.append(fmt("<rect x=\"%s\" y=\"%s\" width=\"%s\" " +
                          "height=\"%s\"", x - r, y - r, 2*r, 2*r));
        else
            sb.append(fmt("<circle cx=\"%s\" cy=\"%s\" r=\"%s\"", x, y, r));
        sb.append(fmt(" fill=\"%s\" stroke=\"%s\" stroke-width=\"0.06\"/>\n",
                      filled ? color : "white", color));
        sb.append("</g>\n");
        return sb.toString();
    }

    /** Open a group which turns what is drawn facing up (in SVG's axes)
     *  around (x, y) to face f; the caller closes it. */
    private static String rotate(double x, double y, double[] f) {
        double deg = Math.toDegrees(Math.atan2(f[0], f[1]));
        return fmt("<g transform=\"rotate(%s %s %s)\">\n", deg, x, y);
    }

    /** Format with numbers to 3 decimal places, without trailing zeros. */
    private static String fmt(String format, Object... args) {
        Object[] a = args.clone();
        for (int i = 0; i < a.length; i++) {
            if (a[i] instanceof Double) {
                String s = String.format(Locale.ROOT, "%.3f", a[i]);
                s = s.replaceAll("\\.?0+$", "");
                a[i] = s.equals("-0") ? "0" : s;
            }
        }
        return String.format(Locale.ROOT, format, a);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;");
    }
}
