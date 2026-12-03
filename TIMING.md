# Timing checks against the CALLERLAB timing sheets

This compares the `checkBeats` checks in
`resources/net/cscott/sdr/tests/timing-{basic,mainstream,plus,a1,a2}`
with the CALLERLAB timing sheets:

* Mainstream and Plus: revised 2026-07-05, effective 2026-09-01
* A1 and A2: revised 2025-06-12

Timings on the sheets are "from point of contact".

`checkBeats` stops at the first failure in a statement, so the expected
output shows only one failure per statement. The tables below list every
(call, formation) pair. They come from a run that logs each pair's result.

| Result | Pairs |
|---|---:|
| Passes | 441 |
| Fails: wrong number of beats | 22 |
| Fails: the call throws | 3 |
| Never runs: call not defined | 144 |

## 1. Checks that fail

All of these are new checks. The only failure the tests already had is
the one in timing-basic (section 3).

| File | Call | Formation | Program | Sheet |
|---|---|---|---:|---:|
| mainstream | right arm turn 1/2 | PARALLEL_RH_WAVES | 2 | 4 |
| mainstream | left arm turn 1/2 | PARALLEL_LH_WAVES | 2 | 4 |
| mainstream | right arm turn 3/4 | PARALLEL_RH_WAVES | 3 | 4 to 6 |
| mainstream | right arm turn 4/4 | PARALLEL_RH_WAVES | 4 | 6 to 8 |
| mainstream | single circle 4/4 (circle of two) | FACING_LINES, EIGHT_CHAIN_THRU | 8 | 7 |
| mainstream | single circle 3/4 | FACING_LINES, EIGHT_CHAIN_THRU | 6 | 5 |
| mainstream | centers circulate, ends circulate (a circulate that is a pass thru) | FACING_LINES | 4 | 2 |
| mainstream | two ladies chain | FACING_LINES, EIGHT_CHAIN_THRU | 8 | 6 |
| mainstream | heads two ladies chain | STATIC_SQUARE | 10 | 8 |
| mainstream | couples trade (one-faced line) | FACING_LINES | 6 | 8 |
| mainstream | all four ladies chain ; sweep 1/4 | STATIC_SQUARE | throws "Invalid formation (FACING DANCERS)" | 8+4 |
| plus | eight chain 1 | EIGHT_CHAIN_THRU | 2 1/2 | 2 |
| plus | eight chain 3 | EIGHT_CHAIN_THRU | 7 1/2 | 7 |
| a1 | right roll to a wave, left roll to a wave (facing dancers) | FACING_LINES, EIGHT_CHAIN_THRU | 4 | 2 |
| a2 | remake | RH_ALAMO_RING, LH_ALAMO_RING | throws "Invalid formation" | 12 |

Notes on these:

- **Ranges.** Where the sheet gives a range, the check uses the nearest
  bound: 4 for arm turn 3/4 and 6 for a full arm turn.
- **Eight chain.** The sheet says each odd-numbered part takes 2 and each
  even-numbered part takes 3. "Eight chain 2" (5) and "eight chain 4"
  (10) pass, but the program seems to split the time evenly across the
  parts.
- **Remake.** The a2 file had this check commented out with an XXX. It
  is now live.

## 2. Checks that pass but disagree with the sheet

In each of these, the check and the program agree with each other but not
with the sheet. Fixing one means changing both the check and the program.

### Square thru

The sheet says "FC 1: 2, 2: 5, 3: 7 or 8, 4: 10, SS odd numbers: add 2
to previous count". The rule we're adopting: each odd-numbered hand takes
2 and each even-numbered hand takes 3, the same as eight chain. From a
squared set, add 2. The sheet times only odd numbers from a squared set,
but the rule gives values for all of them.

| Call | Formation | Check (= program) | Rule |
|---|---|---:|---:|
| square thru 1 | FACING_LINES, EIGHT_CHAIN_THRU | 2 | 2 |
| square thru 2 | FACING_LINES, EIGHT_CHAIN_THRU | 4 | 5 |
| square thru 3 | FACING_LINES, EIGHT_CHAIN_THRU | 6 | 7 |
| square thru (4) | FACING_LINES, EIGHT_CHAIN_THRU | 8 | 10 |
| heads square thru 1 | STATIC_SQUARE | 4 | 4 |
| heads square thru 2 | STATIC_SQUARE | 6 | (7) |
| heads square thru 3 | STATIC_SQUARE | 8 | 9 |
| heads square thru (4) | STATIC_SQUARE | 10 | (12) |

"Clover and square thru" (plus, TRADE_BY) is 8, the greater of 4 and
the square thru. Under this rule it becomes 10. "Cross clover and
square thru" stays at 10.

### Other calls

| File | Call | Formation | Check (= program) | Sheet |
|---|---|---|---:|---|
| mainstream | trade, centers trade, ends trade | PARALLEL_RH_WAVES, PARALLEL_LH_WAVES | 4 | mini-wave: 3 |
| mainstream | bend the line | RH_TIDAL_TWO_FACED_LINE | 4 | line of eight: 6 |
| plus | cloverleaf | COMPLETED_DOUBLE_PASS_THRU | 6 | 8 active dancers: 8 (6 is for four active dancers) |
| a1 | ends bend | LINES_FACING_OUT | 4 | 2 |

The check for bend the line puts FACING_LINES (a line of four, 4) and
RH_TIDAL_TWO_FACED_LINE (a line of eight) in one statement, so the
tidal line needs a statement of its own.

## 3. Deviations the tests explain in a comment

In each of these, the check, the program and a comment in the test all
agree with each other but not with the sheet.

| File | Call | Formation | Check | Sheet | Comment |
|---|---|---|---:|---:|---|
| plus | (anything) and roll | | call + 1 | call + 2 | "2 is visually excessive" |
| plus | follow your neighbor and spread | PARALLEL_RH_WAVES | 6 + 0 | 6 + 2 | the spread blends into a call that ends in waves |
| mainstream | courtesy turn | PARALLEL_RH_TWO_FACED_LINES | 6 | 4 | "non-standard, but reasonable" |
| a1 | cross trail thru | FACING_LINES, EIGHT_CHAIN_THRU | 4 | 6 | the sheet gives 6 from both FC and SS, "which seems wrong" |
| a1 | split square chain thru | STATIC_SQUARE | 14 | 12 | 2 extra beats from squared-set spots; the check never runs (section 4) |
| basic | heads forward and back, sides up to the middle and back | STATIC_SQUARE | 8 | 8 | **contradiction:** the comment says "we're going to say 6", the check says 8, and the program gives 6. This is the one failure the tests already recorded. |

These are within the sheet's point-of-contact rule, where the dancers
need 2 beats to reach each other from squared-set spots:

* heads slide thru: 6
* heads veer left: 4
* heads dixie style to an ocean wave: 6

## 4. Checks that never run

`checkBeats` skips a call that fails to parse with "Not on list" or
"Unknown call". A call that is not defined at all fails that way, so
**144 (call, formation) pairs never run**. Of those, 103 were there
before this patch. Their passing proves nothing.

Of these, the checks whose value disagrees with the sheet are:

| File | Call | Check | Sheet |
|---|---|---:|---:|
| plus | do paso | 16 | 12 |
| plus | shoot the star full around | 8 | 6 |
| plus | allemande left ; allemande thar | 8 | SS allemande left forward two to thar: 12 |
| a1 | split square chain thru (from SS) | 14 | 12 (see section 3) |

These four calls have definitions but fail with "Unknown call", because
a definition refers to a call that doesn't exist:

* do paso → `_do paso face and left touch`
* mini busy → `_middle mini busy`
* see saw your own → `all around the corner`
* spin chain and exchange the gears → `_not yet functional`

The other skipped calls have no definition, or none for the phrasing
the check uses. For example, circle left 3/4 runs but "circle to the
left full around" doesn't, "dosado" runs but "dosado your partner"
doesn't, and "heads two ladies chain" runs but "head ladies chain"
doesn't. Similarly, the program defines only "promenade half way" and
"promenade home", not 1/4, 3/4 or full around.

The skipped calls, by file:

- **mainstream, existing checks:**
  - circle to the left full around (the 3/4, half way and 1/4 versions run)
  - dosado your partner / your corner
  - head ladies chain, head ladies chain 3/4 ("heads two ladies chain" parses, and fails: see section 1)
  - single circle to a wave
  - heads pass thru ; separate around 1 / 2 to a line
- **mainstream, new checks:**
  - allemande left 3/4, allemande left full around
  - all four ladies flutterwheel
  - allemande left in the alamo style
  - promenade full around / 3/4 / 1/4
  - star promenade full around and back out at home
  - wrong way promenade full around / 3/4 / half way / 1/4
  - heads pass thru ; separate around 1 / 2 and come into the middle
  - split two
  - star right / star left, full around / 3/4 / half way / 1/4, for four dancers and for "all eight"
  - backtrack
- **plus, existing checks:**
  - all eight spin the top
  - circle to a line
  - do paso
  - load the boat
  - ping pong circulate
  - relay the deucey
  - scoot and dodge
  - see saw your own
  - shoot the star (also full around)
  - slip the clutch
  - spin chain and exchange the gears
  - head/side ladies center for a teacup chain
  - allemande left ; allemande thar
  - triple scoot
  - all around the corner
- **plus, new checks:**
  - all four couples dixie style to an ocean wave
  - allemande thar
  - wrong way thar
- **a1, existing checks:**
  - cast a shadow
  - cross over circulate
  - side boys u turn back ; cycle and wheel
  - quarter top, half top, three quarter top
  - grand follow your neighbor
  - six two acey deucey
  - split square chain thru (both checks)
  - wheel thru, left wheel thru
- **a1, new checks:** triple cross, double cross
- **a2, existing checks:**
  - all four couples chase right / right and left thru / star thru / touch 1/4
  - all eight swing thru
  - girls u turn back ; all eight walk and dodge
  - all eight dixie style to a wave
  - all eight mix
  - checkmate the column
  - cut the hourglass, flip the hourglass
  - mini busy
  - motivate
  - pass and roll, pass and roll your neighbor
  - remake the thar
  - scoot and weave
  - scoot chain thru
  - box transfer, split transfer, transfer and box transfer
- **a2, new checks:** all four couples cross trail thru, all four couples pass thru

Making `checkBeats` report "Not on list" for a call that is on the
file's program, instead of skipping it, would show these checks in the
expected output.

## 5. Sheet entries with no check

These have no fixed number to check:

| Sheet | Entry | Sheet's timing |
|---|---|---|
| Mainstream | Separate | 2 plus time to travel around the outside |
| Mainstream | Swing | variable, at least 4 |
| Mainstream | (Named dancers) trade, non-adjacent | more than 4 (`ends trade` from FACING_LINES gives 4) |
| A1 | Any hand, As couples | not timed |

The Basic sheet's "forward and back" is checked in timing-basic. The
A1 sheet also lists calls that moved to Plus, such as pair off, partner
hinge, partner tag, pass the sea, quarter thru and triple trade. Their
checks are in timing-plus, and the two sheets give the same values.

Some XXX notes are still there: they give no number from the sheet, or
the starting formation isn't supported.

- mainstream: dive thru (2 for the diving couple), couples separate, partner swing
- plus: cloverleaf for four dancers, do paso and (anything)
- plus: quarter thru and three quarter thru from LH_TWIN_FACING_DIAMONDS (commented out)
- a1: lockit from twin diamonds, six two acey deucey from other formations
- a2: remake from LH_TWIN_FACING_DIAMONDS (commented out)

## 6. Other notes

- **Clover and.** The two "clover and" checks moved from timing-a1 to
  timing-plus. This is in "Update tests for calls that changed program".
  The call is on the Plus list now, and timing-a1 tested it only because
  A1 includes Plus.
- **Star promenade home.** On STAR_PROMENADE it throws a
  BadCallException with a null message.
- **A2.** The A2 sheet matches the checks everywhere. The sheet has no
  entry for "all four couples touch 1/4", which the test checks at 6, and
  that check never runs.
