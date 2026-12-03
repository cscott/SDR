package net.cscott.sdr.calls.grm;

import static net.cscott.sdr.util.StringEscapeUtils.escapeJava;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.Writer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import net.cscott.sdr.DevSettings;
import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.CallDB;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ExprFunc.EvaluationException;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.grm.Grm.Alt;
import net.cscott.sdr.calls.grm.Grm.Concat;
import net.cscott.sdr.calls.grm.Grm.Mult;
import net.cscott.sdr.calls.grm.Grm.Nonterminal;
import net.cscott.sdr.calls.grm.Grm.Terminal;
import net.cscott.sdr.util.Fraction;

/** Build speech/plain-text grammars for the various programs. */
public class BuildGrammars {

    public static void main(String[] args)
        throws IOException, EvaluationException {
        for (Program p : Program.values()) {
            if (p!=Program.C4 && DevSettings.ONLY_C4_GRAMMAR) // FOR DEBUGGING
                continue; // skip this grammar to speed up the compile
            build(p);
        }
        writeFile("src/net/cscott/sdr/calls/lists/AllGrm.java",
                  EmitJava.INSTANCE.emit());
        writeFile("resources/net/cscott/sdr/recog/sdrdict",
                  EmitDictionary.INSTANCE.emit());
        System.err.println("Done.");
    }
    public static void build(Program program)
        throws IOException, EvaluationException {
        // collect all the grammar rules & make actions.
        SafePrecedence sp = new SafePrecedence();
        List<RuleAndAction> rules = new ArrayList<>();
        for (Call c : CallDB.INSTANCE.allCalls)
            if (c.getRule()!=null)
                // filter out the appropriate level
                if (program.includes(c.getProgram()))
                    rules.addAll(mkAction(c, sp));

        // collect all the precedence levels.
        Set<Fraction> precSet = new LinkedHashSet<>();
        for (RuleAndAction ra : rules)
            precSet.add(ra.rule.prec);
        List<Fraction> precList = new ArrayList<>(precSet);
        Collections.sort(precList);
        // now renumber them.
        Map<Fraction,Integer> precLevel = new HashMap<>();
        for (int i=0; i<precList.size(); i++)
            precLevel.put(precList.get(i), i);
        Map<RuleAndAction,Integer> level = new IdentityHashMap<>();
        for (RuleAndAction ra : rules)
            level.put(ra, precLevel.get(ra.rule.prec));
        // okay, now rewrite the rules to implement safe precedence.
        rules = sp.rewrite(rules, level);
        Set<String> allLHS = new HashSet<>();
        for (RuleAndAction ra: rules)
            allLHS.add(ra.rule.lhs);
        // add leftable/reversable rules, if there are any such calls
        for (String s : new String[] { "leftable", "reversable" })
            if (allLHS.contains(s+"_anything"))
                rules.add(new RuleAndAction(new Rule(SafePrecedence.ATOM,
                        new Nonterminal(s+"_anything",null,0),null),"r=a;"));
        // add metaconcept rules
        if (allLHS.contains("metaconcept")) {
            rules.add(new RuleAndAction(new Rule("concept",
                   new Nonterminal("metaconcept_concept",null,0),null),"r=a;"));
        }
        // handle case where there are no concepts or metaconcepts, or no
        // leftable or reversable calls.
        for (String s : new String[] { "concept", "metaconcept",
                                       "leftable_anything",
                                       "reversable_anything" }) {
            if (!allLHS.contains(s)) {
                rules.add(new RuleAndAction(new Rule(s,
                   new Nonterminal("VOID",null,0),null),"r=null;"));
            }
        }
        // add parenthesization rule
        rules.add(new RuleAndAction(new Rule(SafePrecedence.ATOM,
            new Nonterminal("parenthesized_anything", null, 0), null), "r=a;"));

        String programName = program.toTitleCase();
        // emit as ANTLR v3 grammar
        writeFile("src/net/cscott/sdr/calls/lists/"+programName+"Grammar.g",
                EmitANTLRv3.emit(programName, rules));
        // emit as JSAPI grammar.
        writeFile("resources/net/cscott/sdr/recog/"+programName+".gram",
                EmitJSAPI.emit(programName, rules));
        // emit as Java source for writing completion engines
        EmitJava.INSTANCE.collect(program, rules);
        // emit trimmed pronunciation dictionary
        EmitDictionary.INSTANCE.collect(program, rules);
    }

    private static List<RuleAndAction> mkAction(Call c, SafePrecedence sp)
        throws EvaluationException {
        List<RuleAndAction> l = new ArrayList<>(2);
        for (Rule r : splitTopLevelAlt(c.getRule())) {
            // handle leftable/reversable
            if (r.options.contains(Rule.Option.LEFT) ||
                r.options.contains(Rule.Option.REVERSE)) {
                assert r.options.size()==1;
                String new_lhs = r.options.contains(Rule.Option.LEFT) ?
                    "leftable_anything" : "reversable_anything";
                r = new Rule(new_lhs, r.rhs, r.prec, r.options);
            }
            // handle concepts & supercalls
            if (r.options.contains(Rule.Option.CONCEPT) ||
                r.options.contains(Rule.Option.SUPERCALL)) {
                assert r.options.size()==1;
                r = transformConcept(r);
            }
            if (r.options.contains(Rule.Option.METACONCEPT)) {
                assert r.options.size()==1;
                r = transformMetaConcept(r);
            }
            if (!r.lhs.equals("anything")) {
                l.add(mkAction(c.getName(), c.getDefaultArguments(), r, r));
                continue;
            }
            // one rule for each form of an optional part
            for (Rule form : sp.expand(r))
                l.add(mkAction(c.getName(), c.getDefaultArguments(), form, r));
        }
        return l;
    }
    private static Rule transformConcept(Rule r) {
        Grm g = r.rhs;
        // spoken form should be ".... <anything>"; remove "<anything>"
        // and add to 'concept' production.
        if (g instanceof Grm.Concat c) {
            if (c.sequence.size() > 1) {
                Grm last = c.sequence.get(c.sequence.size()-1);
                if (last instanceof Grm.Nonterminal nt) {
                    if (nt.ruleName.equals("anything") &&
                        nt.param==highestNontermParam(r.rhs)) {
                        // okay! munge this production!
                        g = new Grm.Concat(c.sequence.subList
                                           (0, c.sequence.size()-1));
                        return new Rule("concept", g, r.prec, r.options);
                    }
                }
            }
        }
        System.err.println("WARNING: concept option ignored for "+g);
        return r;
    }
    private static Rule transformMetaConcept(Rule r) {
        Grm g = r.rhs;
        // spoken form should be ".... <concept> <anything>"; remove
        // "<concept> <anything>" and add to 'metaconcept' production.
        if (g instanceof Grm.Concat c) {
            if (c.sequence.size()>2) {
                Grm penult = c.sequence.get(c.sequence.size()-2);
                Grm last = c.sequence.get(c.sequence.size()-1);
                if (penult instanceof Grm.Nonterminal nt1 &&
                    last instanceof Grm.Nonterminal nt2) {
                    if (nt1.ruleName.equals("concept") && nt1.param==0 &&
                        nt2.ruleName.equals("anything") && nt2.param==1) {
                        // okay! munge this production!
                        g = new Grm.Concat(c.sequence.subList
                                           (0, c.sequence.size()-2));
                        return new Rule("metaconcept", g, r.prec);
                    }
                }
            }
        }
        System.err.println("WARNING: metaconcept option ignored for "+g);
        return r;
    }
    /** Make the action for {@code r}, a form of the rule {@code orig}
     *  which may have left out some of its optional parts. */
    private static RuleAndAction mkAction(String callName,
                                          List<Expr> defaultArgs, Rule r,
                                          Rule orig)
        throws EvaluationException {
        int numArgs = highestNontermParam(orig.rhs) + 1;
        NumberParams np = new NumberParams(r.rhs);
        StringBuilder sb = new StringBuilder();
        boolean isSuperCall =
            r.options.contains(Rule.Option.SUPERCALL) ||
            r.options.contains(Rule.Option.CONCEPT);
        if (numArgs == 0) {
            sb.append("r=Expr.literal(\"");
            sb.append(escapeJava(callName));
            sb.append("\");");
            return new RuleAndAction(r, sb.toString());
        } else if (isSuperCall) {
            // curry all but last option to make a 1-arg function
            sb.append("r=new Expr(\"_curry\",Expr.literal(\"");
            sb.append(escapeJava(callName));
            sb.append("\")");
        } else {
            sb.append("r=new Expr(\"");
            sb.append(escapeJava(callName));
            sb.append('\"');
        }
        // now args
        for (int i=0; i<numArgs; i++) {
            sb.append(',');
            String defaultValue = null;
            if (i<defaultArgs.size() && defaultArgs.get(i)!=null)
                defaultValue = "Expr.literal(\""+escapeJava
                    (defaultArgs.get(i).evaluate(String.class, null))+"\")";
            Integer order = np.paramToOrder.get(i);
            if (order == null) { // this form leaves the parameter out
                sb.append(defaultValue == null ? "null" : defaultValue);
                continue;
            }
            char v = (char)('a'+order);
            sb.append(v);
            if (defaultValue != null)
                sb.append("!=null?"+v+":"+defaultValue);
        }
        // done!
        if (isSuperCall) {
            sb.append(",new Expr(\"_arg\", Expr.literal(\"0\"))");
        }
        sb.append(");");
        return new RuleAndAction(r, sb.toString());
    }
    private static List<Rule> splitTopLevelAlt(Rule r) {
        List<Rule> l = new ArrayList<>(2);
        for (Grm g : splitTopLevelAlt(SimplifyGrm.simplify(r.rhs), new ArrayList<>(2)))
            l.add(new Rule(r.lhs, g, r.prec, r.options));
        return l;
    }
    private static List<Grm> splitTopLevelAlt(Grm g, List<Grm> l) {
        if (!(g instanceof Alt a))
            l.add(g);
        else for (Grm gg : a.alternates)
            splitTopLevelAlt(gg, l);
        return l; // for convenience.
    }
    private static int highestNontermParam(Grm g) {
        return g.accept(new GrmVisitor<>() {
            @Override
            public Integer visit(Alt alt) {
                int max=-1;
                for (Grm g : alt.alternates)
                    max=Math.max(max, g.accept(this));
                return max;
            }
            @Override
            public Integer visit(Concat concat) {
                int max=-1;
                for (Grm g : concat.sequence)
                    max=Math.max(max, g.accept(this));
                return max;
            }
            @Override
            public Integer visit(Mult mult) {
                return mult.operand.accept(this);
            }
            @Override
            public Integer visit(Nonterminal nonterm) {
                return nonterm.param;
            }
            @Override
            public Integer visit(Terminal term) {
                return -1;
            }
        });
    }
    private static String readFully(Reader r) throws IOException {
        StringBuilder sb = new StringBuilder();
        char buf[] = new char[4096];
        int n;
        while (true) {
            n = r.read(buf);
            if (n < 0) return sb.toString(); // done
            sb.append(buf, 0, n);
        }
    }

    public static void writeFile(String filename, String contents)
    throws IOException {
        File f = new File(filename);
        // only rewrite file if the contents would be different.
        try {
            if (f.exists() && f.length() == contents.length()) {
                // compare existing contents
                Reader r=new InputStreamReader(new FileInputStream(f), "UTF-8");
                try {
                    if (readFully(r).equals(contents)) {
                        System.err.println("Already up to date: "+filename);
                        return;
                    }
                } finally { r.close(); }
            }
        } catch (Throwable t) {
            /* ignore error during comparison; just write! */
        }
        System.err.println("Writing: "+filename);
        Writer fw = new OutputStreamWriter(new FileOutputStream(f), "UTF-8");
        fw.write(contents);
        fw.close();
    }
}
