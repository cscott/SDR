# Handoff, part 2: the call grammar as the recognizer's grammar

For an agent starting cold.  Read [`../PLAN.md`](../PLAN.md) first, and
in [`../godot/README.md`](../godot/README.md) the section "Constraining
Vosk to the grammar".

**Goal:** turn the Java engine's real call grammar (Basic through C4)
into the hard-constraint FST that the sound crate gives Vosk, so the PoC
can stop using the hand-written 97-line `explore/godot/calls.gram`.

**Two halves, two branches:**
- **Java** (an emitter beside the others in `calls/grm`): a new branch
  from `main`, say `recognizer-grammar`.
- **Rust** (`grammar.rs` in `explore/godot/rust/sdr-sound`): on
  `engine-exploration`.  Part 3 is working in the same crate; this part
  owns `grammar.rs` (and `sdr-bench grammar`), part 3 the rest.

Between them, a text file: a **non-recursive** grammar in `grammar.rs`'s
JSGF-like syntax, extended with `*` and `+`.

## Where the grammar comes from

- The call lists, `resources/net/cscott/sdr/calls/lists/*.calls`: each
  call's `spoken:` rule.
- `calls/grm/BuildGrammars.java` collects them per program level and
  post-processes them for ANTLR:
  - precedence levels become `anything_0` … `anything_N`, with bridging
    rules `anything_i = anything_{i+1}`;
  - left recursion is removed: `<c=anything> and roll` becomes a rule
    `anything_N_suffix`, with
    `<anything_N> = <anything_N_nosuffix> <anything_N_suffix>*`;
  - `leftable_anything`, `reversable_anything`, `concept`,
    `metaconcept`, and `parenthesized_anything` are added.
- It writes the ANTLR grammar, a JSGF grammar (`EmitJSAPI`, for the old
  Sphinx4), Java for call completion (`EmitJava`), and a trimmed
  pronunciation dictionary (`EmitDictionary`, from cmudict and
  `lib/sphinx/extradict`).  Add a fifth emitter.

## What the recursion is

Checked in the call lists (look again; they change):
- **Prefix**, nearly all of it: concepts (`<concept> <anything>`,
  `trans <c>`, `stretched box <c>`), metaconcepts (`echo <concept>
  <anything>`), `make a pass but <c>`.  The recursive reference is last.
  An automaton takes this exactly, as a loop: "as couples tandem trade"
  is twice round the concept loop, then a base call.  Nesting depth
  costs nothing.
- **Suffix**: the `_suffix` rules (and roll, and spread, the difference,
  …).  These are **left off calls** and become their own utterances (see
  below).
- **Middle**, a few: `<sel> <c1> (while the others <c2>)?`,
  `spin the windmill <c> (but ends circulate <n>)?`.  Something follows
  the recursive part.

## What to emit

1. **Rule graph and components.**  Find the strongly connected
   components of the post-processed rules (Tarjan).  Rules in no cycle
   are emitted as they are; `grammar.rs` inlines them.
2. **Recursion becomes repetition.**  In each recursive component:
   - A reference in last position (prefix recursion) becomes a loop:
     `<anything> = <prefix>* <base>`.  Exact.
   - The `_suffix*` loops are dropped at the top of a call (they are
     continuations).
   - A reference in the middle (`X <anything> Y`) is relaxed: X may be a
     prefix and Y may follow, but they need not balance.  Suffixes stay
     allowed *inside* these, because something follows them ("heads
     trade and roll while the sides …").
   - This is the regular approximation of Mohri and Nederhof (2001), in
     the form this grammar needs.  The language may grow; the Java
     parser and the formation filter reject what does not parse.
3. **Two top rules.**
   - `<call>`: calls with no trailing suffix.
   - `<continuation>`: every `_suffix` rule, and every tail marked as a
     split point.  Part 1 proposes marking split points with a literal
     `...` in `spoken:` rules (its handoff, "the contract with
     part 2"); until it lands, take the `_suffix` rules only.
4. **Precedence** does not matter for recognition: collapse the
   `anything_i` levels.  Optionally turn the `[-10]`/`[-20]` marks into
   costs.
5. **Words.**  Lowercase, spelled as the model spells them.  Emit, beside
   the grammar, the list of words that `vosk-model-small-en-us-0.15`
   lacks (its `graph/words.txt`).  Vosk drops them with a warning.
   `calls.gram` worked around this by respelling ("aleman", "do sa
   do").  Provide an optional respelling table so the PoC can run on
   the stock model now.  Rebuilding the model with the real words
   (from `EmitDictionary`'s output) is part 4.

## What changes in `grammar.rs`

- **Syntax:** accept `*` and `+`.
- **Building the DFA:** today `Grammar::dfa()` enumerates every phrase
  and builds the DFA from them (`Dfa::from_phrases`).  That cannot work
  with loops, and would not scale anyway.  Build it directly: a
  Thompson ε-NFA from the rules, remove ε, subset construction, then
  minimize (Hopcroft).  `rustfst` has these algorithms; a hand-written
  version is a few hundred lines.  `phrases` and `bigram_cover` stay for
  the finite grammars and the bench.
- **Utterance kinds:** label final states `call` or `continuation`, and
  keep the kinds apart when minimizing (start from a partition by
  kind).  `Dfa::status` then reports the kind too.  A string that is
  both should not happen; report it if it does ("the gamut" is a call
  that starts like "the difference" does).
- **The leading `...`** belongs in what the pipeline *reports*, not in
  the FST.  `Gr.fst` is an acceptor over the model's word IDs, and
  every label must be a word in the model's `words.txt`.  So when an
  utterance ends in a `continuation` state, the pipeline emits
  `... and roll` with kind `continuation`.  The Java side then treats
  it exactly like a `...` in a transcript test (part 1).
- **`Dfa::status` with loops:** `Complete` (final, no arcs out) still
  means "commit now".  With trailing suffixes gone, "chain reaction"
  should be `Complete` again.  Calls that take numbers ("swing thru"
  then "two and a half") stay `Extendable`.  Measure how often each
  happens.
- `to_openfst` (weights, the `[unk]` and silence paths) should carry
  over unchanged; check its weights on states with loops.

## How to check it

- **Recall must be total:** every call in the transcript tests
  (`resources/net/cscott/sdr/tests/`; split them at `;`, and at `...`
  once part 1 lands) is accepted by the DFA at its program level.
- **Precision, measured:** sample random paths through the DFA and
  parse them with `CallDB.parse`.  The share that parses says how much
  the approximation has added.  Weigh the sampling so long loops are
  rare.
- **Size and speed**, per program level, Basic through C4: words, DFA
  states and arcs, `Gr.fst` size, compile time.  (`calls.gram`: 116
  words, 125 states, 560 arcs, 2 ms.)  Extend `sdr-bench grammar`.
- **Endpointing:** over the transcript calls, the share whose last word
  leaves the DFA `Complete`.
- **Recognition:** rerun `sdr-bench asr` and `sdr-bench replay` on the
  existing recordings with the new grammar (Mainstream level, with the
  respelling table, to match what was spoken).  The prompts in
  `explore/godot/sequences.txt` are Basic/Mainstream.

## Toolchain

`../REPORT.md`, "Practical notes": the Rust toolchain paths, and
`rust/build.sh linux debug` after any Rust change (a stale `.so` once
gave false results).  The Java side builds with `ant` and JDK 21
(`README.md` at the top of the repository).

## Out of scope

The model rebuild with the real words (part 4), audio, reassociation
(part 1), and per-formation grammars (later: the Java engine could
send a grammar narrowed to the calls legal from the current formation).
