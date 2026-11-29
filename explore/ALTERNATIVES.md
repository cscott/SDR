# Engine and speech alternatives

A living document: where SDR could go after the Java/jME2/Sphinx4 code base,
and the proof-of-concept work on this branch (`engine-exploration`) that
will decide it.  Amend it as new information comes in; record decisions in
the log at the end.

Items marked *(verify)* are from memory (as of mid-2026) and should be
checked before we rely on them.

## Requirements

1. Runs well on Linux and is free; open source preferred (Unity acceptable
   for a non-commercial project).  Running elsewhere (Windows, macOS,
   mobile, browser) is a bonus, and mobile-first is on the table.
2. Robust voice input for a large specialized vocabulary (square dance
   calls, Basic through C4), spoken in real time over background music.
3. End-to-end latency, from the end of the spoken call to the dancers
   responding, of about 1 s (2 beats at 120 bpm) at most.
4. Recognizer gives a ranked **N-best** list, so we can pick the best
   hypothesis that parses *and* applies to the current formation.
5. Music is MIDI, so tempo can follow the caller and beats line up exactly
   with dancer beats and game deadlines.

## What we have now

| Piece | Current | Notes |
|---|---|---|
| Rendering | jME2 (`src/net/cscott/sdr/anim`) | 8 dancers, a floor, a HUD.  Any engine can do this. |
| Speech | Sphinx4 + JSGF (`resources/.../recog/*.gram`, ~4000 lines) | 2008-era HMM recognizer. |
| Call parser | ANTLR 3 grammars (`calls/lists/*Grammar.g`) | Must move to ANTLR 4 or another parser anyway. |
| Dance engine | `calls/`, call definitions in `*.calls` DSL | The crown jewel and the bulk of any port. |
| Music | `javax.sound.midi` + `soundbank-deluxe.gm`, `.midi` files | Synth output also serves as the beat clock. |
| Web | GWT webapp (`webapp/`) | The engine already ran in a browser once, via GWT. |

The rendering is undemanding.  The hard, valuable parts are the dance engine
and the speech pipeline, so the choice of engine should follow from what
makes *those* easy and portable.

## Speech (the decision that matters)

The 2014 design (constrain with a grammar, take N-best, filter by
parse + formation) still holds.  What changed:

1. **Constrained decoding is now ordinary.**  Vosk takes a phrase/word list
   per recognizer; whisper.cpp supports GBNF grammar-constrained sampling;
   sherpa-onnx and NeMo models support hotword/context biasing.  The
   grammar can steer decoding, not just filter the output.
2. **Grammar per formation.**  Only calls legal from the current formation
   and program level need weight.  The evaluator can compute that set.
3. **Grammar-driven endpointing.**  Waiting for 300-500 ms of trailing
   silence is usually the biggest latency cost.  A streaming recognizer can
   commit a partial hypothesis once it is a complete parse that no legal
   continuation would extend (e.g. "swing thru" when "swing thru 2½" is
   not possible here).
4. **We know the music.**  The game generates the music, so feed it as the
   reference to acoustic echo cancellation (PipeWire `module-echo-cancel`
   with WebRTC AEC3 on Linux; platform voice-processing I/O on mobile).
   Add RNNoise/DeepFilterNet if needed.  A headset mic helps more than any
   model choice.

### Candidate recognizers

| Recognizer | Licence | Fit |
|---|---|---|
| **Vosk** (Kaldi) | Apache 2.0 | Streaming, CPU, low latency.  Runtime phrase grammar; **N-best with scores** (`SetMaxAlternatives`).  Bindings: C, Python, Java, C#, Node, Go, Rust; WASM build (vosk-browser).  Weaker in noise. |
| **sherpa-onnx** (k2-fsa) | Apache 2.0 | Streaming Zipformer/Parakeet transducers, hotword biasing, ONNX on CPU; C/C#/Java/Kotlin/Swift/Rust/JS(WASM) APIs, Android/iOS builds.  N-best exposure *(verify)*. |
| **whisper.cpp** + GBNF | MIT | Best accuracy and noise robustness; not truly streaming; hallucinates on music-only audio; latency borderline on CPU.  Accuracy ceiling for the bake-off. |
| Moonshine, Kyutai STT | MIT / CC-BY | Newer low-latency models for short utterances.  Worth a run. |
| Android `SpeechRecognizer` | platform | On-device mode; N-best list + confidence scores; biasing strings on API 33+ *(verify)*. |
| iOS `SFSpeechRecognizer` / `SpeechAnalyzer` | platform | On-device; N-best (`transcriptions`); `contextualStrings`; iOS 17+ custom language model built from templates, close to a grammar *(verify; also what iOS 26 `SpeechAnalyzer` offers)*. |
| Web Speech API | browser | `maxAlternatives` in Chrome; grammars ignored; cloud-backed by default, on-device and phrase-biasing extensions are new and Chrome-only *(verify)*.  Too uneven to rely on. |
| Picovoice Rhino | proprietary | Grammar-to-intent: exactly this problem.  Reference point only. |
| LLMs | — | Not in the real-time path (too slow, unpredictable).  If ASR output is close but doesn't parse, fuzzy phonetic matching against the call list is cheaper.  Maybe useful offline, e.g. to generate test phrases. |

### Pipeline

```
mic → AEC/denoise → ASR (streaming, per-formation grammar/hotwords)
    → N-best → parser → evaluator.applies(formation) → pick best
    → choreography timeline → renderer, synced to the music clock
```

Hide the ASR behind one interface, e.g.
`IRecognizer { SetContext(grammar); event Hypotheses(nbest, isFinal) }`,
with one adapter per backend (Vosk, sherpa-onnx, Android, iOS, ...).
Models change every few months; swapping one should not touch the engine.

## Engine options

| Engine | Verdict |
|---|---|
| **Godot 4** (MIT) | First choice.  Linux first-class; exports to Linux, Windows, macOS, Android, iOS, Web.  Mic capture (`AudioEffectCapture`), audio-clock queries for beat sync, native code via GDExtension.  Languages: GDScript, C# (.NET), C++ (GDExtension), Rust (gdext, community). |
| jMonkeyEngine 3 / libGDX | Cheapest port: stay on the JVM, swap only speech and music.  libGDX also targets Android, iOS (RoboVM) and web (GWT/TeaVM). |
| Bevy (Rust) | Pre-1.0, breaking changes every release, weak UI.  Only if we want Rust everywhere. |
| Unity | Best mobile story, C#, but closed and a history of licence changes.  Nothing needed here that Godot lacks. |
| Web stack (three.js / Babylon.js + TypeScript), wrapped with Capacitor for app stores | The natural *mobile/web-first* choice; native speech via Capacitor plugins on phones, WASM ASR on desktop. |
| Unreal | Far more than this game needs. |

### Language for the dance engine

The engine should be a plain library with no engine dependency, so the
transcript tests run with the language's own test runner.

| Language | Port from Java | Desktop | Android | iOS | Web/WASM | Godot | Parser |
|---|---|---|---|---|---|---|---|
| **C#** | Near line-by-line; GC kept | yes | yes (Godot 4.2+) | yes, experimental in Godot | .NET → WASM works standalone; **Godot 4 C# web export unsupported** *(verify)* | first-class | ANTLR 4 C# target |
| **Kotlin Multiplatform** | IntelliJ converts Java → Kotlin automatically | JVM | native language | Kotlin/Native | Kotlin/Wasm | no direct binding | antlr-kotlin (multiplatform) |
| **Rust** | Real rewrite; ownership vs. Java's shared immutable structures | yes | yes | yes | best WASM story | gdext (web experimental) | no maintained ANTLR target; lalrpop/pest/hand-written |
| C++ | Hard: manual memory, slow builds, Java code leans on GC | yes | yes | yes | Emscripten | GDExtension | ANTLR 4 C++ target |
| GDScript | Rewrite in a dynamic language; slow for search-heavy evaluator | via Godot | via Godot | via Godot | via Godot | native | none |
| Java (keep) | none | JVM | Android | RoboVM/GraalVM native image (hard) | TeaVM, CheerpJ (runs the JVM in a browser, a WebStart successor), GraalVM Wasm backend (experimental) | no | ANTLR 4 Java target |

### Rust vs C#

Performance is not the deciding factor:

- **Speech recognition does not run in the host language.**  Vosk (Kaldi),
  sherpa-onnx (ONNX Runtime), whisper.cpp (ggml) and the Android/iOS
  recognizers are native code with NEON/SIMD and NPU/GPU paths.  The host
  passes them an audio buffer 10-50 times a second and reads back text;
  P/Invoke and Rust FFI cost the same, which is nothing.  On mobile the
  battery and thermal budget goes to model inference either way.
- **C# is not necessarily JIT.**  iOS forbids JIT, so .NET on iOS is
  always ahead-of-time compiled (Godot uses NativeAOT there *(verify)*).
  Desktop uses a tiered JIT, which can stall briefly the first time a code
  path runs; ReadyToRun or NativeAOT removes that.  Android uses Mono, JIT
  or AOT.
- **GC pauses** matter only on the audio thread.  .NET gen0 pauses are
  usually around a millisecond; a ~50 ms generator buffer absorbs them.
  Rust has no GC; native synth code (TinySoundFont) in the mix callback
  avoids the question in either language.
- **The dance engine** (formation matching, evaluation of N hypotheses per
  call) should take milliseconds in either language; Rust may be 1.5-3x
  faster on allocation-heavy code.  Measure the Java engine first.

Where they really differ:

| | C# | Rust |
|---|---|---|
| Porting from Java | Near line-by-line: classes, visitors, GC'd shared immutable objects all carry over | Redesign: `Rc`/`Arc` or arenas for shared formations; visitors become `enum` + `match` (nicer for the AST, more work to get there) |
| Parser | ANTLR 4 C# target | No maintained ANTLR target: lalrpop, pest, or hand-written |
| Godot | Official, first-class | gdext (community), good but thinner; web export experimental |
| Web/WASM | Standalone .NET WASM works (multi-MB runtime); no Godot C# web export | Best WASM story, small modules |
| Reuse as a library from native mobile apps (Kotlin/Swift) | Awkward | Natural (UniFFI) |
| Size/startup | Runtime adds MBs; AOT helps | Small, instant |
| Learning curve | New language, Java-like | Already known, not loved |

Doctests (the Java code has 499 `@doc.test` blocks, ~1900 `js>` lines,
in 56 files):

- **Rust**: built in.  Code blocks in `///` comments are compiled and run
  by `cargo test`, with hidden setup lines (`# use ...;`).  They use
  `assert_eq!` rather than comparing printed REPL output, and each is
  compiled code, not a script.  Edition 2024 merges doctests into one
  binary, which fixes their old slowness.  Multi-line expected output
  (formation diagrams) reads well with `indoc!` (strips common
  indentation) or, better, inline snapshots (`insta`'s
  `assert_snapshot!(x, @"...")`, or `expect-test`), which also print
  diffs and can rewrite the expected text in place
  (`cargo insta review`, `UPDATE_EXPECT=1`).  **Tested
  (`rust-doctest-snapshots/`): with stock tools, rewriting works in
  `#[test]` functions but not in doctests**, where the update modes
  silently pass instead.  With personal patches to rustdoc and
  insta/cargo-insta (`personal/`, not for upstreaming), inline snapshots
  in doctests *are* rewritten in place: a workflow jdoctest never had.
  Both tools strip common indentation, so keep the `|` diagram prefix.
- **C#**: nothing built in; XML-doc `<example>` code is never run.  A
  jdoctest equivalent is a small project: extract REPL-style examples
  from the XML docs (or the compiler's XML output), run them with Roslyn
  scripting (`Microsoft.CodeAnalysis.CSharp.Scripting`, the engine behind
  the `csi` REPL), compare printed values.  Snapshot testing (Verify) and
  Polyglot notebooks cover nearby ground.
- Either way the transcript tests (`resources/.../tests/`) port as-is:
  they're data, driven by a test runner.

So: C# unless web, or a single core library shared by native Android/iOS
apps, is a priority; that is where Rust earns its extra cost.

### Why not C++

Godot's C++ path (GDExtension) is for performance-critical modules, not
gameplay code.  The Java engine builds and shares lots of immutable
`Formation`/AST objects and relies on GC; in C++ that becomes ownership
design everywhere.  Builds are slower and errors are worse.  C++ still
earns its place for small native shims (a synth, an ASR binding).

### C# on Linux

- .NET SDK (8 LTS; 10 LTS from Nov 2025) from Debian/Ubuntu or Microsoft
  apt repos, or `dotnet-install.sh`.  The `dotnet` CLI does new/build/test/
  run/publish; projects are small XML files; NuGet for packages.
- Editors: JetBrains Rider (free for non-commercial use), VS Code with the
  C# extension (MIT) — the Dev Kit add-on has a VS-style licence — or any
  editor via the Roslyn/OmniSharp language server.
- Tests: xUnit or NUnit.  No jdoctest equivalent; the transcript tests port
  directly.
- Godot needs its separate ".NET" editor build.

## Cross-platform and mobile-first

- **Godot + C#**: Linux/Windows/macOS/Android/iOS, but no web.
- **Godot + GDScript/Rust**: every platform including web, but no C#.
- **Web-first** (TypeScript front end, engine compiled to WASM, Capacitor
  for phones): runs everywhere with one build; uses native speech on
  phones; desktop browsers run a WASM recognizer (Vosk or sherpa-onnx; small
  models are fine; WebGPU helps whisper-class models).
- **Kotlin Multiplatform**: smallest port from Java; Android-native with
  direct access to `SpeechRecognizer`; iOS via Kotlin/Native; web via
  Kotlin/Wasm; Compose Multiplatform for UI, but no game engine (2D canvas
  would be enough for dancers).

Yes, the dance engine can be compiled to WASM from C#, Rust, Kotlin, C++
or even Java (TeaVM/GraalVM).  Rust and C++ give the smallest, fastest
modules; .NET and Kotlin ship a runtime (a few MB).

Native mobile recognizers are tempting (hardware-accelerated, on-device,
N-best, some biasing), but their behaviour differs per OS and version and
can't be tested on Linux.  The `IRecognizer` abstraction keeps both
routes open: start with Vosk/sherpa-onnx everywhere, add native adapters
later.

## MIDI and the game clock

MIDI stays: the tempo follows the caller and beats align exactly with the
dancers.  The right design is the same in any engine:

- **Own the sequencer, and make the synth's output the master clock.**
  Render audio in the engine's mix callback; advance the MIDI sequence by
  the number of samples rendered; tempo = ticks per sample.  The current
  beat is then exact (samples rendered ÷ samples per beat), and changing
  tempo is just changing that rate.
- Game logic derives dancer time from the audio clock (in Godot,
  `AudioServer.get_time_since_last_mix()` and `get_output_latency()`),
  never from wall-clock time.
- Since we generate the music, it is also the AEC reference signal.

Rendering MIDI to OGG would lose all of that; don't.

Options in Godot:

| Option | Work | Notes |
|---|---|---|
| **MeltySynth** (C#, MIT) feeding `AudioStreamGenerator` | Smallest: pure managed code, a SoundFont synth with a MIDI sequencer *(verify API)*. | Push frames from `_Process`; keep the buffer short (~50 ms) for tempo changes to land quickly.  Clock = frames pushed − frames still queued. |
| **TinySoundFont + TinyMidiLoader** (C, MIT, single header) in a GDExtension `AudioStreamPlayback::_mix` | A few hundred lines of C++, plus godot-cpp build setup. | Runs on the audio thread: sample-accurate.  Compiles for every platform including WASM and iOS. |
| FluidSynth in a GDExtension | Same shape as TinySoundFont, more build work. | Better sound (reverb/chorus), but LGPL-2.1: dynamic linking only, awkward on iOS/web; don't use its own player/audio driver threads. |
| rustysynth (Rust port of MeltySynth) | For the Rust/gdext path. | |

Pick MeltySynth if we go C#; otherwise TinySoundFont.

## Proof-of-concept plan (this branch)

1. **Speech bake-off, before porting anything.**
   - Corpus: 30-60 min of real calling over the game's music, with
     ground-truth text and timestamps; with a headset mic and with a
     room mic.
   - Harness (Python): generate the phrase list/grammar from the call
     database; run Vosk, sherpa-onnx, whisper.cpp (and native mobile
     recognizers if mobile-first); N-best → parse → formation filter.
   - Measure: call accuracy, end-of-speech → decision latency, effect of
     AEC.
2. **MIDI clock spike**: play a `.midi` file through a SoundFont synth in
   Godot with live tempo changes and a beat-locked animation.  **Started
   in `godot/`** (Rust GDExtension: TinySoundFont/rustysynth, Vosk with
   the call grammar, AEC3 against the music; a bench binary and a
   freestyle demo app).  See `godot/README.md`.
3. Choose the platform/language from 1 and 2; port the dance engine and
   get the transcript tests passing.
4. Build the front end; wire in the winning recognizer.

## Open questions

- How important are web and mobile, versus desktop Linux?  This picks
  between Godot + C#, Godot + Rust/GDScript, Kotlin Multiplatform and a
  web-first stack.
- Headset mic required, or room mic over speakers?

## Decision log

- 2026-10-29, leaning (not decided): **Rust** for the dance engine.
  - The doctest exploration showed Rust supports a jdoctest-like style,
    and (with personal patches to rust and insta) can even update
    expected results in place when the code changes, which jdoctest
    can't.
  - One library shared by native apps on every platform, and no GC
    pauses.
  - `match` suits the engine's style of code.
  - The harder Java→Rust port is acceptable (Claude helps with it).
  - Next: a "realistic" performance test of speech, music and Godot on
    web, Android and Linux (and Windows/iOS), with speech and MIDI
    engines pluggable so several can be compared: `godot/`.
- 2026-11-29, decided: **the dance engine stays in Java**, reversing
  the entry above.  Details and the plan from here: `PLAN.md`.
  - The Java engine has had more work since; a port would redo it.
  - A native game reaches it through a coarse message interface: ART
    on Android, a GraalVM Native Image library (or a bundled JRE) on the
    desktop, a server (later TeaVM) on the web.
  - The audio core stays one engine-independent Rust crate, and owns its
    audio I/O; Godot owning it caused most of the echo trouble.
  - The game engine (Godot or Bevy) is open again.
  - Calls and suffixes become separate utterances, reassociated by the
    Java engine; continuations are marked `...`.
