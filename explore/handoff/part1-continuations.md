# Handoff, part 1: continuations, `...` and reassociation (Java)

For an agent starting cold.  Read [`../PLAN.md`](../PLAN.md) first; it
says how this fits with the rest.  This part is Java only: no audio, no
Rust.

**Branch:** a new branch from `main` (say `call-continuations`), not
`engine-exploration`.  This file lives on `engine-exploration`.

## Why

A real caller *leads* the dancers: the next call comes while they are
still dancing the last one.  Suffixes come late on purpose.  The caller
says "chain reaction", and adds "and roll" only near the end of it, so
the dancers need not remember it from the start.  So the game will
hear a call and its suffix as two utterances, and must put them back
together.  Speech recognition gets simpler too (see `PLAN.md`).

Two times matter:
- The **choreography commit**: when the dancers run out of material.
  Until then a pending call can still change.
- After it, a change is still allowed if it changes **nothing the
  dancers have already done** (been shown).  This is the grace.

## The notation: `...` in PMSD lines

Transcript tests (`resources/net/cscott/sdr/tests/`, run by `PMSD`)
gain one notation:

```
sdr> as couples trade ... and roll ... and roll
```

- PMSD splits the line on `...` *before* parsing.  (Today the whole
  line, `;` included, goes to `CallDB.parse`; `;` is part of the call
  grammar.)  Don't use the word `delay`: DELAY is a C4 concept, to be
  added to the grammar later.
- The first piece is parsed and starts dancing.
- Each later piece is a separate utterance.  It arrives **one beat
  before everything committed so far would finish**, including earlier
  amendments.  In the example, the second "and roll" arrives just
  before the first one completes.  No beat numbers: they would be
  noise.
- The formation is printed once, after the whole line, as now.
- Suggested: also print the call as it was reassociated, with
  `Apply.toShortString()` (e.g. `_roll(as couples(trade))` against
  `as couples(_roll(trade))`).  Two readings can end in the same
  formation; the call text makes a failure obvious.  Ask Scott whether
  he wants that in every `...` test or behind a switch.

## Reassociation

For a continuation `C` arriving after a pending or dancing call `P`:

1. **Candidates**, in this order:
   1. **Re-parse the joined text** `P C` (without `...`).  This gives
      the grammar's own reading, precedence included.  It also catches
      named calls that contain suffix words, like "cross chain and
      roll" (C1), which is not "cross chain" plus "and roll".  Check
      first what this gives for the examples below; it may be most of
      the answer.
   2. **Attach to the right spine** of `P`'s parse tree: the chain of
      nodes along its right edge.  For "as couples tandem trade" that
      is [AS COUPLES, TANDEM, trade].  Plain "and roll" attaches
      innermost: AS COUPLES(TANDEM(trade and roll)).  "And
      individually roll" is the caller's way to say "the whole thing,
      then roll"; it has its own rule (`[-20] <c=anything> and
      individually roll` in the call lists).
2. **The consistency check.**  Evaluate the candidate from `P`'s
   starting formation, and compare it with what has been danced, up to
   the time the continuation arrived.  Reject it if any dancer is
   somewhere else at any beat up to then.  A correct "X and roll" only
   extends X's ending, so it passes.  Compare positions (at each beat,
   and at the arrival time), not the `DancerPath` lists themselves:
   breathing and path splitting can differ without any dancer moving
   differently.  `DanceState.movements(d)` and `currentTime()` are the
   starting points.
3. **The formation filter** as today: the candidate must apply.
4. The first candidate that passes wins.

If `P` has already finished, a late "and roll" still means something
(roll follows each dancer's last movement): it just adds beats.

### "Heads X while the sides Y", late

`heads lead right ... while the sides u turn back`: the continuation
arrives a beat before the heads finish.
- **At the same time** (the normal reading): the sides would have had
  to start at beat 0, so the consistency check fails, unless the sides'
  part does nothing until after the arrival.
- **Fallback, in sequence**: heads X, then sides Y from the formation X
  leaves.  This is what real dancers do when the caller is slow, and it
  works when the two calls are independent.  The ordinary
  applicability check rejects Y if it does not work from there.
- Optionally compare the end formations of the two readings: equal
  means the late call cost nothing but time.  The game could say so
  when they differ.

The test notation covers both cases with nothing more:
`heads lead right while the sides u turn back` (one utterance, at the
same time) and the `...` form (late, in sequence).

## Which pieces can follow `...`: the contract with part 2

Part 2 builds the recognizer's grammar from the same call lists, and
needs the same answer.  Proposed (this part owns it; tell part 2 if it
changes):

- **Suffix rules are continuations, automatically.**  `BuildGrammars`
  already finds them: left-recursive rules (`<c=anything> and roll`)
  become `anything_N_suffix` rules, with
  `<anything_N> = <anything_N_nosuffix> <anything_N_suffix>*`.  Today
  they are: and roll, and spread, and cross, and sweep `<fraction>`,
  and individually roll, the difference.
- **Other split points are marked in the call lists**, with a literal
  `...` in the `spoken:` rule, where a call may be split:

  ```
  spoken: [-20] <sel=anyone> <c1=anything> \
                 (... while the (others|<anyone>) <c2=anything>)?
  ```

  Candidates: the `while the others` designator, `but <c>` tails
  (`make a pass but <c>`, `swing the gamut but <c>`).  Decide which with
  Scott.  The parser treats `...` in a rule as nothing; it only marks
  where an utterance may end and a continuation begin.
- **A continuation parses on its own** from a new start rule (call it
  `continuation`): every `_suffix` rule, and every marked tail.  Give
  `CallDB` an entry point for it beside `parse`.

## The scheduler, for tests now and the game later

Build reassociation into a small scheduler class, not into PMSD, so the
game can use the same code later:
- It holds the dancing call, any pending calls (each with its n-best
  list), and the time the committed material runs out.
- PMSD drives it with beats from the evaluator's timeline; the game
  will drive it from the music clock.  No wall-clock time anywhere.
- Today's game loop (`ChoreoEngine.DanceThread`) dances `MARGIN` = 2
  beats ahead, and falls back to "nothing" (and
  `score.dancersWaiting()`) when no call is ready;
  `InputThread.doNextCall` walks the n-best list.  The scheduler should
  be able to replace both later.  Wiring it into the game is not part
  of this work.

### DELAY (later, but don't design it out)

DELAY, the C4 concept, means "the rest of the call changes it: hear
all of it before you move".  For the scheduler that is a call that
*requires* a continuation: it must not reach its choreography commit
until one arrives (or a timeout).  So a parse result should be able to
say "requires a continuation", not only "allows one".

## Tests to add

At least:
- `chain reaction ... and roll`
- `as couples trade ... and roll` (innermost)
- `as couples trade ... and individually roll`
- `as couples trade ... and roll ... and roll`
- `cross chain ... and roll` against `cross chain and roll` (the named
  call), if both parse.
- `heads lead right while the sides u turn back`, and the same with
  `...`: at the same time, then in sequence.
- A late suffix after the call has finished.
- A continuation that fits no candidate: the error message.

All existing transcript tests (the files in `tests/`, listed in the
generated `tests/index`; add new tests to it the same way) must still
pass.

## Out of scope

Audio, the recognizer, Rust, the DELAY concept itself, and wiring the
scheduler into the game.

## Questions to settle with Scott

- Print the reassociated call in every `...` test?
- Which tails besides suffixes are split points?
- What does a rejected continuation do in the game: an error, or
  "ignored, too late"?
