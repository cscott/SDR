package net.cscott.sdr.calls.lists;

import java.util.Collections;
import java.util.List;

import net.cscott.sdr.calls.Call;
import net.cscott.sdr.calls.Program;
import net.cscott.sdr.calls.ast.Expr;

/**
 * The <code>A2List</code> class contains complex call
 * and concept definitions which are on the 'A2' program.
 * Note that "simple" calls and concepts are defined in
 * the resource file at
 * <a href="doc-files/a2.calls"><code>net/cscott/sdr/calls/lists/a2.calls</code></a>;
 * this class contains only those definitions for which an
 * executable component is required.
 * @author C. Scott Ananian
 */
public abstract class A2List {
    // hide constructor.
    private A2List() { }

    private static abstract class A2Call extends Call {
        private final String name;
        A2Call(String name) { this.name = name; }
        @Override
        public final String getName() { return name; }
        @Override
        public final Program getProgram() { return Program.A2; }
        @Override
        public List<Expr> getDefaultArguments() {
            return Collections.emptyList();
        }
    }
}
