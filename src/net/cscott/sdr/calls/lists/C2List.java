package net.cscott.sdr.calls.lists;

import java.util.Collections;
import java.util.List;

import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Expr;

/**
 * The <code>C2List</code> class contains complex call
 * and concept definitions which are on the 'C2' program.
 * Note that "simple" calls and concepts are defined in
 * the resource file at
 * <a href="doc-files/c2.calls"><code>net/cscott/sdr/calls/lists/c2.calls</code></a>;
 * this class contains only those definitions for which an
 * executable component is required.
 * @author C. Scott Ananian
 */
public abstract class C2List {
    // hide constructor.
    private C2List() { }

    private static abstract class C2Call extends Call {
        private final String name;
        C2Call(String name) { this.name = name; }
        @Override
        public final String getName() { return name; }
        @Override
        public final Program getProgram() { return Program.C2; }
        @Override
        public List<Expr> getDefaultArguments() {
            return Collections.emptyList();
        }
    }
}
