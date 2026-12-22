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
| Echo canceller | `aec::EchoCanceller` | `none`, `kalman` (ours), `aec3`, `aec3-ns`, `aec3-linear` (WebRTC AEC3, `aec3` crate) |
| Sound device | `io` | AAudio, cpal; or Godot's own, with `-- --audio godot` and on the web |
| Music | `io::Music` | `Player` (a recording and its beat map), `Sequencer` (MIDI) |
| Recognizer | `asr::Recognizer` | Vosk (`libvosk` loaded at run time) |
| Grammar use | `asr::GrammarMode` | `open`, `phrases`, `bigram-cover`, `fst` |

```
rust/sdr-sound/   the engine-independent library, and the sdr-bench binary
rust/sdr-godot/   GDExtension: SdrAudio (Node), SdrMusic (AudioStream), SdrListener (Node)
project/          the Godot project (the freestyle demo)
calls.gram        a small call grammar (JSGF-like)
sequences.txt     call sequences that dance, to ask for when recording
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
cargo run --release --bin sdr-bench -- replay RECORDING.wav
```

`replay` runs a recording from the demo's Record button (TESTING.md)
through the recognizer again, and scores what it hears against the
prompts; `--gaps N` replays only the room tone between the calls.

`asr` speaks calls (and some non-calls) with espeak-ng in four voices,
mixes them with the music through a simulated room (40 ms delay plus
reflections, some noise), and runs every grammar mode against every
scene.

## The sound device

`SdrAudio` opens the speaker and microphone itself (`sdr-sound/src/io`), so
Godot's audio is not used, except on the web and with `-- --audio godot`.
Each microphone sample is paired with the one leaving the speaker at that
moment, so the echo comes a few milliseconds after its reference and stays
there.  Linux needs `libasound2-dev`.

```sh
SDR_SONGS=DIR ./setup.sh     # recordings to play: NAME.ogg + NAME.beats.json (../music)
godot --path project -- --song NAME --echo kalman    # also --preset, --bursts, --asr none
cd rust
cargo run --release -p sdr-sound --features cpal --bin sdr-io -- NAME.ogg NAME.beats.json    # the device alone
cargo run --release -p sdr-sound --bin sdr-aec -- --align ../../../recordings/2026-10-*.wav
```

`sdr-aec` compares echo cancellers by level.  On the six loud October
recordings, with the reference shifted to follow the delay as `io` would
(speech is the volume-0 recording, added to the microphone):

| | echo taken off | speech over the rest | harm to speech | CPU |
|---|---|---|---|---|
| `aec3-linear` | 4.3 dB | 1.8 dB better | 3.9 dB below it | 0.8% |
| `aec3` | 13.0 dB | 4.2 dB better | 3.6 dB below it | 0.8% |
| `kalman` | 5.7 dB | 2.4 dB better | 18.8 dB below it | 0.35% |

- AEC3's harm is overstated: its high-pass filter shifts phases, which
  this counts.
- Longer AEC3 filters (26 and 50 blocks) take off no more than 13.
- From the coherence between microphone and reference in short stretches, no
  fixed linear filter could take off more than about 8 dB (8.5 in 235706,
  7.6 in 234842).  The rest is distortion in the loudspeaker, and the room.
- **None of this says which hears more calls.**  That needs Vosk's model:
  `sdr-bench replay --aec NAME`.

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

The sequencer also watches for underruns.  The output asks for frames
at its sample rate, so wall time since the first block, less the frames
rendered, is a lag that stays put while the output keeps up.  Late
callbacks only add to it, so it is taken as its least over each 100 ms.
A step up of more than 8 ms is a late render.  If the output's buffer
covered it, the renders catch up and the lag falls back; if the lag
stays up, the speaker played a gap that long (a hiccup), and the echo
now comes that much later than the reference.  The stats line shows the
late renders and the lag, and a recording labels each move of the lag
by 8 ms or more.  The dummy driver's slow clock adds about 2.5 ms a
window: no late renders, but the lag grows.  (The first version of this
added up the steps and never took off the falls: on the phone it
counted 105 "underruns", 1100 ms, in 78 s, though only some were
heard.)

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
- `phrases`: every phrase the grammar generates (1857 for `calls.gram`).
  It is expanded in `grammar.rs`, with a cap.  A grammar with a big
  `<number>` rule or nesting soon gets too big for this.
- `bigram-cover`: since Vosk only keeps bigrams anyway, send the smallest
  set of phrases that contains every bigram the grammar allows.  It is
  built from the minimal DFA of the grammar: each (in-word, out-word)
  pair at each state, plus sentence start and end, then one shortest
  sentence through each uncovered pair.  For `calls.gram`, that is 586
  phrases instead of 1857, with the same bigrams (their probabilities
  differ).
- `fst`: a *hard* constraint.  Vosk reads `graph/Gr.fst` as any OpenFst
  type, and takes word IDs from `graph/words.txt` when the FST has no
  symbol table.  So we write our own `Gr.fst`: the grammar's DFA as an
  OpenFst acceptor over the model's word IDs (`rustfst`), with
  −log(1/choices) weights, an `[unk]` path that costs 8, and an empty
  path for silence (see below).  We put it in a copy of the model
  directory (symlinks), in a cache.  Compiling takes 2 ms.

`sdr-bench grammar` for `calls.gram`: 116 words, 1857 phrases (8137
words), DFA 125 states / 560 arcs, 764 bigrams, cover 586 phrases; every
word is in the small model.  (It grew from 1100 phrases to take the
calls of `sequences.txt`; the bench results below are from before.)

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
| quiet | 9 (6/6) | 35 (3/6) | 34 (4/6) | 34 (2/6) | |
| music, no AEC | 0 | 11 | 10 | 15 | |
| music + aec3 | 0 | 6 | 5 | 4 | 20 dB |
| music + aec3-ns | 0 | 10 | 8 | 6 | 22 dB |
| music + aec3-linear | 0 | 25 | 21 | 21 | 6 dB |
| quiet + aec3 | 7 | 35 | 35 | 35 | |

(`fst` with its silence path and a 0.6 confidence minimum; see below.)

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
  a hard grammar forces everything into a call.  Word confidences help
  (below), but `phrases` is still the best overall on the bench.
- Cost, per second of audio: grammar-mode Vosk ~2% of a core, open ~6-10%;
  the worst single call 11-22 ms (grammar) vs. 120-190 ms (open).
- Results move by ±3 between runs: treat differences smaller than that
  as noise.

## Confidence in `fst` mode

The first recording from a phone (Pixel 7, speakerphone, music at volume
0, 18 prompted calls) was heard 17/18 in `fst` mode, the 18th as a
shorter call.  But in use, `fst` "heard" calls in silence, mostly
"zoom".  Replaying only the room tone between that recording's calls
(`sdr-bench replay --gaps 15`, 315 s) gave 57 false calls, one about
every 5 s: "hinge", "zoom", "run".  The 5 s is Kaldi's endpoint rule for
silence with nothing decoded.  `Gr.fst` had no empty path, so when that
rule ended an utterance of silence, the best path had to go through a
word: a one-word call, or `[unk]` if that was cheaper.

Two fixes, both on by default:

- **A path for silence.**  `Gr.fst`'s start state is final, at cost 0
  (`vosk::SILENCE_COST`), so silence decodes to nothing.  The false
  calls in room tone went from 57 to 0 (also through `aec3-linear`), with
  the 17 calls still right, and the bench no worse (the table above).
- **Word confidence.**  With `vosk_recognizer_set_words` and no n-best
  list, Vosk gives each word a confidence: its posterior in the lattice
  (minimum Bayes risk), 0..1.  In `fst` mode we ask for that instead of
  alternatives (every alternative is a call anyway).  A call whose least
  sure word is below `Config::min_word_confidence` (0.6) is not taken;
  the demo shows it as ✘ with its confidence, and the "Min confidence"
  drop-down changes the minimum.  The n-best "confidence" Vosk gave
  before is a total score, not comparable between utterances.

What a minimum would keep, on the bench (calls heard: right / another
call than the one said / something not a call):

| scene | none | 0.6 | 0.7 | 0.8 | 0.9 |
|---|---|---|---|---|---|
| quiet | 34/6/5 | 34/6/4 | 34/4/4 | 34/3/4 | 33/2/4 |
| music + aec3-linear | 21/19/6 | 21/12/4 | 21/10/4 | 21/10/3 | 20/9/3 |
| music, no AEC | 16/16/2 | 15/14/2 | 15/13/2 | 14/10/2 | 12/10/2 |

So a minimum removes a third to a half of the wrong calls and costs
almost no right ones.  But it doesn't reject most non-calls: a
non-call that sounds like a call gets high confidence.  On the phone
recording, the least sure word of a right call was 0.62 ("ends" in
"ends spin the top", at the very start), which is why the default is
0.6 rather than 0.7.  More real recordings should set it.

Word durations would be another signal: the false "hinge"s spanned
0.8-5 s, where real words take 0.2-0.5 s.  With the silence path there
were none left to catch, so the pipeline doesn't use it yet.

The second phone recording (same phone, music at moderate volume, 28
calls, `aec3-linear`) was heard 26/28 live, with no false calls.  The
first miss was "do si do" for "do sa do", which the grammar treats as
the same call, but `replay` counts as wrong.  The second was "heads"
for "head gents", rejected live at 0.56 (0.67 on replay, so a replay
takes it).  But its reference channel is all zeros, as is the first
recording's: the echo canceller never saw the music.  The listener
used to take the music's reference for good, so after the first restart
(any change in the drop-downs) it had none.  Now the listener shares
it, and drops what the microphone and the music queued while the model
loaded, so that the two start together.  A phone recording with music
and echo cancellation is still to come.

The third (after that fix: the reference is there, and the canceller's
delay estimate is 304 ms) was heard 15/16 live, one wrong ("ends swing
thru" for "ends split circulate") and one rejected ("turn out", 0.53,
for "boys turn out"); its room tone, replayed ×10, gave no calls.  But
at that volume (the same as the second's) little music reaches the
microphone: between calls the mic is at -45 to -53 dBFS in both, about
as in the muted first, while speech is at about -24.  The third's mic
correlates with its reference at 0.01; in the second the music can be
found, by correlating with the third's reference, but it is as quiet.
So neither tests the canceller; a louder recording is to come.  Replayed, `aec3-linear` and no canceller got the
same calls right (15/16); `aec3` and `aec3-ns`, whose non-linear stage
distorts speech, got 13 and 12.

The next three were loud (phone at about 3/4 volume; between calls the
mic is at -18 to -20 dBFS, speech at -16), and the calls came from
`sequences.txt`: mainstream-1 (28 calls: 20 right live, 3 wrong, 5
with nothing heard), mainstream-2 (20: 12, 5, 3) and mainstream-2 again
with rustysynth for tsf (20: 14, 3, 3).  The canceller took only about
1 dB off.  The cause was not the canceller.  It was Godot's
`AudioStreamMicrophone`.  That plays the driver's input buffer at the
output's pace: when the input is late it pads with silence (on the
Pixel 7, 8.7 ms of exact zeros about 0.4 times a second), and when it
is far behind it skips ahead (about 165 ms every 45 s).  So the delay
from the reference to the mic climbed 3.5-4 ms/s in 8.7 ms steps and
then jumped back, and AEC3 never caught up.  The misses bunch up after
the jumps.  Both synths do it, and so did the quieter third recording,
where the echo was too faint to matter.  Following the measured delay
by hand, a linear filter could have taken 4-5 dB off these recordings,
not 1.  The listener now reads the input buffer itself, through
`AudioServer.get_input_frames` (in Godot 4.7, marked
experimental), at `get_input_mix_rate`, with no player or capture bus.
That gives every sample the microphone delivered, in order, and
nothing else.  It works headless on the web (Chrome's fake
microphone).  On the phone, the first recording with it (mainstream-1,
loud) has no padding and no creep.  Replayed, `fst` with `aec3-linear`
got 25 of 28 right, with 1 wrong.  The same calls before the fix got
20.  That recording was made in `phrases` mode, which got 19 right live
and 17 on replay.  Two things are left:
the delay still steps now and then, by about 23 ms (one Android output
buffer of 1024 frames), and, where it holds, the echo is almost all
linear (mic and reference coherent at 0.9 and up: a linear filter could
take 10-14 dB off) but AEC3 takes off only 2-4.  (Too hopeful: about 8
is the limit.  See "The sound device".)

The next (mainstream-1, `fst`, tsf) got 26 right and 2 wrong live: the
best yet.  The delay holds at about 186-190 ms but jumps by about +23 ms
for a moment eight times in 76 s, and hiccups could be heard in the
music, with tsf as with rustysynth.  The two are probably the same
thing: an output underrun (see "The music clock"), which the next build
counts.  Replayed, its own cleaned channel got only 22 right: the bench
splits "heads lead right while the sides u turn back" and "spin the top
twice" at a pause, where live heard each whole, so the bench and the
live listener differ somewhere in how they end utterances.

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
- Set `fst` mode's confidence minimum from more real recordings, with
  the music on; partial-result endpointing tuned on real speech.
- Which echo canceller hears the most calls ("The sound device", above),
  and where
  the remaining 23 ms delay steps come from (underruns, now counted?).
- Why the bench, replaying a recording's own cleaned channel, ends some
  utterances where the live listener did not.
- Why the echo delay in 2026-10-30-000836 fell from 139 ms to below 0
  over 38 s, where 235706's held.

## How far down the right call is

`sdr-bench replay --nbest N` asks Vosk for N alternatives (in `fst`
mode too; it then gives no word confidences) and says where the
prompted call is among them.  With the model's `--lattice-beam=2.0`
there are hardly any: one or two.  With 10 (a copy of the model whose
`conf/model.conf` says so, passed as `--model`), over the seven phone
recordings' cleaned channels, 51 utterances had the wrong call (or
none) on top.  Of those, the prompt was second in 8, in the top 3 in
13, the top 5 in 16 and the top 10 in 18.  The other 33 do not have it:
11 of them are a piece of the call, where the grammar ended the
utterance at a pause after words that are a call already ("heads lead
right" | "while the sides u turn back", "tag the line" | "face
right"), and the rest are noise or a call the decoder never
considered.  The three recordings made after the microphone fix
(234842, 235706, 000836) had 18 such utterances: 3 in the top 2, 5 in the top 3, 7 in
the top 5 or 10, 6 pieces of the call.

So filtering by what can be danced from the formation could fix about a
third of the misses, where the calls above the right one could not be
danced there ("cloverleaf" for "four ladies chain" from a squared set).
It cannot tell "eight chain four" from "eight chain thru", or "trade"
from "ends trade".  The pieces of calls want a different fix: wait
longer at a pause when the grammar can go on from the words so far.
