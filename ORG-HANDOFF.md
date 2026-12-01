# Call-file pretty printer and organizer: handoff notes

**Do not merge.** These are working notes for whoever continues this work.
They describe what has been built, how it behaves, and what remains to be
done.

## Goal

Keep the call definition files (`resources/net/cscott/sdr/calls/lists/*.calls`)
uniformly formatted and sorted:

* every definition printed in one canonical style;
* every public call in the program file of the CALLERLAB list it is on, under
  a generated header for its list item, in list order;
* every helper next to the call(s) that use it, or in a shared file;
* the order and placement driven by checked-in transcriptions of the program
  lists, so that reorganizing for a new list is a manifest edit plus one run
  of the organizer.

The end state is a build check: `ant test` fails if any call file isn't
formatted and organized, and a companion target rewrites them.

## The Gerrit chain

On top of the call-definition improvements (base `bbb51c9`), as of patch set
5 of change 5, plus the manifest tweaks on the GitHub branch
`manifest-tweaks`:

| Commit | Change-Id |
|---|---|
| BuildGrammars: allow a program with no leftable or reversable calls | `Idd75303cfba53cb8a1a1550f1af70fbc3772505e` |
| Preserve comments in call files and attach them to the parse tree | `I7ab9cacb3dfa5842d1eae42a300957b08d54ae96` |
| Add a pretty printer for call definition files | `Ie409d2f6fb6766d15f67e97047c80226e72d3e73` |
| Add CallFileOrganizer, to order call definitions by the program lists | `I2e1de746140f76a6291db76a9fa60ca9f5bd1c47` |
| Add draft program-list manifests for the call-file pretty printer | `I8735216973b08b518aeaa687c85976a181a347be` |

None of these commits changes a `.calls` file.  The migration (actually
reorganizing the files) is a separate, later change; see "Remaining work".

Gerrit (`gerrit.cscott.net`) mirrors patch sets to GitHub as branches named
`gerrit/changes/NN/N/P`.  A sandboxed session may not be able to reach
Gerrit directly, but can fetch those branches from GitHub.

## Components

All in `src/net/cscott/sdr/calls/parser/` unless noted.

### Comment preservation

* **`CallFile.g` (`IndentProcessor`).**  The indent processor used to drop
  hidden-channel tokens before the parser saw them, so comments were lost.
  It now records every `COMMENT` token, and every run of blank lines, in
  `comments`, along with the first token and visual (tab-expanded)
  indentation of each logical line.  The token stream the parser sees is
  unchanged.
* **`Comment`.**  One recorded comment: its token, whether it trails code on
  the same line, and its visual column.  A run of blank lines is a "blank"
  comment whose token is a `WSNL` holding the newlines (`isBlank()`,
  `getBlankLines()`).
* **`CommentedTree`, `CommentedTreeAdaptor`.**  A `CommonTree` with
  `leading`, `trailing` and `dangling` comment lists, and the adaptor which
  makes `CallFileParser` build them.  `dupNode()` deliberately doesn't copy
  comments, so a node duplicated by a rewrite can't print a comment twice.
  `CommentedTree.commentsOf(node)` is safe on any node.
* **`CommentAttacher`.**  Attaches the recorded comments to *anchor* nodes:
  nodes whose token begins a logical line (in practice, clause keywords).
  * A comment after code on its line is a **trailing** comment of that
    line's clause (on a `\` continuation line, the clause it continues).
  * A comment on its own line is a **leading** comment of the next clause,
    unless it is indented deeper than that clause and at the indentation of a
    block which is closing; then it is a **dangling** (end-of-block) comment
    of that block.  Only anchors with child clauses count as blocks.
  * A blank run directly followed by a comment on a line of its own goes with
    that comment; otherwise it leads the next clause.
  * Anything after the last clause dangles from the root.
  * `parseCalllist(parser)` builds the commented tree and attaches comments.
    `CallFileBuilder.parseCalllist` uses it, so tree-grammar rules can read
    comments with `CommentedTree.commentsOf($label)`; this could later carry
    documentation or doctests into the call AST.
  * To give them anchors, the `IF` nodes for `condition:` and `ends in:` now
    take their source position from the keyword (`IF[$CONDITION, "IF"]`).

### `CallFilePrinter`

Prints a commented tree back to text.  `java ...CallFilePrinter [--check |
--write] file...` prints to stdout, rewrites in place, or lists unformatted
files (exit status 1).

Canonical style (chosen as the majority usage in the existing files):

* two spaces per indentation level; one blank line before each `def:`; runs
  of blank lines collapsed to one;
* `, ` separators; `def: foo(a, b=1)`;
* `prim:` omits the default `1/4` turn amount; `part:` is bare for one part;
* the body of `in:`, `condition:` and `ends in:` stays at the restriction's
  indentation (it applies to the rest of the block); bodies of `from:`,
  `select:` and `part:` are indented;
* `2x4`, `1x8`, `4s` are printed without a space (they lex as a number then a
  word, so the tree doesn't record the space);
* words which aren't plain identifiers are quoted and escaped.

Wrapping: code is kept within 78 columns plus ` \`.  A broken list uses a
hanging indent of 4 per nesting level.  **Call arguments** (any parenthesized
argument list) go one per line, breaking right after the `(`; **other lists**
(the formations in `from:`, the fields of `prim:`, the parts of a `spoken:`
rule, a condition's expression and message) are filled.  A list that fits on
its line is never broken, at any nesting level.

Comments: leading comments are re-indented to their clause; trailing
comments go at the end of the clause's last line, aligned within runs of
consecutive commented lines; dangling comments sit at the indentation of the
block they end.  Headers generated by the organizer (starting `/* ==`) get
two blank lines before them.

Guarantees, checked on all ten call files: reparsing the output gives a
structurally identical tree (compare type and text recursively;
`toStringTree()` can't tell `"a b"` from `a b`), every comment is printed
exactly once, and printing is idempotent.  The first print of a hand-written
file may move some comments to the standard positions above; for example,
own-line comments aligned far to the right become ordinary leading comments.

### Manifests: `resources/net/cscott/sdr/calls/lists/*.list`

One per program file except `basic.calls`.  Sources:

* CALLERLAB (New) Mainstream, (New) Plus and (New) Advanced (A1 and A2
  columns) lists, effective 2026-09-01;
* CALLERLAB C-1 and C-2 lists of 2024-08-30, C-3A list of 2024-09-01;
* the C-3B list of January 2025;
* there is no official C-4 list, so `c4.list` follows Richard Tuck's C-4
  teach order (<https://www.krubow.com/Recordings/tuckc4class2011.html>),
  with its lessons as `[1.1]`-style sections.

Syntax (also documented at the top of each manifest):

* an unindented line is a list item; an indented line is a sub-item;
* `[...]` starts a section (groups items, holds no definitions);
* `= name` puts the definition `name` under the heading above it;
* `#` starts a comment.

Default rule, so that most definitions need no entry: a definition belongs to
a heading if its name (ignoring a leading `_`) matches one of the heading's
names.  To get a heading's names, ignore numbering, parenthesized text, and a
trailing `Family`, `Concept` or `Formation / Concept`; split at ` / `; and
compare case-insensitively, reading `&` as `and`.  Headings containing `<` or
`|` have no default names.  The first matching heading wins, in program order
(mainstream, plus, a1, ..., c4).  An explicit `=` entry overrides the
default.

Conventions:

* a call which is a special case at a low level and generalized at a higher
  one is defined at the **lowest** level which uses it (its grammar entry must
  exist there), typically with a `condition:` restricting the low-level uses.
  Example: the generic `track` is under Plus "Track 2", not C-1 "Track (0, 1,
  2, 3, 4)";
* explicit entries for calls defined in Java (`as couples`, `siamese`,
  `tandem`, `mirror`, `slim down`) are documentation only; the organizer
  notes that they aren't in any call file.

State: drafts from heuristic matching, then hand-corrected.  215 explicit
entries; 60 are still marked `# ?` for review (26 mainstream, 14 a2, 9 c4, 4
c3a, 2 a1, 2 c3b, 1 each plus, c1, c2).

### `CallFileOrganizer`

`java ...CallFileOrganizer [--report | --write | --check] <lists directory>`.

* Reads the ten call files and the manifests.  A definition is **public** if
  it has a `spoken:` rule or its name doesn't start with `_`; otherwise it is
  a **helper**.  References are the `EXPR` heads naming a defined call.
* A public definition goes under its manifest heading, in that manifest's
  program file.  One on no list stays in its file, in a trailing section.
* A helper's **owners** are the public definitions which reach it through
  helpers only.  Placement:
  1. one owner: right after its owner (and the owner's earlier helpers);
  2. all owners under one list item: at the end of that item;
  3. all owners in one program (and all listed): at the end of that program's
     file;
  4. otherwise, including any owner on no list: `basic.calls`;
  5. no owners: stays in its file, in a trailing section.
  Within each group a definition precedes the helpers it uses, which are
  otherwise in order of first use (Kahn's algorithm with depth-first preorder
  priority).
* Within an item: definitions matching the heading's names (in name order),
  then explicit entries (manifest order), then any others in current order.
* `basic.calls` has no manifest.  CALLERLAB removed Basic in the 2026
  reorganization, so it holds shared helpers and spoken calls on no list.
* Each item gets a generated header, regenerated every run:
  `/* == 42. Tag the Line Family ==` with ` *    a. ...` sub-item lines, or a
  one-line `/* == Item == */`; sections get `/* ==== 1.1 ==== */`; trailing
  sections get titled headers.
* Dropped as legacy headers (listed by `--report`): `// callerlab #N: ...`
  lines, the `/* ... */` and `/* .... */` separators, `/* concepts */`, block
  comments whose every line is a manifest heading or lesson number, and
  `// XXX DEFINE ME...` notes directly under a dropped header.  Every other
  comment travels with its definition.

Measured on patch set 5 with the manifest tweaks: all 1,018 definitions kept
with identical parse trees, 295 change file, exactly the 109 legacy comments
dropped, and a second run changes nothing.

### `BuildGrammars` (in `calls/grm/`)

A program with no `LEFTABLE` or `REVERSABLE` calls used to produce a grammar
referring to undefined rules.  It now offers `<leftable_anything>` and
`<reversable_anything>` only when there are such calls, and otherwise defines
them as `VOID`.  Generated grammars for the current files are unchanged.
This matters once Basic is emptied of list calls.

## Remaining work

1. **Review the manifests.**  Resolve the 60 `# ?` entries.  Run
   `CallFileOrganizer --report` and read the trailing "not on the list"
   sections of a trial run: some entries there may just need an explicit
   `=` (headings with `<placeholder>`s never match by default).  Currently
   unlisted and probably correctly so: `ends divide`; `dodge circulate`,
   `roll the line` (not in the C-4 teach order); `_forward 1/2`,
   `_back 1/2`, `_fractional`, `_half`.

2. **Small source edits before migrating.**
   * `basic.calls` opens with `// prim is <over,forward>; always dancer
     relative`, attached to `nothing`; move it above `program:` so it stays
     at the top of the file.
   * `// XXX DEFINE ME: "gents or ladies backtrack"` sits in front of
     `courtesy turn` and will stay with it; move it next to the Backtrack
     item's definitions (or delete it: the manifest shows Backtrack variants
     which have no definition).

3. **The migration change.**  Run `CallFileOrganizer --write` on the lists
   directory and commit the result together with the fallout.  Measured on
   patch set 5 (run `ant clean` first; see "Pitfalls"):
   * 13 doctests fail, all because calls changed program:
     * program labels change, e.g. `square thru[basic]` is now
       `[mainstream]` (CallDB and others);
     * doctests which parse at `Program.BASIC` (CallDB, Evaluator,
       Fractional, Finish, PartsCounter, the `calls` and `calls.transform`
       package docs) use calls no longer at Basic: `pass thru`,
       `double pass thru`, `couples trade`, `square thru 3 1/2`, `do one
       half of a trade`.  Switch them to `Program.MAINSTREAM`;
     * `CompletionEngine`: `triple trade` (and variants) now completes at
       Plus, because the new Plus list moved it down from A1;
   * dance tests: `extend-level` (runs at Basic) newly fails, and
     `timing-basic` fails at line 9 instead of 5.
   * Decide whether the Java calls in `BasicList.java` move to Mainstream.
     They all get their program from one line
     (`getProgram() { return Program.BASIC; }`), including the spoken `left`,
     `reverse` and `do half of`.
   * Consider whether `Program.BASIC` itself should go away eventually; for
     now `basic.calls` keeps `program: basic` so its spoken calls are
     available at every program.

4. **Build integration** (the goal).  Mirror the existing
   `check-style`/`fix-style` pair in `build.xml`:

   ```xml
   <property name="lists_dir"
             value="${resources_dir}/net/cscott/sdr/calls/lists"/>
   <!-- call files must be formatted and ordered by their manifests -->
   <target name="check-calls" depends="compile.base"
           description="Check that the call files are organized">
     <java classname="net.cscott.sdr.calls.parser.CallFileOrganizer"
           fork="true" failonerror="true">
       <classpath><path refid="classpath.path"/></classpath>
       <arg value="--check"/>
       <arg value="${lists_dir}"/>
     </java>
   </target>
   <target name="fix-calls" depends="compile.base"
           description="Format and organize the call files">
     <java classname="net.cscott.sdr.calls.parser.CallFileOrganizer"
           fork="true" failonerror="true">
       <classpath><path refid="classpath.path"/></classpath>
       <arg value="--write"/>
       <arg value="${lists_dir}"/>
     </java>
   </target>
   ```

   and make `test` depend on `check-style,check-calls,quickdoc,run.junit`.
   Notes:
   * `compile.base` builds the parser and these classes; the organizer
     doesn't need the generated grammars, so it can run before
     `compile.grm`.
   * `classpath.path` already includes `${classes_dir}` and the libraries
     (it's what the other `java` tasks use).
   * `--check` prints the files which would change; a friendlier failure
     message ("run `ant fix-calls`") would help.
   * Only add `check-calls` to `test` in or after the migration change;
     before it, every file fails the check.
   * The organizer also reformats; `CallFilePrinter --check` alone is a
     weaker check if ordering ever needs to be relaxed.

5. **Possible improvements.**
   * Pins for helpers referenced only from Java (e.g. `_attract` from
     `ChoreoEngine`, `_roll`, `_designees run`), so they can be placed
     deliberately rather than in the "not used by any call" section.
   * Let the organizer know the Java-defined call names, so explicit entries
     for them aren't reported.
   * The `/* ==` header convention is shared by the printer (two blank lines)
     and the organizer through `CallFileOrganizer.GENERATED`.
   * Teach the printer to wrap long `spoken:` alternatives inside
     parentheses (only top-level alternatives and sequences break today).

## Pitfalls

* **Stale classes.**  `ant` doesn't delete class files for classes or
  generated parser DFAs which no longer exist, and the JUnit stage then fails
  without a useful message.  Run `ant clean` (or delete `bin/net`) after
  changing generated grammars or removing classes, e.g. before and after
  testing a migration.
* **Doctests in Javadoc** (jdoctest/Rhino): an expected output line can't
  contain `*/` (it ends the comment, and HTML entities aren't decoded), so
  tests print comment ends as `* /`; blank output lines end the expected
  output, so tests mark them with a `show()` helper; each `@doc.test` is a
  separate scope; end a statement with `; undefined` to suppress echoing
  its value.
* **Grammar syntax.**  A block can't mix kinds of pieces: `from:` options
  can't be followed by a `condition:` at the same level.  `\` followed by a
  newline is hidden whitespace and is legal between any two tokens.
* **`toStringTree()` is ambiguous** for comparing parse trees (word
  boundaries inside `ITEM`s are lost); compare node type and text
  recursively instead.
