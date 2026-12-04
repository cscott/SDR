package net.cscott.sdr.calls.transform;

import static net.cscott.sdr.calls.ast.Part.Divisibility.DIVISIBLE;
import static net.cscott.sdr.calls.ast.Part.Divisibility.INDETERMINATE;
import static net.cscott.sdr.calls.parser.AstTokenTypes.APPLY;

import java.util.ArrayList;
import java.util.List;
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
                apply.call.atom.equals("_anyone") ||
                apply.call.atom.equals("some tandem"))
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
        return partsLeft(c, c.accept(this, t), t);
    }
    /* What's left of the call keeps its parts (half of a four-part call
     * is two parts), so that "finish" can divide it again.  If we can't
     * count them it is one part. */
    private Part partsLeft(Comp c, Comp left, T t) {
        Fraction n;
        try {
            n = partsAfter(c.accept(new PartsCounter(ds), null), t);
        } catch (BadCallException ex) {
            n = Fraction.ONE;
        }
        if (n.compareTo(Fraction.ZERO) <= 0)
            n = Fraction.ONE; // "nothing" still takes up a part
        return partsOf(n, left);
    }
    /** A part made of {@code n} parts.  If {@code n} isn't whole (3/4 of
     *  a two-part call is one and a half parts) it can't be divided
     *  further, and its number of parts isn't well-defined; but the
     *  whole parts at its start still are: see {@link #dividedParts}. */
    static Part partsOf(Fraction n, Comp c) {
        if (n.getProperNumerator() != 0)
            return new Part(INDETERMINATE, n, c);
        return new Part(DIVISIBLE, n, c);
    }
    /** The number of parts in {@code sc}, if it is what's left of a part
     *  divided part-way through (see {@link #partsOf}); otherwise null. */
    Fraction dividedParts(SeqCall sc) {
        if (!sc.isIndeterminate() || !sc.parts().isConstant(Fraction.class))
            return null;
        try {
            Fraction n = sc.parts().evaluate(Fraction.class, ds);
            return n.getProperNumerator() != 0 ? n : null;
        } catch (EvaluationException e) {
            return null;
        }
    }
    /** The index of the one piece of {@code l} with parts, if the others
     *  have none (a blended adjustment, say); otherwise -1.  Such a Seq
     *  has the parts of that piece. */
    static int onlyPart(List<SeqCall> l, DanceState ds) {
        int only = -1;
        for (int i = 0; i < l.size(); i++) {
            SeqCall sc = l.get(i);
            if (!sc.isIndeterminate() && hasNoParts(sc, ds))
                continue;
            if (only >= 0) return -1;
            only = i;
        }
        return only;
    }
    /** The one call in {@code l}, if it is one call plus pieces with no
     *  parts; otherwise null.  Such a Seq has the parts of that call.
     *  This is a convenience for writing definitions: a call defined as
     *  exactly another call needn't say how many parts it has.  (Use an
     *  explicit part if you want it to have just one.) */
    static SeqCall onlyCall(List<SeqCall> l, DanceState ds) {
        int i = onlyPart(l, ds);
        return (i >= 0 && l.get(i).type == APPLY) ? l.get(i) : null;
    }
    /** Apply this transformation to the one piece of {@code s} with parts,
     *  at index {@code i} (see {@link #onlyPart}), keeping the pieces with
     *  no parts before it if this transformation keeps the start of the
     *  call, or else the ones after it. */
    Seq visitOnlyPart(Seq s, int i, boolean keepStart, T t) {
        List<SeqCall> l = new ArrayList<>(keepStart ?
                s.children.subList(0, i+1) :
                s.children.subList(i, s.children.size()));
        int j = keepStart ? i : 0;
        l.set(j, l.get(j).accept(this, t));
        return s.build(l);
    }
    private static boolean hasNoParts(SeqCall sc, DanceState ds) {
        try {
            return sc.parts().evaluate(Fraction.class, ds)
                .equals(Fraction.ZERO);
        } catch (EvaluationException e) {
            assert false : "bad call definition";
            return false;
        }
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
