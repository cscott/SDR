# The plan from here (2026-11-29)

This replaces the "Decisions so far" and "Open questions and next
steps" of [`REPORT.md`](REPORT.md) where they disagree.  The findings in
`REPORT.md` and `godot/README.md` still stand; some decisions built on
them have changed.

## Decisions, revised

- **The dance engine stays in Java.**  This reverses the 2026-10-29
  leaning towards Rust.  Since then the Java engine has had more work,
  and a port would have to redo it.  A native game reaches the engine
  through a small message interface:
  - On Android: ART, in the same process (JNI).
  - On the desktop: a GraalVM Native Image shared library (C entry
    points), or a bundled JRE through the JNI Invocation API.
  - On the web: the engine on a server for now (as the GWT app does), or
    TeaVM later.

  The interface is coarse: one message per utterance (n-best list in,
  timed dancer paths out), plus the call vocabulary and grammar for the
  recognizer.  The cost of crossing it does not matter.
- **So the doctest tooling is moot** (`rust-doctest-snapshots/`,
  `personal/`).  The upstream insta issue and PR stand on their own.
- **The audio core is one engine-independent Rust crate** (`sdr-sound`
  today): sequencer and clock, synth, AEC, recognizer, grammar,
  recording.  **It owns its audio I/O**, as one full-duplex stream: the
  music is rendered and the microphone read in the same callback.  Godot
  owning the I/O is behind most of the echo trouble in the recordings
  (`REPORT.md`, "Key findings" 1, 3 and 000836's drift).
- **The game engine is open: Godot or Bevy.**  Either talks to the
  crate the same way: clock snapshots and utterance events.  The Godot
  PoC stays as a test shell for phones.
  - 2026-12-01, a point for Godot: for a cartoony 3D look (blobs that
    bounce to the beat and step, hands that reach for partners' hands),
    Godot has what Bevy leaves to community crates or to us: 3D IK
    again in 4.6 (`TwoBoneIK3D`, `ChainIK3D`), spring bones (4.5), toon
    materials and outlines built in, and an editor for tuning the look
    by eye.  The motion is mostly procedural (steps on the beat, a
    bounce, hand targets), so it would port to Bevy if needed.  A
    prototype: [`handoff/animation-prototype.md`](handoff/animation-prototype.md).
- **Calls and suffixes are separate utterances.**  Callers lead the
  dancers: the next call comes while the dancers are still dancing,
  and suffixes ("and roll") come near the end of the call they modify.
  - The recognizer's grammar leaves trailing suffixes off calls, and
    takes suffixes (and other continuations) as utterances of their own.
  - The Java engine reassociates a continuation with the call before it.
  - So the call grammar is almost all prefix recursion (concepts), which
    an automaton takes exactly, with cycles.  And a call like "chain
    reaction" can be committed as soon as it is heard again.
- **There are two commits.**
  - The *utterance* commit: the recognizer decides an utterance is over.
  - The *choreography* commit: the dancers run out of material.  This is
    the real deadline.  Until then a pending call keeps its n-best list,
    and a later continuation can still change it.  After it, a change is
    allowed if it changes nothing the dancers have already been *shown*.
  The Java engine owns the second: a scheduler next to the evaluator.
- **`...` marks a continuation**, in transcript tests and in what the
  recognizer reports: `as couples trade ... and roll`.  Not the word
  "delay", which is a C4 concept.

## The parts

| Part | What | Where | Depends on |
|---|---|---|---|
| 1 | `...` in PMSD, the scheduler model, reassociation | Java, a branch from `main` | — |
| 2 | Call grammar → recognizer grammar → Vosk FST | Java (branch from `main`) + `grammar.rs` (this branch) | the split-point convention of part 1 |
| 3 | The sound crate: own audio I/O, echo cancelling | this branch | — |
| 4 | 2 and 3 together: the real grammar, live, with the Java engine | this branch | 1, 2, 3 |
| 5 | The real crate, on a new branch from `main` | new branch | 4 |

Parts 1, 2 and 3 can go in parallel.  Handoffs:
- Part 1: [`handoff/part1-continuations.md`](handoff/part1-continuations.md)
- Part 2: [`handoff/part2-recognizer-grammar.md`](handoff/part2-recognizer-grammar.md)
- Part 3 is below; what is left of it is in
  [`handoff/part3-sound-device.md`](handoff/part3-sound-device.md)

Also in parallel, independent of all of them: a prototype of the
dancing animation in Godot, played from timelines exported from the
Java engine.  Handoff:
[`handoff/animation-prototype.md`](handoff/animation-prototype.md).
Round one is done (2026-12-22): [`anim-proto/README.md`](anim-proto/README.md).

Settled there with Scott (2026-12-22):
- The player chooses people, blocky people or monsters.  They share all but the limbs' code.
- Squares are filled with *couples* from a repertoire, who match in ways that
  differ from couple to couple.  By default the markers under the dancers show.
- Hard mode: dancers picked one by one, who don't match, and no markers.  They
  need only look different from each other: one model in two colours is fine.
- Venues: dance hall, holiday hall, Fairlee (a real one), barn, reef, lava cavern (kept dull) and block
  world, each with a little slow movement that follows the beat.  Musicians later.
- Settings before the dance: cast, each couple or random dancers, venue, checkers,
  the small view from above (dancers, checkers only, or off), captions and tempo.
  All built.  Still to come, on the same
  screen: the level (the engine's `Program`: Basic to C4) and the song.
- Two steps in a beat where the choreography needs it, and the bounce, stay.

Perhaps later: more squares on the floor, dancing the same calls behind the
player's own.  In Fairlee that is one across and three deep, the player's nearest the caller.
(Really it holds two across, but it is tight.)  They need a dancer drawn
cheaply, or they are three times the work for a phone.

### Square games, for later

Scott's ideas.  "Open" marks what isn't decided.

**Pick up your prop.**  Some dancers, from one to all, each carry something of
their own (the bunny always has the carrot).  At a random time a dancer drops it, and
it lands somewhere in the square.  The player calls that dancer onto it, and they
grab it.
- As danced: the dancer has to be *exactly* on top of it at the end of a call,
  and gets a pause to reach down.  The engine's positions are exact, so this is
  a comparison, made before `FormationExpansion` moves anyone.  Perhaps "pick up what you
  dropped" is itself a call.
- Easy mode: passing close by in the middle of a call is enough.
- With checkers on, a dropped prop lies on a small one of its owner's shape and
  colour: bring the white square to the small white square.  With them off, the
  player has to know whose it is.
- Props stay in the hand.  In a handhold, the prop is between the two hands (or
  that dancer doesn't give that hand; not built).
- Sketched in `anim-proto` (`props.gd`; run it with `--cast=monsters
  --props=3`, and `--easy`).  All 14 monsters have a prop, no two alike.  Four
  came with the models (carrot, trident, and the two orcs' weapons, which look alike, so
  one orc has a pumpkin instead); the rest are from CC0 kits.
- People and blocky people can't carry anything yet: they need the two grip
  functions that `rig_monster.gd` has, and props to suit them.
- Random spots need a check that some short sequence at the level ends with the
  dancer on them.  The sketch cheats: its calls are fixed, so it picks
  a spot where the dancer will end a call.

**Pass the prop.**  Dancers hand the prop on in a handhold that includes it.  The
player's job is to get it from dancer A to dancer B.
- `DanceState.handholds` already says whose hand is in whose, so the prop's
  route follows from the calls.
- Sketched too (`--pass=1G`): it is handed on in every handhold but a star.  In a
  square thru that is every couple of beats.
- Settled: passing is automatic, so the whole puzzle is in the calls.
- Open: what happens in a star.

**Snap switching.**  A pair about to change places instead stand still, snap
their fingers, and turn if they need to; each has then become the other.  A pass thru
becomes a u turn back, and so does a partner trade; a miniwave trade becomes nothing at all.
So "couple 1 boy" may now be the cop in the blue shirt, and the player has to
remember it.
- The underlying square doesn't change, and nor does the engine's idea of it.  Only the
  table of which model dances which position does; calls go to positions.
- Which pairs do it is set for the dance, and they do it whenever they can.
  The caller's job is to finish with everyone home *and* themselves, so each pair must have
  switched an even number of times.
- It happens **inside calls** as well: the arm turns of a swing thru are a
  good example.  So a switch is any stretch of a call over which two adjacent dancers exactly
  exchange places, not only a whole call.  That needs positions at the ends of
  a call's parts, which the exporter doesn't give yet.
- The snap comes just before the exchange would begin, with eye contact.  The
  animation should show both, as the player's only sign of it.
- One rule covers the cases so far: stay where you are, and turn to face the way
  that whoever would have arrived there would be facing.  (Claude's wording.)
- *Scoot back* is the tricky one.  From a right-hand box, the two trailers can switch in
  the middle (walk forward, snap and do nothing, walk forward), or all four can,
  each with the other in their miniwave (snap and do nothing, for the whole call).  So one
  call can hold switches for different pairs over different stretches.
- Manners: a switch shouldn't inconvenience a dancer who isn't playing.  In a scoot
  back with only one trailer's pair switching, the other trailer is left hanging.
  A switch is polite if everyone else's part can be danced as usual, holding the same hands.
  Whether pairs decline impolite ones could be a setting.
- The animation needs a path for each model rather than each
  position: standing during the switch, then following the other position's path.

**Hexagons and bigons.**  The engine has the geometry (`toolbox/Ngon.java`, also
octagons), as copies of couples 1 and 2.  The prototype assumes eight dancers in
four couples, and has its own spacing safety net; both need generalizing.

## Part 3: the sound crate's own I/O, and echo cancelling

**Changed 2026-12-22: the music is a recording, not MIDI.**  Its beats are mapped
beforehand, and it is stretched to change the tempo.  See `music/README.md`: the mapper, the
player (`player.rs`) and its clock are built and measured off line.
Where this says "the sequencer renders in the output callback", read `Player`.
The echo canceller's reference is still a copy of what is played.  A singer
on the record would be a problem for the recognizer; use the instrumental side.

**State, 2026-12-22:** tasks 1, 2 and the level half of 4 are done, and tested on a
virtual sound card; Android only type-checks.  Left: 3, 5 and the calls
half of 4, which need the phone and Vosk's model.  See
[`handoff/part3-sound-device.md`](handoff/part3-sound-device.md).

Work in `explore/godot/rust/sdr-sound` as before.  Part 2 changes
`grammar.rs` in the same crate; leave that file to it.

1. **An `io` module: one full-duplex stream.**
   - Linux: cpal.  Open input and output on the same device and check
     whether they share a clock (count frames on both for a few minutes).
   - Android: AAudio (through the `ndk` crate, or Oboe).  Use the
     input preset as an option, so the platform AEC can be compared
     later.  Count xruns (`AAudioStream_getXRunCount`), and size the
     output buffer from the burst size, growing it after an xrun.
   - Stamp every input block with the output frame count when it
     arrived.  Then the reference is aligned with the mic by
     construction, and the bulk echo delay is known, not estimated.
   - The sequencer renders in the output callback; the existing
     reference ring and listener thread stay as they are.
   - The web (AudioWorklet) can wait.
2. **Use it from the Godot PoC.**  The Godot export pipeline already
   works on the Pixel, so keep Godot for the UI and turn off its audio
   input (`audio/driver/enable_input`) and the music `AudioStream`; the
   crate opens the device itself.  `beat_now()` reads the crate's clock.
3. **Record again on the Pixel** (speakerphone, loud), with the lag
   counter:
   - Are the 23 ms steps gone?
   - Does the delay hold, or drift as in 000836?
   - What does AEC3 do once the delay holds?
4. **Echo cancelling offline, on the recordings** (`sdr-bench replay`;
   the old recordings and the new):
   - AEC3 with longer filters.  `SDR_AEC3_BLOCKS` exists, but no
     recording says it was varied.  The default, 13 blocks, is about
     52 ms at 16 kHz.  Try 26 and 50.
   - A plain long-tail frequency-domain NLMS, with the reference
     pre-aligned by the known delay and no delay estimator.  Music is
     continuous, which AEC3 was not built for.
   - Speex MDF (speexdsp, through FFI).
   - Measure both the echo removed and the calls recognized; the second
     decides (recall "AEC3's non-linear suppressor hurts recognition").
5. **The platform AEC** (Android's voice-communication input preset),
   as a baseline, once the crate owns the session.  Note what it does to
   the music (some devices go to mono).

Done when: a recording on the Pixel at loud volume with no output
gaps and a steady delay, and a canceller chosen from the offline
comparison.

## Part 4: the real grammar, live

- The recognizer grammar from part 2 in the PoC, per program level, and
  Vosk's model rebuilt with the real words (allemande, dosado, …) from
  the Java engine's pronunciation dictionary (`EmitDictionary`, which
  reads cmudict and `lib/sphinx/extradict`).
- Utterances reported with their kind, n-best list and times on the
  music clock; continuations with a leading `...`.
- The Java engine in the loop: a Native Image library on Linux, the
  app's ART on Android.  N-best in; part 1's scheduler and the
  formation filter pick the call.
- The hold time set by the Java side: long while the dancers have
  material left, short near the choreography commit.
- Measure: calls right, with the real vocabulary; how often a call
  commits at once; latency against the choreography deadline, not
  against the end of speech.

## Part 5: the real crate

- A new branch from `main`.  Copy the crate over
  (`git checkout engine-exploration -- explore/godot/rust/sdr-sound`,
  then move it, say to a top-level `rust/` Cargo workspace beside the Ant
  build), and name the exploration commit in the message.  No merge:
  this branch has `personal/` patches that must never go upstream, and
  hundreds of unrelated files.
- With the `io` module and `sdr-bench`; without the Godot layer until an
  engine is chosen.
- The recordings stay off `main` (61 MB and growing): a release asset,
  Git LFS or a data repository, fetched by name for `sdr-bench replay`.
