# One call grammar: a Marpa parser, repairs, and a split speech grammar

Design notes, and the plan we are following.  Work starts again from
`main` (f21416e6).  The continuation machinery on the `call-continuations`
branch (`Scheduler`, `Reassociation`, `Anticipation`) is not carried
forward; it is still there for reference.

## The plan in brief

- **The `spoken:` rules are the source of truth.**  They are written as a
  dancer says them (`lines <c> thru`, `<c> and roll`, `explode and <c>`),
  and the grammar they make may be ambiguous.  Precedence is built into
  the grammar, in its "safe" form, which removes a parse only when
  another parse of the same words exists.  A rule's priority chooses
  between the parses precedence leaves, and a test checks that it
  always can.
- **A Marpa parser** (our own Java, following Kegler's paper) parses
  that grammar directly, and replaces ANTLR.
- **A continuation is parsed again from the start.**  When "and roll"
  comes after "trade", we parse "trade and roll".  Keeping the parser's
  state for "trade" and feeding it the new words would be faster, but it
  is only an optimization.
- **Repairs** are hand-written, square-dance-specific strategies.  They
  run only when the new parse doesn't fit what the dancers have already
  danced.
- **The split speech grammar is an optimization for voice.**  It is
  generated from the same rules and compiled into an FST for Vosk.  It
  lets the recognizer return a call as soon as one is complete, without
  waiting for an artificial end of utterance (a pause).  It is not where
  a call gets its meaning.

## The goal

The *speech* grammar should contain no continuations.  Given words
A B C D, if A B C is a call, the recognizer returns it after C, without
waiting to see whether the utterance ends there.  D is then heard as a
continuation of A B C, and we parse A B C D.

We check that every A B C D the parser accepts is a sequence of FST
utterances: FST(A B C), then FST(`<continuation>`, D).

Then `spoken:` rules can be written as a dancer says them
(`lines <c=anything> thru`, `<c=anything> and <n=number> cross`,
`explode and <c=anything>`), with no `...` markers and no grammar
conflicts.

## The rules today

A census of the `spoken:` rules (all programs):

| shape | rules | examples |
|---|---|---|
| words only | 558 | `trade the wave`, `hinge and trade` |
| prefix: `words <c>` | 63 | concepts, metaconcepts, supercalls, `as couples <c>`, `make a pass but <c>` |
| suffix: `<c> words` | 7 | `and roll`, `and spread`, `and sweep <f>`, `and cross`, `and individually roll`, `the difference`, `the k` |
| other | 7 | `<c> <times>`, `<sel> <c> (while the <sel> <c>)?`, `spin the windmill <c> (but ends circulate <n>)?`, `<sel> down the middle (and? <c>)?`, `the gamut (but <c>)?` |

The rules that were commented out, or never written, because of ANTLR
conflicts, and what the Marpa parser makes of each.  "Ambiguities" is
what the ambiguity check (below) finds with the rule turned on, and
"ANTLR" is what the safe-precedence ANTLR grammar does with it:

| rule | where | Marpa, ambiguities | ANTLR | status |
|---|---|---|---|---|
| `lines <c> thru` | c2.calls | none | builds, but "lines swing thru thru" is an error | waits for the switch |
| `<c> and <n> cross` | a1.calls | none | builds, same parses | could go in now |
| `change the <c>` as a SUPERCALL | c3b.calls | "change the centers the k": settled by priority 1 on `change the centers` | builds | **on** (2254c6f2) |
| `<a> and <b>`, at `[-30, -1]` | (none) | none: priority −1 settles "hinge and trade", "swing and mix", "trade and roll", "1/2 the alter and circulate" | runs out of memory | waits for the switch |
| `touch tone <f> by <c>`, wanted as `touch tone <c> by <f>` | c4.calls | not tried | not tried | |
| `<i> <j> <k> <l> quarter the deucey` | c3a.calls | none | fails to compile: the parser overflows the constant pool | waits for the switch |
| `explode and <c>`, at `[0, 1]` | plus.calls | without the priority, 4: "explode and roll", "explode and spread", "explode and sweep 1/4", and "do half of a explode and roll"; all dance the same either way | not rechecked | waits for the switch |
| `<c> chain thru`, at `[0, -1]` (`_chain thru(c)`) | a2.calls | without the priority, 112: "swing chain thru" is also `_chain thru(swing)` | builds, same parses | waits for the switch |

With all of them on, at those priorities, the check finds no
ambiguities at A1, A2, C2, C3A, Plus or C4.

115 call names start with words which are themselves a call: `trade` /
`trade the wave`, `swing` / `swing thru`, `roll` / `roll the wave`,
`explode` / `explode the wave`, `tag the line` / `tag the line in`,
`circle left` / `circle left half way`.

## Precedence and priority

Two mechanisms choose between the parses of an ambiguous call.

**Precedence** (`[-20]`, `[-10]` in a `spoken:` rule) decides how rules
*nest* when two parses use the same rules.  Higher levels bind tighter.
It is built into the grammar, by `SafePrecedence`, which both the ANTLR
grammars and the Marpa parser use.  The rule is Afroozeh et al.'s
*safe* precedence: a level removes a parse only when another parse of
the same words is left.  A rule is a *prefix* (`tandem <c>`), a *suffix*
(`<c> and roll`) or *closed*; an `<anything>` with words on both sides
accepts any call.
- A prefix inside a prefix is always allowed, whatever their levels:
  "do half of a tandem trade" has only one reading.
- A suffix at level s attaches above every prefix whose level is at
  least s, and inside the nearest one whose level is lower.  Ties
  attach outside.  So "do half of a tandem trade and roll" is
  `_half(tandem(and roll(trade)))`, and "tandem trade and individually
  roll" is `and individually roll(tandem(trade))`.
- Two suffixes in a row are always allowed: "trade and roll twice" is
  `_fractional(2, and roll(trade))`.
- An optional tail (`while the <sel> <c>`, `but ends circulate <n>`)
  goes to the outermost rule which can take it.

The rewrite makes the tree a function of the words, as far as
precedence can.  The grammar it makes is in the `SafePrecedence` class
comment.

**Priority** (`spoken: [prec, priority] ...`) chooses between parses
which split the same words into different rules.  Precedence can't
help there, because neither parse nests the rules the other way round:
- "heads down the middle and roll": the `and <c>` of `<sel> down the
  middle (and? <c>)?`, or the suffix `and roll`;
- "change the centers the k": the call `change the centers` and the
  suffix `the k`, or the supercall `change the` with "centers the k";
- "explode and roll": `explode and <c>`, or the suffix `and roll`;
- "swing chain thru": the call, or `<c> chain thru`;
- "trade and roll": the suffix, or a generic `<a> and <b>`.

In the Marpa parser each node of a parse scores its rule's priority
times the number of words it covers, and the parse with the highest
total wins.  So a rule with a positive priority takes as many words as
it can (`down the middle(HEAD, roll)`), and a negative priority makes
a generic rule (`<a> and <b>`, `<c> chain thru`) the last resort.  The
ANTLR grammar gets the same effect by putting the alternative with the
higher priority first.

Precedence still matters for the generic `and`: how `a and b and c`
chains is a question of nesting.  Safe precedence settles it, and the
check below finds no ties.

**The ambiguity check** (`marpa.Ambiguities`, a JUnit test) parses, for
each program, every call rule with "trade" in its slots, each of those
inside the precedence wrappers ("tandem %s", "%s twice", "%s and roll",
"centers %s while the ends trade", ...), and every call rule with each
of those in its first slot: 87,000 calls at C4.  It fails if a call's
best parses tie with different values, and prints them.  It checks each
program separately, because a priority added at a higher program can
hide a conflict at a lower one.  Without the priorities on `down the
middle` and `change the centers` it finds 8 conflicts; with them, none.

We may also use a pause in speech (written with a comma) to choose
between parses.  "Tandem trade, and roll" is `and roll(tandem(trade))`,
while "tandem, trade and roll" is `tandem(and roll(trade))`.  The pause
will probably be a token.  A continuation might count as one too:
"tandem trade ... and roll" could mean "tandem trade, and roll" if the
continuation comes late enough.

## Continuations: parse again, then repair

When a continuation arrives, we parse the whole call again, with the
continuation's words added.  If the new call fits what the dancers have
already danced (the path check: they danced the same thing up to the
moment the continuation arrived), it replaces the old one.

Dancers commit by time, not by words.  A continuation which arrives
before anyone has moved (arrival 0) passes the path check whatever it
is, so "trade ... the wave" becomes `trade the wave` even though the
dancers had heard `trade`.  The ranking still matters at arrival 0,
because every parse passes the check there: "trade and roll" could be
`and roll(trade)` or `trade; roll`, and the ranking picks the first.

When no parse of the new call fits, the **repair** strategies run.
- They are hand-written, square-dance-specific strategies.
- Repair doesn't replace parsing.  It runs only when the call parsed
  before the continuation and the call parsed with it (both full, valid
  parses) don't agree about what has been danced.
- Each strategy supplies a list of alternative calls, which may be
  empty.  Each alternative is checked against what has been danced, as
  the new parse was, and the first that fits replaces the call parsed
  before the continuation.
- If nothing fits, the dancers finish the call they were dancing, and
  the continuation is an error, scored like any other bad call.

Two examples:
- Before the continuation: "heads pass the ocean".  After: "heads pass
  the ocean while the sides u turn back".  Too late for the sides to
  start with the heads, so the repair offers the two calls in sequence:
  "heads pass the ocean; sides u turn back".
- A contrived one, to show a repair can offer more than one call.
  Suppose "cross chain" were a call meaning "cross chain thru" (it
  isn't, today).  Before: "cross chain".  After: "cross chain and roll".
  The repair offers "cross chain thru; roll" and "cross chain thru and
  roll".  They are equivalent: each adds the roll after the original
  call, so it takes more beats, but ends in the same formation.

## The parser

We replace ANTLR with a Marpa parser that interprets the natural,
unsplit grammar directly.

**Naming.**  We call it a Marpa parser because it follows Kegler's
paper, "Marpa, a practical general parser: the recognizer"
(arXiv:1910.08129), not just Earley (1970).  "Marpa" here means the
algorithm, in our own Java; we don't use libmarpa.  What the paper adds
to Earley:
- Leo's optimization, so unambiguous right recursion stays linear.
  (In our grammar it seldom applies: the suffix rules wait for
  `<anything>` wherever a prefix rule does.  Nested prefixes alone,
  `as couples as couples …`, are linear anyway, because their chain
  completes once, at the end.  Prefixes nested with suffixes are
  quadratic because the grammar is ambiguous there: each suffix can
  attach at any level.)
- Aycock and Horspool's handling of nullable symbols (`(and)? <c>`,
  `(while the <sel> <c>)?`).  We expand the optional parts into
  separate rules instead, so no symbol is nullable;
- the parse is complete after each word ("eagerness"), which is what
  completion and the complete and extendable flags need;
- the recognizer can be asked which words it expects next, and can be
  given a symbol it didn't read ("ruby slippers").

The paper covers only the recognizer.  Building the parse forest, the
ranking, and enumerating parses best first are ours.

**What we need from it:**
1. **All parses** of an ambiguous utterance, so the dance check and the
   ranking can choose among them.  We need to walk, rank and prune the
   alternatives, not to build them all at once.
2. **The state after each word:** is there a complete parse, and which
   words could come next?  That gives completion and the complete and
   extendable flags.  We don't have to be able to continue a parse
   later; parsing "A B C D" again after "A B C" is fine.
3. Java 21, on the server.  Completion moves to the server, so GWT no
   longer constrains the parser.

The grammar is about 700 rules and an utterance is under 20 words, so
speed hardly matters.  The parser also needs syntax error messages as
good as ANTLR's.

**What we gain:**
- "Change the centers the difference", the quarter-the-deucey numbers
  and "boys roll away" stop being build-time conflicts.  Where they are
  ambiguous, a priority chooses.
- No `k=13`, no generated `.g` files, no splitting of large productions.
- The grammar is data, built from the call lists when they're loaded.

### The candidates we considered

| | all parses | state after each word | grammar as data | cost |
|---|---|---|---|---|
| **ANTLR 3** (today) | no | no | no: generated `.g` files and Java | LL(k) conflicts |
| **ANTLR 4** | no: one alternative for each ambiguity | no; completion needs a library such as antlr4-c3 | partly: `ParserInterpreter`, without actions | handles direct left recursion and precedence |
| **libmarpa** | yes | yes | yes | C, with a Perl front end; no maintained Java binding |
| **Iguana** (GLL) | yes, as a shared forest | possible, not built in | yes | research code |
| **Rascal** (GLL) | yes, `amb` nodes; but its priority declarations remove parses, and we need them ranked | no: parses a whole string | partly: each grammar is turned into Java source and compiled | the Rascal runtime |
| **Marpa, our own Java** | yes | yes | yes | our own code, following the paper |

**What we take from Rascal**, as designs rather than a dependency:
- **The forest.**  Ours has the same shape as Rascal's `Tree`: nodes for
  rules, and `amb` nodes where words have more than one parse, shared
  between the parses.  The ranking walks it and picks one branch at
  each `amb`.
- **The meaning of priority.**  Rascal's priority and associativity
  declarations forbid certain parent/child pairs of rules (Afroozeh et
  al., "Safe specification of operator precedence rules", SLE 2013).
  Our precedence is the safe form of the same rule, built into the
  grammar.  Our priorities, unlike Rascal's, rank parses instead of
  removing them.
- **Possibly, ambiguity reports** on the call lists, offline.

## The speech grammar

The FST for Vosk (part 2, `explore/handoff/part2-recognizer-grammar.md`)
has two top rules, `<call>` and `<continuation>`.  We generate them by
cutting every `spoken:` rule after each `<anything>` that has more words
after it:

1. **Heads.**  The atoms, the prefix rules, and the first piece of every
   cut rule.  A head piece is *open* when what follows it is required
   (`lines <c>` must be followed by `thru`) and complete when it is
   optional (`<sel> <c>` may be followed by `while the ...`).
2. **Continuations.**  The pieces after the cuts: `and roll`, `the
   difference`, `<times>`, `while the <sel> <c>`, `but ends circulate
   <n>`, `thru` (from `lines <c> thru`), `by <f>` (from `touch tone <c>
   by <f>`), `and <n> cross`, and the generic `and <c>`.

A rule whose leading words are themselves a call is cut there too, so
`explode and <c>` is the head `explode` and the continuation `and <c>`.
The same goes for `hinge and trade`, `swing and mix`, `clover and <c>`,
`twist and <c>`, `buckle and <c>`, `transfer and <c>`, `open up and <c>`,
`quarter the alter and circulate` and `right and left thru and a quarter
more`.

The FST should reach an accepting state as soon as it can, so we don't
wait for an end-of-utterance pause.  As soon as it has heard a valid
utterance we can start dancing, knowing that a continuation can still
change the call.

**After the split, the speech grammar is exactly regular.**  In every
piece the only reference to `<anything>` is the last thing in it (`as
couples <c>`, `lines <c>`, `while the <sel> <c>`, `and <c>`), and the
other nonterminals (`<anyone>`, `<fraction>`, `<times>`, `<concept>`)
aren't recursive.  So the grammar is right-linear, and part 2's
relaxation of middle recursion isn't needed.  Parentheses and `;` are
typed, never spoken, and stay out of it.

**The utterance** is `<head> <continuation>*` (said without a pause:
"trade and roll") or `<continuation>+` (said after a pause: "... and
roll").

**Open heads.**  "lines shakedown" ends in `lines <c>`, which still needs
a `thru`.  The FST keeps count of the tails still owed, up to a bound,
which is still finite-state, so its final states are *complete* or
*open*.  "Lines swing thru" reaches both: `lines(swing)` then `thru` is
complete, `lines(swing thru)` is open.  Deeper nesting than the bound
("lines lines … thru thru") is accepted loosely, and the parser decides.

**The FST accepts more than the parser.**  It can't count `lines lines
lines … thru thru thru`, so it accepts any number of `thru`s.  We try to
keep it close to the parser's grammar anyway, to keep the recognizer's
perplexity down: for example, `thru` as a continuation only after
`lines` (or `swing`!) earlier in the call.  This is a wish, not a
requirement: we don't want to blow up the FST to get it.

**The test**, in Java, with no Vosk.  Run the FST on every transcript
call line, word by word.  It must accept every utterance the parser
accepts, and its complete and open status must match the parser's (up
to the nesting bound).  So every PMSD transcript also tests the speech
grammar.

## Completion

`CompletionEngine` (PMSD's tab completion, and `CallOracle` in the web
UI) walks the grammar `EmitJava` writes, from `start = <anything> <EOF>`.
It backtracks over the rules, and expands each loop once past the end of
the input.  The `_suffix*` loop is in that grammar, so "trade a" suggests
"trade and roll and roll", "trade and roll and spread" and so on.

The new completion:
- **What it walks.**  The parser's state after the input, or the split
  speech grammar.
- **Where a suggestion stops.**  At the first point past the input where
  the words are a complete call, or at a placeholder such as
  `<fraction>`, as today.
  - "lines swing" suggests "lines swing thru".
  - Once "lines swing thru" has been typed, the suggestions are the
    next step: "lines swing thru thru", "lines swing thru and roll", and
    so on.
  - Shortest first, so the limit cuts off the long ones.
- **Status.**  Each suggestion, and the input itself, is:
  - *complete*: some parse is a whole call, so the dancers may start;
  - *extendable*: more words could change the call.

  | words | complete | extendable |
  |---|---|---|
  | "lines shakedown" | no: waiting for `thru` | yes |
  | "lines swing thru" | yes: `lines thru(swing)` | yes: "thru" makes it `lines thru(swing thru)` |
  | "chain reaction" | yes | yes, by continuations only |

  This is also the voice endpointing signal: wait on "lines shakedown",
  start on "lines swing thru".
- **Filtering by formation.**  A complete suggestion parses to a call,
  so we can dance it from the current formation and drop it if that
  fails.  Suggestions ending in a placeholder aren't filtered unless we
  fill in the default argument.  Cache the results per formation and
  text, and filter while iterating, so a request for 50 keeps going
  until it has 50.  Completion moves to the server, beside the dance
  engine, and the web UI asks the server for suggestions.

## Steps

1. **The Marpa parser.**  Build the grammar from the call lists when they
   are loaded, with the same actions as the ANTLR grammar.  Precedence
   is in the grammar, and priority ranks the parses.  Run it beside
   ANTLR on `parse-1`, `parse-2`, `parse-3` and every call line in the
   transcript tests, and report where they differ.  Nothing changes for
   users.

   Done.  `marpa.Compare` finds no differences and no ties on the 2,477
   transcript calls, nor on 64,197 calls it generates from the call
   rules, apart from the known ANTLR bug below.  The ambiguity check
   finds none at any program.

   The new parser differs from the ANTLR one on purpose in two ways:
   - It does not fix ANTLR's bugs to match it.  "Three and a half
     times" is 3 1/2 times; `antlr-v3.skel` dropped the fraction.  The
     comparison reports these as known ANTLR bugs.
   - Words need spaces between them.  The ANTLR lexer read "crossfire"
     as "cross fire"; the transcripts now say "cross fire".
2. **Switch.**  `CallDB.parse` uses the Marpa parser.  Retire the ANTLR
   grammars and `EmitANTLRv3`.
3. **Re-enable the disabled rules** one at a time, at the priorities in
   the table above, and put the natural
   spoken forms back in the transcript tests that work around them (for
   example "lines diamond circulate thru" and "explode and square thru
   3").  Some of the workarounds are missing definitions, not parsing
   problems ("split counter …", "… yellow bricking …", "scatter scoot
   …").
4. **Continuations in PMSD** (`...` lines): parse again, the path check,
   then the repairs.  Start with the repair for "while the others".
5. **The split speech grammar**, its FST, and the coverage test.
6. **Completion** from the parser: stop at the next complete point,
   mark complete and extendable, filter by formation, then move it to
   the server.
