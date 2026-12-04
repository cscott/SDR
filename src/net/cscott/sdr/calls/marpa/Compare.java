package net.cscott.sdr.calls.marpa;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.marpa.Forest.Parse;

/**
 * Parse every call in the PMSD transcripts with both the ANTLR parser
 * and the {@link MarpaParser}, and report where they differ.
 * <p>
 * Usage: {@code Compare [-v] <transcript dir or file>...}.  The calls
 * are the {@code /parse("...")} lines and the plain call lines, each in
 * the program the transcript set with {@code /program = ...}.
 * </p><p>
 * Where the ANTLR parser has a known bug, the difference is reported as
 * {@code KNOWN} and not counted as a difference; see {@link #KNOWN}.
 * </p>
 */
public final class Compare {
    private static final Pattern PROGRAM =
        Pattern.compile("^sdr> /program\\s*=\\s*(?:Program\\.)?(\\w+)");
    private static final Pattern PARSE =
        Pattern.compile("^sdr> /parse\\((\"|')(.*)\\1\\)\\s*$");
    private static final Pattern CALL = Pattern.compile("^sdr> ([^/].*)$");
    /** Calls the ANTLR parser gets wrong.  "three and a half times" was
     *  three times: antlr-v3.skel dropped the fraction after a digit
     *  greater than two. */
    private static final Pattern KNOWN = Pattern.compile
        ("\\b(three|four|five|six|seven|eight|nine) and (a|one|two|three) "+
         "(half|thirds?|quarters?) times\\b");

    /** The symbols for a call which can be a closed call. */
    private static final Pattern CLOSED =
        Pattern.compile("anything(_\\w+)?(@top)?");

    public static void main(String[] args) throws IOException {
        boolean verbose = false;
        List<File> files = new ArrayList<>();
        for (String a : args) {
            if (a.equals("-v")) { verbose = true; continue; }
            if (a.equals("-generate")) { generate(verbose); return; }
            File f = new File(a);
            if (f.isDirectory()) {
                File[] l = f.listFiles();
                Arrays.sort(l);
                for (File ff : l) if (ff.isFile()) files.add(ff);
            } else files.add(f);
        }
        int same = 0, differ = 0, ambiguous = 0, known = 0;
        Map<String,Integer> kinds = new LinkedHashMap<>();
        for (File f : files) {
            Program program = Program.PLUS;
            List<String> lines = Files.readAllLines(f.toPath(),
                                                    StandardCharsets.UTF_8);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                Matcher m;
                String call;
                if ((m = PROGRAM.matcher(line)).find()) {
                    try {
                        program = Program.valueOf(m.group(1));
                    } catch (IllegalArgumentException e) { /* ignore */ }
                    continue;
                } else if ((m = PARSE.matcher(line)).matches()) {
                    call = m.group(2);
                } else if ((m = CALL.matcher(line)).matches()) {
                    call = m.group(1);
                    if (call.trim().endsWith("\\")) continue; // multi-line
                    if (call.trim().isEmpty()) continue;
                } else continue;
                String antlr = antlr(program, call);
                List<Parse> parses;
                String marpa;
                try {
                    parses = MarpaParser.parses(program, call);
                    marpa = parses.isEmpty() ? "ERROR"
                        : show(parses.get(0));
                } catch (RuntimeException e) {
                    parses = List.of();
                    marpa = "EXCEPTION "+e;
                }
                boolean tie = parses.size() > 1 &&
                    parses.get(1).cost() == parses.get(0).cost();
                if (tie) ambiguous++;
                String where = f.getName()+":"+(i+1)+" ["+program+"] "+call;
                if (antlr.equals(marpa)) {
                    same++;
                    if (tie && verbose)
                        System.out.println("TIE   "+where+"\n      "+
                                           describe(parses));
                } else if (KNOWN.matcher(call).find()) {
                    known++;
                    if (verbose)
                        System.out.println("KNOWN "+where+"\n      antlr: "+
                                           antlr+"\n      marpa: "+
                                           describe(parses));
                } else {
                    differ++;
                    String kind = antlr.equals("ERROR") ? "marpa only"
                        : marpa.equals("ERROR") ? "antlr only" : "different";
                    kinds.merge(kind, 1, Integer::sum);
                    System.out.println("DIFF  "+where+"\n      antlr: "+antlr+
                                       "\n      marpa: "+describe(parses));
                }
            }
        }
        System.out.println();
        System.out.println(same+" same, "+differ+" different "+kinds+", "+
                           known+" known ANTLR bugs, "+
                           ambiguous+" with tied best parses");
    }
    /** Sample calls, built from each rule of each program's grammar, with
     *  prefixes and suffixes which test precedence. */
    private static void generate(boolean verbose) {
        String[] wraps = { "%s", "%s and roll", "tandem %s", "as couples %s",
                           "do half of a %s", "%s twice", "%s three and a half times", "centers %s",
                           "%s and individually roll", "left %s",
                           "do half of a %s and roll", "tandem %s twice",
                           "centers %s while the ends trade",
                           "%s ; trade", "( %s )" };
        int same = 0, differ = 0, ambiguous = 0, known = 0;
        Map<String,Integer> kinds = new LinkedHashMap<>();
        for (Program program : Program.values()) {
            Grammar g = CallGrammar.forProgram(program);
            Map<Grammar.Symbol,String> shortest = shortest(g);
            java.util.Set<String> seen = new java.util.LinkedHashSet<>();
            for (Grammar.Rule r : g.rules()) {
                // the call rules: those for <anything> are under the
                // symbols of CallGrammar's suffix loops.
                String lhs = r.lhs.name;
                if (!r.source.startsWith("call ")) continue;
                StringBuilder sb = new StringBuilder();
                if (lhs.equals("leftable_anything")) sb.append("left");
                if (lhs.equals("reversable_anything")) sb.append("reverse");
                if (lhs.contains("_suffix")) sb.append("trade");
                for (Grammar.Symbol s : r.rhs) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(CLOSED.matcher(s.name).matches() ? "trade"
                              : shortest.get(s));
                }
                if (lhs.equals("concept")) sb.append(" trade");
                for (String w : wraps) seen.add(String.format(w, sb));
            }
            for (String call : seen) {
                String antlr = antlr(program, call);
                List<Parse> parses;
                String marpa;
                try {
                    parses = MarpaParser.parses(program, call);
                    marpa = parses.isEmpty() ? "ERROR" : show(parses.get(0));
                } catch (RuntimeException e) {
                    parses = List.of();
                    marpa = "EXCEPTION "+e;
                }
                boolean tie = parses.size() > 1 &&
                    parses.get(1).cost() == parses.get(0).cost();
                if (tie) ambiguous++;
                if (antlr.equals(marpa)) {
                    same++;
                    if (tie && verbose)
                        System.out.println("TIE   ["+program+"] "+call+
                                           "\n      "+describe(parses));
                    continue;
                }
                if (KNOWN.matcher(call).find()) {
                    known++;
                    if (verbose)
                        System.out.println("KNOWN ["+program+"] "+call+
                                           "\n      antlr: "+antlr+
                                           "\n      marpa: "+describe(parses));
                    continue;
                }
                differ++;
                String kind = antlr.equals("ERROR") ? "marpa only"
                    : marpa.equals("ERROR") ? "antlr only" : "different";
                kinds.merge(kind, 1, Integer::sum);
                System.out.println("DIFF  ["+program+"] "+call+
                                   "\n      antlr: "+antlr+
                                   "\n      marpa: "+describe(parses));
            }
        }
        System.out.println();
        System.out.println(same+" same, "+differ+" different "+kinds+", "+
                           known+" known ANTLR bugs, "+
                           ambiguous+" with tied best parses");
    }
    /** The shortest words each symbol matches. */
    private static Map<Grammar.Symbol,String> shortest(Grammar g) {
        Map<Grammar.Symbol,String> best = new java.util.HashMap<>();
        boolean changed = true;
        while (changed) {
            changed = false;
            for (Grammar.Rule r : g.rules()) {
                StringBuilder sb = new StringBuilder();
                boolean ok = true;
                for (Grammar.Symbol s : r.rhs) {
                    String w = s.terminal
                        ? (s.name.equals(Token.INT) ? "3" : s.name)
                        : best.get(s);
                    if (w == null) { ok = false; break; }
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(w);
                }
                if (!ok) continue;
                String old = best.get(r.lhs);
                if (old == null || sb.length() < old.length()) {
                    best.put(r.lhs, sb.toString());
                    changed = true;
                }
            }
        }
        return best;
    }
    private static String antlr(Program program, String call) {
        try {
            return CallDB.INSTANCE.parse(program, call).call.simplify()
                .toShortString();
        } catch (BadCallException e) {
            return "ERROR";
        }
    }
    private static String show(Parse p) {
        return ((net.cscott.sdr.calls.ast.Expr) p.value()).simplify()
            .toShortString();
    }
    private static String describe(List<Parse> parses) {
        if (parses.isEmpty()) return "ERROR";
        StringBuilder sb = new StringBuilder();
        for (Parse p : parses) {
            if (sb.length() > 0) sb.append("  |  ");
            sb.append(p.cost()).append(": ").append(show(p));
        }
        return sb.toString();
    }
}
