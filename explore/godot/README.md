# Speech, music and Godot: a proof of concept

A Godot app that plays MIDI through a SoundFont synth, bounces a ball on
the beat, and recognizes square dance calls from the microphone while the
music plays.  It exists to measure speech, music and Godot on each
platform we care about (web, Android, Linux; Windows and iOS too), so
every part is pluggable:

| Part | Trait / switch | Implementations now |
|---|---|---|
| MIDI file loader | `song::Loader` | `midly` (Rust), `tml` (TinyMidiLoader, C) |
| Synth | `synth::Synth` | `tsf` (TinySoundFont, C), `rustysynth` (Rust) |
| Echo canceller | `aec::EchoCanceller` | `none`, `aec3`, `aec3-ns`, `aec3-linear` (WebRTC AEC3, `aec3` crate) |
| Recognizer | `asr::Recognizer` | Vosk (`libvosk` loaded at run time) |
| Grammar use | `asr::GrammarMode` | `open`, `phrases`, `bigram-cover`, `fst` |

```
rust/sdr-sound/   the engine-independent library, and the sdr-bench binary
rust/sdr-godot/   GDExtension: SdrMusic (AudioStream), SdrListener (Node)
project/          the Godot project (the freestyle demo)
calls.gram        a small call grammar (JSGF-like)
web/sdr-vosk.js   the web page's side of the web recognizer
setup.sh          fetches libvosk, the model, Godot and vosk-browser
export.sh         builds and exports to build/linux, build/android, build/web
TESTING.md        building and testing on each platform; recording; retrospective
```

## Running it

```sh
./setup.sh                       # Linux x86_64; needs timgm6mb-soundfont
rust/build.sh linux              # into project/bin
deps/Godot_v4.7.2-stable_linux.x86_64 --path project
```

Talk into the microphone: "heads square thru four", "all eight circulate",
"swing your partner", ...  The window shows the partial result, the calls
heard (✔ a call, ✘ something else), how long after the audio each took,
and the load of each stage.  The slider changes the tempo while the
music plays; the drop-downs switch grammar mode, echo canceller and
synth.  **● Record** saves the microphone, the music and the echo
canceller's output, prompting for calls, as test data for each
platform and device: see [TESTING.md](TESTING.md#recording-test-data).
Paths can be overridden with `SDR_DEPS`, `SDR_SF2` and
`SDR_MIDI` (default: the repo's `miss-sawyer.midi`).

Headless check (no window, no sound card needed): prints the beat clock
against wall time and recognizes a WAV file.

```sh
espeak-ng -w /tmp/call.wav "heads square thru four"
deps/Godot_v4.7.2-stable_linux.x86_64 --headless --path project -- --wav /tmp/call.wav --seconds 4
```

The Godot editor binary loads the *debug* library, so for load numbers
build `--release` and point `sdr.gdextension`'s debug entry at it (or
export a release build).

The bench, for repeatable numbers without a microphone:

```sh
cd rust
cargo run --release --bin sdr-bench -- grammar ../calls.gram
cargo run --release --bin sdr-bench -- asr              # ~2 min
```

`asr` speaks calls (and some non-calls) with espeak-ng in four voices,
mixes them with the music through a simulated room (40 ms delay plus
reflections, some noise), and runs every grammar mode against every
scene.

## Exporting

[TESTING.md](TESTING.md) has the full setup for each platform, what to
test, and a retrospective of the three builds (what they share, each
one's weaknesses, and what to try next).

`./export.sh linux|android|web [debug|release]` builds the extension
for the platform (`rust/build.sh`), then exports with Godot's headless
editor into `build/<platform>/`.  It needs Godot 4.7.2's export
templates in `~/.local/share/godot/export_templates/4.7.2.stable/`.

- **Linux**: `build/linux/sdr-poc.x86_64`, with `libvosk.so` beside it.
  The model is in the `.pck`; the first run copies it to `user://`.
- **Web**: `build/web/`; serve it over HTTP (`python3 -m http.server`
  in that directory) and open `index.html`.  It needs a nightly Rust
  with `rust-src` and the `wasm32-unknown-emscripten` target, and
  emsdk 4.0.11 activated (`source emsdk_env.sh`); `RUSTUP_TOOLCHAIN`
  picks the nightly.  The model is downloaded by the page as
  `vosk-model-small-en-us-0.15.tar.gz` (41 MB; vosk-browser keeps it in
  IndexedDB after that), and `fst` mode's as `...-fst.tar.gz`.
- **Android**: `build/android/sdr-poc.apk`, arm64 only.  Needs
  `ANDROID_NDK_HOME` (NDK 29), the Android SDK with build-tools set as
  Godot's `export/android/android_sdk_path` editor setting, a debug
  keystore, and Java 17+.  The model is in the APK and is copied to
  `user://` on first run; the app asks for the microphone at start.

## The web build

- **Single-threaded.**  The export uses Godot's no-threads templates, so
  it needs no cross-origin isolation headers (any static server works).
  `SdrListener` runs its pipeline in the main loop instead of a thread
  there.
- **Recognizer**: vosk-browser, a separate Emscripten build of Vosk that
  runs in its own web worker.  `web.rs` sends it the cleaned audio (as
  base64 16-bit PCM, one `JavaScriptBridge.eval` per frame) through
  `web/sdr-vosk.js`, and polls for results.  The `Recognizer` is a
  bridge (`asr::bridge`): the answer to `finish()` comes back a few
  frames later, which the pipeline allows for.  vosk-browser gives no
  n-best alternatives.  Load: 2.8-3.6 s to load the model in headless
  Chrome.
- **gdext quirks**: gdext 0.5 leaves `JavaScriptBridge` out of its
  bindings on this target (its build script tests `cfg!(target_os)`,
  which is the host's), so `web.rs` calls it by name through
  `Engine.get_singleton`.  Panics must abort: Godot's templates are
  built without exceptions, so Rust's unwinding (WebAssembly exceptions)
  has no `__cpp_exception` tag to import and the module fails to link.
  And nothing may start threads: midly's `parallel` feature (rayon) is
  off for that reason.
- **Audio**: `audio/general/default_playback_type.web` is Stream, so
  `SdrMusic` goes through Godot's own mixer (the browser's sample
  playback can only play recorded streams).
- **Tested** in headless Chrome 156 with a fake microphone playing
  espeak calls: everything loads and calls are recognized.
  "heads square thru four" 8/8, "all eight circulate" 5/8.  The misses
  are an early commit on a partial that guessed "circulate" before it
  was said: the final result then says "all eight", and the rest of the
  word becomes a separate utterance ("eight").  The same audio natively
  gets 6/6.  Not yet understood; it may be the worker's lag (the
  `finish()` arrives several frames after the partial that caused it).

## The music clock

The sequencer runs in Godot's audio thread, inside
`AudioStreamPlayback::_mix`: it renders each block with the synth and
advances the song by exactly the frames rendered.  Tempo is a rate,
changed by an atomic the game writes; the beat count is kept as
*beat at the last tempo change + frames since × beats per frame*, so it
never drifts.  After each block it publishes (seqlock) the beat and frame
count.  The game reads `beat_now()`: the last block's beat, moved on by
`AudioServer.get_time_since_last_mix()` less `get_output_latency()`.

Headless, with Godot's dummy audio driver, the extrapolated beat stays
within ~0.05 beat of the block's own and lags wall time by ~1.5% (the
dummy driver's own clock, not ours).  This needs checking on real sound
cards: that is part of what the app is for.

The music is also the echo reference: the playback writes what it played
to a lock-free ring that the listener reads.

## Constraining Vosk to the grammar

Vosk takes a grammar only as a JSON list of phrases, and only with models
that have a lookahead graph (`HCLr.fst` + `Gr.fst`, as the small models
do).  Reading `recognizer.cc` (`UpdateGrammarFst`): it turns the list into
a **bigram** language model (discount 0.5) that backs off to unigrams.  So
the grammar is a *soft* constraint: Vosk can still produce any sequence
of the listed words, and `[unk]` for anything else.  Words not in the
model are dropped with a warning.

That gives three ways to give it our grammar, plus none:

- `open`: no grammar.  The full model.
- `phrases`: every phrase the grammar generates (1100 for `calls.gram`).
  It is expanded in `grammar.rs`, with a cap.  A grammar with a big
  `<number>` rule or nesting soon gets too big for this.
- `bigram-cover`: since Vosk only keeps bigrams anyway, send the smallest
  set of phrases that contains every bigram the grammar allows.  It is
  built from the minimal DFA of the grammar: each (in-word, out-word)
  pair at each state, plus sentence start and end, then one shortest
  sentence through each uncovered pair.  For `calls.gram`, that is 543
  phrases instead of 1100, with the same bigrams (their probabilities
  differ).
- `fst`: a *hard* constraint.  Vosk reads `graph/Gr.fst` as any OpenFst
  type, and takes word IDs from `graph/words.txt` when the FST has no
  symbol table.  So we write our own `Gr.fst`: the grammar's DFA as an
  OpenFst acceptor over the model's word IDs (`rustfst`), with
  −log(1/choices) weights and an `[unk]` path that costs 8.  We put it in
  a copy of the model directory (symlinks), in a cache.  Compiling takes
  2 ms.

`sdr-bench grammar` for `calls.gram`: 107 words, 1100 phrases (4309
words), DFA 93 states / 342 arcs, 689 bigrams, cover 543 phrases; every
word is in the small model.

**The grammar also ends utterances.**  Vosk waits for about half a
second of silence before it gives a final result.  We check each partial
against the DFA instead.  If it is a complete call that nothing can
extend ("heads square thru four"), we end the utterance at once.  If it is
complete but could go on ("heads square thru"), we end it after 300 ms with no
change.  This takes the end-of-speech → result latency from ~400 ms
(p50; 1.1 s p90) to around zero.  The grammar often commits before the
last syllable has died away.

## Bench results

46 utterances (40 calls, 6 non-calls), 150 s of audio, speech at the same
level as the music's echo (0 dB SER).  Cells: calls right of 40 (and
non-calls rejected of 6, for quiet).  Linux x86_64, release build.

| scene | open | phrases | bigram-cover | fst | ERLE |
|---|---|---|---|---|---|
| quiet | 9 (6/6) | 35 (3/6) | 34 (4/6) | 34 (1/6) | |
| music, no AEC | 0 | 11 | 10 | 16 | |
| music + aec3 | 0 | 6 | 5 | 5 | 20 dB |
| music + aec3-ns | 0 | 10 | 8 | 7 | 22 dB |
| music + aec3-linear | 0 | 25 | 21 | 21 | 6 dB |
| quiet + aec3 | 7 | 35 | 35 | 35 | |

- **A grammar is essential**: open recognition gets 9/40 even in quiet
  (espeak's voices are hard for it).  The grammar modes get 34-35.
- **AEC3's suppressor hurts recognition.**  Its full output has the most
  echo removed (20 dB) and the worst accuracy; its *linear* filter's
  output (before the non-linear suppressor) removes only 6 dB but more
  than doubles accuracy.  ASR wants a signal that is undistorted more
  than one that is quiet.  Linear ERLE stays at ~6 dB even with a 40- or
  80-block filter; the reason is still open (the simulated room, or the
  delay estimator, which says 32 ms against a true 40 ms).
- `fst` has the best latency (p90 ~80-100 ms) but rejects few non-calls:
  a hard grammar forces everything into a call, so a confidence
  threshold will be needed.  `phrases` is the best overall now.
- Cost, per second of audio: grammar-mode Vosk ~2% of a core, open ~6-10%;
  the worst single call 11-22 ms (grammar) vs. 120-190 ms (open).
- Results move by ±3 between runs: treat differences smaller than that
  as noise.

## Platform notes

- **Linux**: done, as above.
- **Android**: `vosk-android`'s `libvosk.so` (0.3.75 from Maven Central,
  arm64, built for 16 KB pages, which Android 15+ checks for) is packaged as the
  extension's dependency and loaded by name (`libloading`); the model is
  in the APK and copied out to `user://` on first run (Vosk wants real
  files).  The preset asks for RECORD_AUDIO.
- **Web**: see above.  Browsers have their own AEC, but it does not know
  about audio we mix ourselves unless the music plays through a WebAudio
  output the browser can see.
- **Windows / iOS**: `vosk-win64`; iOS has no prebuilt libvosk (build
  it, or use the platform recognizer behind the same trait).

## Next

- Run the demo on real hardware: Linux desktop, an Android phone, the
  web export, and record each setup (TESTING.md).  Measure the beat clock against the sound card, and the
  speech results with a real voice and real speakers.
- More recognizers behind `Recognizer`: sherpa-onnx (streaming
  zipformer, with hotwords/contextual biasing), whisper.cpp, and the
  platform recognizers (Android `SpeechRecognizer`, Web Speech API).
- A confidence threshold for `fst` mode; partial-result endpointing
  tuned on real speech.
- Why AEC3's linear filter converges to so little.
