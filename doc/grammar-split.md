# One call grammar: continuations, repairs, and a split speech grammar

The plan for the work still to do on the call grammar.  The Marpa
parser (`net.cscott.sdr.calls.marpa`) parses calls with one grammar,
built from the `spoken:` rules as a dancer says them, with precedence
built in (`grm.SafePrecedence`) and priorities ranking what precedence
leaves; the class comments describe it.  The continuation machinery on
the `call-continuations` branch (`Scheduler`, `Reassociation`,
`Anticipation`) is not carried forward; it is still there for
reference.

## The plan in brief

- **The `spoken:` rules are the source of truth**, for the parser, the
  speech grammar and completion.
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

A pause (a comma) is a one-sided parenthesis to the parser: "tandem
trade, and roll" is `and roll(tandem(trade))`.  A continuation might
count as a pause too: "tandem trade ... and roll" could mean "tandem
trade, and roll" if the continuation comes late enough.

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

## The speech grammar

A census of the `spoken:` rules (all programs), by where they refer to
`<anything>`:

| shape | rules | examples |
|---|---|---|
| words only | 558 | `trade the wave`, `hinge and trade` |
| prefix: `words <c>` | 63 | concepts, metaconcepts, supercalls, `as couples <c>`, `make a pass but <c>` |
| suffix: `<c> words` | 7 | `and roll`, `and spread`, `and sweep <f>`, `and cross`, `and individually roll`, `the difference`, `the k` |
| other | 7 | `<c> <times>`, `<sel> <c> (while the <sel> <c>)?`, `spin the windmill <c> (but ends circulate <n>)?`, `<sel> down the middle (and? <c>)?`, `the gamut (but <c>)?` |

Rules added since the census was taken: `lines <c> thru`,
`<c> and <n> cross`, `explode and <c>`, `<c> chain thru`,
`<i> <j> <k> <l> quarter the deucey` and the generic `<a> and <b>`.

115 call names start with words which are themselves a call: `trade` /
`trade the wave`, `swing` / `swing thru`, `roll` / `roll the wave`,
`explode` / `explode the wave`, `tag the line` / `tag the line in`,
`circle left` / `circle left half way`.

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
the input.  The suffix loops are in that grammar, so "trade a" suggests
"trade and roll and roll", "trade and roll and spread" and so on.  The
grammar is ambiguous, so it skips completions it has already returned.

The new completion:
- **What it walks.**  The parser's state after the input
  (`Recognizer.complete` and `Recognizer.expected`), or the split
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
  engine (GWT no longer constrains the parser), and the web UI asks the
  server for suggestions.

## Steps

1. **`touch tone`.**  The supercall is written `touch tone <f> by <c>`
   (`_touch tone` in c4.calls), but is said `touch tone <c> by <f>`
   ("touch tone shazam by 1/2").  Write it as it is said, and run the
   ambiguity check (`marpa.Ambiguities`).
2. **Continuations in PMSD** (`...` lines): parse again, the path check,
   then the repairs.  Start with the repair for "while the others".
3. **The split speech grammar**, its FST, and the coverage test.
4. **Completion** from the parser: stop at the next complete point,
   mark complete and extendable, filter by formation, then move it to
   the server.
5. **Some transcript workarounds are missing definitions**, not parsing
   problems: "split counter …", "… yellow bricking …", "scatter scoot
   …".  Define those calls, and put the natural forms back.
