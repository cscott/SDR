# Engine modernization: findings so far

A summary for anyone (person or agent) picking up the exploration on
branch `engine-exploration`, as of 2026-11-29.  It points into the
detailed documents rather than repeating them:

**2026-11-29: [`PLAN.md`](PLAN.md) revises the decisions below** (the
dance engine stays in Java; the sound crate owns its audio I/O; calls
and suffixes are separate utterances) and sets out the next parts of
the work.  Where they disagree, `PLAN.md` wins.  The findings here
still stand.

| Document | What it holds |
|---|---|
| [`PLAN.md`](PLAN.md) | The revised decisions and the plan: parts 1-5, with handoffs for parts 1 and 2 in `handoff/` |
| [`ALTERNATIVES.md`](ALTERNATIVES.md) | Requirements; every engine, language, recognizer and synth considered, and why; the decision log |
| [`godot/README.md`](godot/README.md) | The Godot proof of concept: design, bench results, phone recording results, n-best analysis, next steps |
| [`godot/TESTING.md`](godot/TESTING.md) | Building and running on Linux, web and Android; recording and replaying test data; a retrospective of the three builds |
| [`rust-doctest-snapshots/README.md`](rust-doctest-snapshots/README.md) | Can jdoctests become Rust doctests with readable, auto-updating expected output? |
| [`personal/README.md`](personal/README.md) | Personal-use rustc/rustdoc/insta patches that make that work.  **Never upstream the rustc ones** (see below) |
| [`upstream/README.md`](upstream/README.md) | What was filed upstream (insta), and the rust-lang LLM policy |
| [`../recordings/index.txt`](../recordings/index.txt) | One entry per phone recording: setup, what went wrong, results |

## The starting point

SDR today is Java: jME2 for rendering, Sphinx4 with JSGF grammars
(~4000 lines) for speech, ANTLR 3 for the call parser,
`javax.sound.midi` for music, and a GWT web app.  The dance engine
(`calls/`, the `*.calls` DSL) is the valuable part and the bulk of any
port.  The Java code has 499 `@doc.test` blocks (~1900 `js>` lines) in
56 files, plus data-driven transcript tests.

These are the requirements, in `ALTERNATIVES.md`:
- Linux first, and free.
- Voice input for Basic through C4 calls, over music.
- About 1 s or less from the end of a call to the dancers moving.
- An N-best list, filtered by parse and by formation.
- MIDI music whose beat is the game clock.

## Decisions so far

- **Language for the dance engine: leaning Rust** (2026-10-29, not
  final; **reversed 2026-11-29**: the engine stays in Java, see
  `PLAN.md`).  The reasons were:
  - The doctest work showed a jdoctest-like style works.
  - One library can serve native apps on every platform.
  - There is no GC.
  - `match` suits the engine's code.

  C# was the runner-up: a nearer line-by-line port and first-class in
  Godot, but no Godot web export and no doctests.  Kotlin
  Multiplatform, C++, GDScript and staying on Java were weighed on paper
  only (`ALTERNATIVES.md`).  No dance-engine code has been ported yet.
- **Engine for the proof of concept: Godot 4.7.2**, with a Rust
  GDExtension (gdext/godot-rust 0.5).  Godot is the only engine actually
  built and run.  The others were evaluated only on paper: jME3/libGDX,
  Bevy, Unity, three.js/Babylon.js + Capacitor, and Unreal.  The Godot
  layer is ~1200 lines (GDExtension plus GDScript) on top of a ~3000-line
  engine-independent Rust core (`sdr-sound`).  So swapping the engine
  later means rewriting only that layer.
- **Music: own the sequencer, and use the synth's output as the master
  clock.**  It renders inside Godot's audio callback, frame-exact.

## Languages actually used

| Language | Where |
|---|---|
| Rust (edition 2024; stable for native, nightly-2026-10-15 + `build-std` for the web) | `sdr-sound`: sequencer, synth trait, resampler, AEC, grammar → DFA/FST, recognizer trait, pipeline, recording, the `sdr-bench` tool.  `sdr-godot`: the GDExtension.  The doctest PoC. |
| C (vendored, single header) | TinySoundFont + TinyMidiLoader (`vendor/tsf`), behind a small shim |
| GDScript | `project/main.gd`: the demo UI (~390 lines) |
| JavaScript | `web/sdr-vosk.js`: bridge to vosk-browser in a web worker |
| Shell | `setup.sh`, `export.sh`, `rust/build.sh`, `poc.sh` |

Rust crates that paid off: `aec3` (WebRTC AEC3 port), `rustfst`,
`rustysynth`, `midly`, `libloading` (libvosk at run time), and `godot`
(gdext).

## Platforms built

All from one code base (`explore/godot/export.sh linux|android|web`):

| Platform | Status |
|---|---|
| Linux x86_64 | Built.  Tested headless with the dummy audio driver: the clock, WAV through the recognizer, a recording.  Not yet with a real sound card. |
| Android arm64 | Built: a 96 MB debug APK (NDK 29, vosk-android 0.3.75 for 16 KB pages).  **Run on a Pixel 7: all the recordings below.**  (`TESTING.md`'s status table, which says "not run", predates this.) |
| Web | Built (emsdk 4.0.11, no-threads templates; vosk-browser in a worker).  Tested in headless Chrome with a fake microphone: "heads square thru four" 8/8, "all eight circulate" 5/8 (an early commit).  The debug build aborts; the release build works. |

About 99.9% of the code is shared between Linux and Android, and ~95%
with the web.  The web is the odd one out:
- It uses a different recognizer build.
- The pipeline runs on the main thread.
- There are no threads, and panics must abort.

## The audio/speech pipeline

```
mic (AudioServer.get_input_frames) → resample to 16 kHz
  → AEC3 (reference = the music we rendered, via a lock-free ring)
  → Vosk (small en-us 0.15) with the call grammar
  → grammar-driven endpointing → word confidences → call
```

- **Synths:** `tsf` (TinySoundFont, C) and `rustysynth` (Rust), with
  `midly` or TinyMidiLoader for the MIDI files.
- **Tempo** is an atomic rate.  The beat is "the beat at the last tempo
  change + frames × beats per frame", published by seqlock after each
  block.  The game extrapolates it with
  `get_time_since_last_mix() − get_output_latency()`.
- **Echo cancellers:** `none`, `aec3` (full), `aec3-ns`, and
  `aec3-linear` (the linear filter's output only, before the non-linear
  suppressor).
- **Grammar modes** (`calls.gram`: 116 words, 1857 phrases):
  - `open`: no grammar.
  - `phrases`: every phrase, as Vosk's JSON list.  Vosk turns that into
    a soft bigram model.
  - `bigram-cover`: the 586 phrases that cover every allowed bigram.
  - `fst`: our own `Gr.fst`, a hard constraint.  It is the grammar's DFA
    over the model's word IDs, with an `[unk]` path that costs 8 and a
    silence path that costs 0.  It compiles in 2 ms.
- **Endpointing:** a partial that is a complete call nothing can extend
  is committed at once.  One that is complete but extensible is
  committed after 300 ms with no change.  This took end-of-speech →
  result from ~400 ms (p50) to about 0.
- **Word confidence** (`fst` mode): Vosk's per-word lattice posterior.
  A call whose least sure word is below 0.6 is rejected.  Vosk gives
  word confidences only when no alternatives are asked for.

## Audio tests

### Synthetic bench (`sdr-bench asr`)

espeak-ng calls (4 voices, 40 calls + 6 non-calls), mixed with the music
through a simulated room at 0 dB SER:
- **A grammar is essential.**  `open` got 9/40 even in quiet; the
  grammar modes got 34–35.
- **AEC3's non-linear suppressor hurts recognition.**
  - Full `aec3` took off 20 dB of echo but got 4–6/40 right.
  - `aec3-linear` took off only 6 dB but got 21–25/40.
  - So ASR wants an undistorted signal more than a quiet one.
- `fst` has the best latency (p90 ~80–100 ms), but it rejects few
  non-calls.
- Recognition costs ~2% of a core per second of audio in grammar modes,
  and 6–10% in `open`.
- Results vary by about ±3 between runs.

### Phone recordings (Pixel 7, speakerphone, miss-sawyer.midi at 240 bpm)

The demo's Record button saves 3 channels: cleaned, raw mic and
reference.  It also saves the prompts and what was heard, so
`sdr-bench replay` can rerun any recording with other settings.  All
recordings are in `recordings/` on this branch.  Results are calls right
/ wrong / nothing heard, live:

| Recording | Setup | Live | Notes |
|---|---|---|---|
| 151034 | volume 0 | 17/18 | Recognizer alone.  Room tone gave false "zoom"/"hinge", which led to the silence path and word confidences. |
| 225605 | moderate | 26/28 | The reference was lost on restart (fixed, 4f56b702). |
| 231403 | moderate | 15/16 | Echo too faint to test the canceller. |
| 232811, 233000, 233518 | loud | 20/3/5, 12/5/3, 14/3/3 | **AudioStreamMicrophone bug** (below).  233518 used rustysynth, which ruled out the synth. |
| 234842 | after the mic fix, `phrases` | 19/9 | Replayed in `fst` + aec3-linear: 25/1 (the same calls before the fix: 20). |
| 235706 | tsf, `fst` | **26/2** | The best.  Audible music hiccups; brief +23 ms delay jumps. |
| 000836 | tsf, `fst` | 23/3 (+1 unsure, 1 missed) | The echo delay drifted from 139 ms to ~0 over 38 s; cause unknown. |

### Key findings from the recordings

1. **Godot's `AudioStreamMicrophone` is unusable for echo
   cancellation.**  It plays the input at the output's pace:
   - When the input is late, it pads with exact zeros (8.7 ms, ~0.4×/s).
   - When the input is far behind, it skips ~165 ms (every ~45 s).

   So the mic/reference delay crept up 3.5–4 ms/s and then jumped, and
   AEC3 never converged.  **Fix (0c901353):** read
   `AudioServer.get_input_frames` directly (experimental in 4.7).  After
   the fix there is no padding and no creep.
2. **AEC3 underperforms.**  Where the delay holds, mic and reference are
   coherent at 0.9+, so a linear filter could take 10–14 dB off.  AEC3's
   linear stage takes only 2–4 dB.  Unexplained.  *(December: 10–14 was too
   hopeful; about 8 dB is the limit.  See `godot/README.md`, "The sound
   device".)*
3. **The output underruns on Android.**  The output buffer is 1024
   frames (23.2 ms).  The delay steps by about one buffer, and the user
   hears hiccups with both synths.
   - The first underrun counter (summed lag steps) overcounted: 105
     events in 78 s, most of them not heard.
   - It now reports the *lag*: wall time − frames/rate, taken as the
     minimum over each 100 ms window, relative to the least so far.
     - A step over 8 ms is a late render.
     - A late render that the buffer covered falls back.
     - A real gap stays raised.
   - The lag build has not been recorded on the phone yet.
4. **The bench and live endpointing differ.**  Replaying 235706's own
   cleaned channel got only 22 right.  The bench splits calls at pauses
   that live heard whole.
5. **N-best (`sdr-bench replay --nbest 10`, with a model copy at
   lattice-beam 10):**
   - There were 51 misses over 7 recordings.  The prompt ranked:
     - 2nd in 8;
     - in the top 3 in 13;
     - in the top 5 in 16;
     - in the top 10 in 18.
   - It was absent in 33.  Of those, 11 were *pieces* of the call, where
     the grammar committed at a pause ("heads lead right" | "while the
     sides u turn back").
   - **Formation filtering could fix about a third of the misses.**  It
     can't separate "eight chain four" from "eight chain thru", or
     "trade" from "ends trade".
   - The pieces need "wait longer at a pause when the grammar can go
     on".
   - Vosk's default lattice-beam of 2.0 gives only 1–2 alternatives.

## Open questions and next steps

From `godot/README.md` ("Next") and `TESTING.md` ("Variations worth
exploring"):

- **Record with the lag build** to confirm the 23 ms steps are output
  underruns.  Then fix them: a bigger buffer, or audio I/O of our own.
- **Why AEC3's linear filter gets 2–4 dB** where 10–14 dB are available.
  Try other cancellers offline on the 3-channel recordings: tuned AEC3,
  Speex MDF, DTLN-aec.
- **000836's delay drift.**
- **The bench vs live endpointing difference**, and longer waits at a
  pause when the grammar can continue.
- **Other recognizers behind the `Recognizer` trait:**
  - sherpa-onnx, compiled into our own module on every platform.  This
    would also remove the web's separate vosk-browser.
  - whisper.cpp.
  - The platform recognizers (Android `SpeechRecognizer`, Web Speech).
- **Native audio I/O** (Oboe/AAudio, cpal, our own `getUserMedia`).  It
  would give control of the input preset and Bluetooth SCO, and allow
  platform AEC vs AEC3 comparisons.  Godot gives no control over the
  Android audio session.
- **A threaded web build** (COOP/COEP).
- **Real Linux hardware and the web on a real device** are still
  untested.
- **Port the dance engine** and get the transcript tests passing.  This
  has not been started.

## Rust doctest tooling (side investigation)

The question was whether jdoctests could become Rust doctests with
inline snapshots (`insta`, `expect-test`) that update in place.
- **With stock tools: no.**  rustdoc's `line!()` and panic locations are
  wrong inside doctests, and both tools' update modes silently *pass*
  doctests with wrong expected text.
- **With personal patches** to rustc/rustdoc (line offsets) and
  insta/cargo-insta: yes (`personal/`).
- **Upstream:**
  - insta: filed issue [insta#956] and PR [insta#957] (edition-2024
    merged doctests were not recognized as doctests).
  - rust-lang/rust#73469: a comment was posted.
  - rust-lang/rust's `AGENTS.md` bans LLM-written compiler changes and
    LLM-written public text.  So the rustc patches are personal-use
    only, and must not be offered upstream.
- **Advice for a port:**
  - Use doctests for readable examples.
  - Put bulk-updatable expectations in `#[test]` functions or in
    transcript files with our own `--bless` mode.
  - Keep the `|` prefix on diagram lines, since both tools strip common
    indentation.

[insta#956]: https://github.com/mitsuhiko/insta/issues/956
[insta#957]: https://github.com/mitsuhiko/insta/pull/957

## Practical notes for working on this branch

- Rust toolchain used here:
  - `RUSTUP_HOME=~/sdr-work/rustup`, with
    `PATH=~/sdr-work/rustup-cargo/bin:$PATH`.
  - `RUSTUP_TOOLCHAIN=nightly-2026-10-15` for the web build.
  - Unset `CARGO_TARGET_DIR`.
- After changing Rust, run `rust/build.sh linux debug`.  It copies the
  `.so` into `project/bin`.  A stale `.so` there gave false results once.
- Godot crashes on quit the first time it imports a fresh checkout.
  `export.sh` allows for this.
- The dummy audio driver's clock runs ~2.5% slow.  Headless lag grows
  without any late renders; that is expected.
