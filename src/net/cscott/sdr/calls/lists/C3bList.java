package net.cscott.sdr.calls.lists;

import java.util.Collections;
import java.util.List;

import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Expr;

/**
 * The <code>C3bList</code> class contains complex call
 * and concept definitions which are on the 'C3B' program.
 * Note that "simple" calls and concepts are defined in
 * the resource file at
 * <a href="doc-files/c3b.calls"><code>net/cscott/sdr/calls/lists/c3b.calls</code></a>;
 * this class contains only those definitions for which an
 * executable component is required.
 * @author C. Scott Ananian
 */
public abstract class C3bList {
    // hide constructor.
    private C3bList() { }

    private static abstract class C3BCall extends Call {
        private final String name;
        C3BCall(String name) { this.name = name; }
        @Override
        public final String getName() { return name; }
        @Override
        public final Program getProgram() { return Program.C3B; }
        @Override
        public List<Expr> getDefaultArguments() {
            return Collections.emptyList();
        }
    }
}
