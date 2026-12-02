package net.cscott.sdr.calls.transform;

import static net.cscott.sdr.calls.ast.Part.Divisibility.DIVISIBLE;
import static net.cscott.sdr.calls.parser.AstTokenTypes.APPLY;

import java.util.ArrayList;
import java.util.Set;

import net.cscott.sdr.calls.BadCallException;
import net.cscott.sdr.calls.DanceState;
import net.cscott.sdr.calls.Evaluator;
import net.cscott.sdr.calls.ExprFunc.EvaluationException;
import net.cscott.sdr.calls.ast.Apply;
import net.cscott.sdr.calls.ast.Comp;
import net.cscott.sdr.calls.ast.Expr;
import net.cscott.sdr.calls.ast.Part;
import net.cscott.sdr.calls.ast.Seq;
import net.cscott.sdr.calls.ast.SeqCall;
import net.cscott.sdr.util.Fraction;

/**
 * Helper for transformations which treat separate parts of a call,
 * like {@link Fractional}, {@link Finish}, and {@link LikeA}.
 * @author C. Scott Ananian
 */
public class PartsVisitor<T> extends TransformVisitor<T> {
    final String conceptName;
    final Set<String> safeConcepts;
    final DanceState ds;
    PartsVisitor(String conceptName, Set<String> safeConcepts, DanceState ds) {
        this.conceptName = conceptName;
        this.safeConcepts = safeConcepts;
        this.ds = ds;
    }
    Expr applyConcept(T t, Expr... args) {
        /* override if you need to use the closure argument 't' */
        return new Expr(conceptName, args);
    };

    /* (non-Javadoc)
     * @see net.cscott.sdr.calls.transform.TransformVisitor#visit(net.cscott.sdr.calls.ast.Apply, java.lang.Object)
     */
    @Override
    public SeqCall visit(Apply apply, T t) {
        // _fractional(1, x) is just x: look through it for x's parts
        if ((apply.call.atom.equals("_fractional") ||
             apply.call.atom.equals("_fractional internal")) &&
            isOne(apply.call.args.get(0)))
            return new Apply(apply.call.args.get(1)).accept(this, t);
        // optimization: some concepts are safe to hoist this concept thru
        if (safeConcepts.contains(apply.call.atom)) {
            if (apply.call.atom.equals("_blend first internal") ||
                apply.call.atom.equals("_blend last internal")) {
                // if these are safe, hoist concept thru
                return new Apply
                    (new Expr(apply.call.atom, applyConcept
                              (t, new Expr("and", apply.call.args))));
            }
            if (apply.call.atom.equals("_with designated") ||
                apply.call.atom.equals("_anyone"))
                // two args, subcall is last one
                return new Apply
                    (new Expr(apply.call.atom, apply.call.args.get(0),
                              applyConcept(t, apply.call.args.get(1))));
            if (apply.call.atom.equals("_quasi concentric") ||
                apply.call.atom.equals("_o concentric") ||
                apply.call.atom.equals("_concentric") ||
                apply.call.atom.equals("_cross concentric"))
                // two args, apply to each
                return new Apply
                    (new Expr(apply.call.atom,
                              applyConcept(t, apply.call.args.get(0)),
                              applyConcept(t, apply.call.args.get(1))));
            if (apply.call.atom.equals("left") && apply.call.args.size()>1)
                // second arg is optional and just a placeholder
                return new Apply
                    (new Expr(apply.call.atom,
                              applyConcept(t, apply.call.args.get(0)),
                              apply.call.args.get(1)));
            assert apply.call.args.size()==1;
            return new Apply(new Expr(apply.call.atom,
                                      applyConcept(t, apply.call.args.get(0))));
        }
        // handle _blend first and _blend last specially
        // XXX not always correct!  timing may change
        if (apply.call.atom.equals("_blend first internal") ||
            apply.call.atom.equals("_blend last internal")) {
            return new Apply(new Expr("and", apply.call.args))
                .accept(this, t);
        }
        // okay, we have to expand the call in order to fractionalize the
        // contents.
        Evaluator e = apply.evaluator(ds);
        if (!e.hasSimpleExpansion())
            throw new BadCallException("Can't expand complex concept to find parts: "+apply);
        // okay, this concept can be simply expanded...
        Comp c = e.simpleExpansion();
        return new Part(DIVISIBLE, partsLeft(c, t), c.accept(this, t));
    }
    /* What's left of the call keeps its parts (half of a four-part call
     * is two parts), so that "finish" can divide it again.  If we can't
     * count them, or they don't come out whole, it is one part. */
    private Fraction partsLeft(Comp c, T t) {
        Fraction n;
        try {
            n = partsAfter(c.accept(new PartsCounter(ds), null), t);
        } catch (BadCallException ex) {
            return Fraction.ONE;
        }
        if (n.compareTo(Fraction.ONE) < 0 || n.getProperNumerator() != 0)
            return Fraction.ONE;
        return n;
    }
    /** How many parts are left of a call with {@code n} parts after this
     *  transformation; override if it isn't one. */
    Fraction partsAfter(Fraction n, T t) {
        return Fraction.ONE;
    }
    private boolean isOne(Expr e) {
        try {
            return e.evaluate(Fraction.class, ds).equals(Fraction.ONE);
        } catch (EvaluationException ex) {
            return false;
        }
    }
    /* The partial() condition is true in the calls we divide. */
    @Override
    public Expr visit(Expr e, T t) {
        if (e.atom.equals("partial"))
            return new Expr("true");
        return super.visit(e, t);
    }
    // useful utility: desugar "and" concept to expose parts
    protected static Seq desugarAnd(Seq s) {
        // desugar 'and' pseudo-concept into parts
        ArrayList<SeqCall> nChildren = new ArrayList<>(s.children.size());
        for (SeqCall sc: s.children) {
            if (sc.type==APPLY) {
                Expr call = ((Apply)sc).call;
                if (call.atom.equals("and")) {
                    for (Expr arg: call.args) {
                        nChildren.add(new Apply(arg));
                    }
                    continue;
                }
            }
            nChildren.add(sc);
        }
        return s.build(nChildren);
    }
}
