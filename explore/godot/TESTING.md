# Building and testing the PoC

How to build the demo for Linux, Android and the web, what to try on each,
and how to record test data.  The README describes how the demo works;
this file is the checklist.

## Status

| Platform | Built | Tested |
|---|---|---|
| Linux x86_64 | yes | headless only (dummy audio driver): the clock, a WAV file through the recognizer, a recording |
| Web | yes | headless Chrome 156 with a fake microphone (espeak calls): loads, recognizes, records, downloads |
| Android arm64 | yes (debug APK, 96 MB) | **not run**: no device or emulator here |

Nothing has run yet with a real sound card, a real voice or a real room.
That is what this round of testing is for.

## Prerequisites

Everything is built on Linux x86_64.

- **Common**: `./setup.sh` (it fetches libvosk, the Vosk model, Godot 4.7.2
  and vosk-browser into `deps/`, and fills `project/data` and
  `project/bin`).  Debian's `timgm6mb-soundfont`, or set `SDR_SF2`.
  Rust (stable is enough for Linux and Android; the web needs nightly).
- **Godot's export templates**, for any export:
  `Godot_v4.7.2-stable_export_templates.tpz` from Godot's GitHub release,
  unzipped so that its `templates/` contents are in
  `~/.local/share/godot/export_templates/4.7.2.stable/`.
- **Web**:
  - nightly Rust with `rust-src` and the target:
    `rustup toolchain install nightly --component rust-src --target wasm32-unknown-emscripten`.
    `rust/build.sh` uses the toolchain named `nightly` unless
    `RUSTUP_TOOLCHAIN` says otherwise.  Tested with `nightly-2026-10-15`.
    To pin that one, install it by name and set
    `RUSTUP_TOOLCHAIN=nightly-2026-10-15` when you build.
  - emsdk 4.0.11, from <https://github.com/emscripten-core/emsdk>.
    That is the Emscripten version Godot 4.7's web templates are built
    with.  emsdk installs into its own directory, anywhere:
    ```sh
    git clone https://github.com/emscripten-core/emsdk.git
    cd emsdk && ./emsdk install 4.0.11 && ./emsdk activate 4.0.11
    ```
    Then `source <emsdk>/emsdk_env.sh` in the shell that builds.  It
    puts `emcc` on the `PATH`, which the `cc` crate and rustc's linker
    need.
- **Android**:
  - `rustup target add aarch64-linux-android`.
  - Java 17 or later (tested with OpenJDK 21).
  - The Android SDK.  No Android Studio is needed, only Google's
    command-line tools, which contain `sdkmanager`.  Get the "Command
    line tools only" zip for Linux from
    <https://developer.android.com/studio#command-tools>.  Tested with
    `commandlinetools-linux-16111833_latest.zip` (cmdline-tools 23.0),
    from `https://dl.google.com/android/repository/`.  sdkmanager
    insists on finding itself at `<sdk>/cmdline-tools/latest/`, so
    unzip it there:
    ```sh
    sdk=~/android-sdk
    mkdir -p $sdk/cmdline-tools && cd $sdk/cmdline-tools
    unzip ~/Downloads/commandlinetools-linux-*_latest.zip && mv cmdline-tools latest
    latest/bin/sdkmanager --sdk_root=$sdk --licenses     # accept them
    latest/bin/sdkmanager --sdk_root=$sdk "platform-tools" "build-tools;35.0.1" \
        "platforms;android-35" "ndk;29.0.14206865"
    ```
    `adb` is then in `$sdk/platform-tools`.  Set
    `ANDROID_NDK_HOME=$sdk/ndk/29.0.14206865` when you build.
  - Godot's editor settings (`~/.config/godot/editor_settings-4.7.tres`):
    ```
    export/android/android_sdk_path = "<sdk>"
    export/android/java_sdk_path = "/usr/lib/jvm/java-21-openjdk-amd64"
    export/android/debug_keystore = "<path>/debug.keystore"
    export/android/debug_keystore_pass = "android"
    ```
  - A debug keystore:
    `keytool -genkeypair -keystore debug.keystore -alias androiddebugkey -storepass android -keypass android -keyalg RSA -validity 10000 -dname CN=Android\ Debug,O=Android,C=US`.

## Building

```sh
./export.sh linux release      # build/linux/sdr-poc.x86_64 + libvosk.so

source <emsdk>/emsdk_env.sh    # once per shell
./export.sh web release        # build/web/ (RUSTUP_TOOLCHAIN=... to pin a nightly)

ANDROID_NDK_HOME=<sdk>/ndk/29.0.14206865 ./export.sh android debug   # build/android/sdr-poc.apk
```

`debug` or `release` picks both the Rust profile and Godot's template.
The Android build is tested as `debug`.  Its native library is stripped
of debug info (254 MB → 13 MB), so a panic's backtrace has no line
numbers.  The dev profile optimizes the DSP crates (AEC3, rustfst,
rustysynth, sdr-sound), so a debug build keeps up with real time.

To run from the editor during development, without exporting:
`rust/build.sh linux && deps/Godot_v4.7.2-stable_linux.x86_64 --path project`.

## Running

### Linux

```sh
build/linux/sdr-poc.x86_64
```

`libvosk.so` has to stay next to the binary.  The first run copies the
model (about 70 MB) to `user://`, which is
`~/.local/share/godot/app_userdata/SDR sound PoC/`.  Godot picks the
default PulseAudio/PipeWire devices.  The In and Out drop-downs switch
devices while the app runs.

### Web

Serve `build/web/` from any static server.  The build is single-threaded,
so it needs no COOP/COEP headers:

```sh
cd build/web && python3 -m http.server 8765
```

Then open <http://localhost:8765/>.  Browsers allow the microphone only
in a **secure context**: `localhost` counts, but a LAN IP address does
not.  To test the web build on a phone, serve it over HTTPS, or use
`adb reverse tcp:8765 tcp:8765` on Android and open
`http://localhost:8765` there.  The browser asks for the microphone, and
the music needs a click or tap on the page first (autoplay rules).  The
page downloads the model (41 MB) the first time; after that it is kept
in IndexedDB.

### Android

```sh
adb install -r build/android/sdr-poc.apk
adb logcat -s godot          # the app's print()s, and Godot's errors
```

The app asks for the microphone on its first start.  On the first run,
copying the model out of the APK takes a few seconds before "listening"
appears.

## What to try

- **Calls**: say calls from `calls.gram` ("heads square thru four", "all
  eight circulate", "swing your partner", "allemande left", ...), and
  some things that are not calls, to see them rejected (✘).
- **Echo cancelling**: try each echo canceller with the music loud
  enough to hear from the speakers.  `aec3-linear` did best in the bench.
  With `none`, the music should get into the recognizer.
- **Grammar mode**: `phrases` is the bench's best.  `fst` commits fastest
  but takes many things that are not calls as calls.  In `fst` mode,
  each heard line shows its least sure word's confidence, and a call
  below the **Min confidence** drop-down's value is not taken (✘).
  Silence should give nothing at all; it used to give "zoom" and
  "hinge" (README, "Confidence in `fst` mode").
- **Tempo**: move the slider while the music plays, and watch whether the
  ball stays on the beat you hear.  The slider and "BPM" are the MIDI
  file's beats; the ball, the light and the counter follow *steps* (one
  foot-fall), which for Miss Sawyer are 2 beats (240 BPM, 120 steps a
  minute).  The "÷" drop-down tries 1, 2 or 4 beats per step;
  `SONGS` in `main.gd` holds each song's value.  Bluetooth output has a lot of
  latency, so the ball should look late unless Godot's
  `get_output_latency()` reports it.
- **Load**: the stats line shows each stage's share of real time.  If it
  approaches 100% on a phone, that is a finding.  On the web, the
  recognizer runs in its own worker, so its load reads about 0.

## Recording test data

The **● Record** button saves what the echo canceller saw and did, so
it can be studied (and other cancellers or recognizers run on it) later.
Before you start, pick the **setup** from the drop-down and type anything
else that matters in **notes** (the device's name, the room, the volume,
the distance from the mic).  The setups are:

- desktop: built-in speakers + mic
- desktop: wired headset
- desktop: USB headset
- desktop: bluetooth headset
- desktop: external speakers + mic
- mobile: speakerphone
- mobile: wired headset
- mobile: bluetooth headset

While it records, the app shows **"Say: …"** with a call to say.  The
**Calls** drop-down picks where the calls come from:

- **random**: any call from the grammar.
- **mainstream-1**, **mainstream-2**: a sequence from `sequences.txt`,
  in order, which ends the recording after its last call.  Each call
  can be danced from where the one before ends (they are SDR's tests of
  the same names, which check the dancers' positions after each call).
  Later, with an n-best list, a recording of a sequence can test
  filtering the recognitions by what can be danced from where the
  dancers are.  Say each call as prompted, even when it was misheard,
  and say the sequence from the start.

Say it, and the next one comes up one second after the call
is heard, or after 6 s if nothing is.  Saying something else now and
then (a non-call, or nothing) is useful too.  Change the tempo, music
volume, echo canceller or grammar mode as you like: a change of the
canceller or mode restarts the listener, which saves the recording so
far first, so each file has one pipeline.  Press **■ Stop** to save.
A recording is capped at 30 minutes.

Each recording is three files, named `<date>-<time>-<os>-<setup>`:

- `.wav`: 16 kHz, 16-bit, **3 channels**: (1) the canceller's output,
  which is what the recognizer heard; (2) the raw microphone; (3) the
  music the app played, which is the echo reference.  Channels 2 and 3
  are enough to run any echo canceller again.
- `.txt`: labels, as an Audacity label track (File → Import → Labels):
  `prompt: <call>` when a call was asked for, `heard: <text>` (with
  `(early)` when the grammar ended the utterance) for each result, and
  `lag: <N> ms (<M> late)` each time the music output's lag moves by
  8 ms or more (up when it fell behind; a lag that stays up is a gap,
  heard as a hiccup; see README, "The music clock").
- `.json`: the setup and notes; the calls (`random` or the sequence); the OS, device model, Godot version,
  audio driver, the input and output devices, the mix rate and reported
  output latency; the song, synth, tempo and music volume; the music's
  late renders and lag at the end (`late_renders`, `lag_ms`); the pipeline
  (recognizer, grammar mode, echo canceller, the canceller's delay
  estimate, loads); and the labels again.

Where they go:

- **Linux**: `~/.local/share/godot/app_userdata/SDR sound PoC/recordings/`.
- **Web**: the browser downloads all three files when you press Stop.
  Allow the page's multiple downloads if the browser asks.
- **Android**: the app's private storage
  (`/data/data/net.cscott.sdr.poc/files/recordings`).  A plain
  `adb pull` of that path fails, because adb's shell user cannot read
  another app's files.  The APK is a debug build, so `run-as` can read
  them as the app:
  ```sh
  adb shell run-as net.cscott.sdr.poc ls -l files/recordings
  adb exec-out run-as net.cscott.sdr.poc tar -C files -c recordings | tar -xv
  ```
  Use `exec-out`, not `shell`, so the tar stream arrives unaltered.  A
  release export is not debuggable, and `run-as` refuses it.

`-- --record N` on the command line (on the web, `?record=N` in the URL)
starts a recording 5 s after launch and stops it N seconds later, or
at the end of the sequence given by `-- --calls NAME` (`?calls=NAME`).  The
native builds then quit.  This is for scripted checks, not real data.

### A recording session

For each platform and setup you can get to:

1. Choose the setup, fill in the notes, and start the music at a
   realistic volume.
2. Record about 2 minutes of prompted calls with the default pipeline.
3. Record 1 minute more with `none` as the canceller.  This gives the
   same room unprocessed, and channel 2 has it anyway, but the
   recognizer's results under `none` are worth having.
4. Record 30 s with no one talking: pure echo, which shows how much
   music leaks through.

The setups that matter most: mobile speakerphone, which is the hardest
for echo; mobile with a Bluetooth headset (does Godot get the headset's
mic, or the phone's? see below); desktop built-in speakers and mic; and
desktop with a wired headset, which is almost echo-free and serves as a
baseline.

### Replaying a recording

`sdr-bench replay` runs a recording through the recognizer again, with
any settings, and scores it against the prompts:

```sh
cd rust
cargo run --release --bin sdr-bench -- replay ../../../recordings/X.wav
#   --aec aec3-linear      cancel again from the mic and reference
#                          channels (default: use the cleaned channel)
#   --gaps 15              only the room tone between calls, 15 times
#   --mode phrases         another grammar mode
#   --min-confidence 0.7   and --silence-cost, --unk-cost (fst mode)
```

Each line is one result: `+` a call that was prompted, `!` another
call, `?` a call that was not taken (too unsure), and a blank for
nothing.  It also shows the least sure word's confidence and each
word's.

## Headless checks

These need no sound card, so they work in CI or over ssh:

```sh
# The beat clock, and a WAV through the whole pipeline:
espeak-ng -w /tmp/call.wav "heads square thru four"
deps/Godot_v4.7.2-stable_linux.x86_64 --headless --path project -- --wav /tmp/call.wav --seconds 4
# The same with the fst grammar (--grammar takes any mode; on the web,
# ?grammar=fst):
deps/Godot_v4.7.2-stable_linux.x86_64 --headless --path project -- --wav /tmp/call.wav --grammar fst

# The exported build makes a recording, and quits.  The dummy driver has
# no microphone ("no microphone yet: FAILED"), so the recording is empty:
# this checks only that one is saved.
build/linux/sdr-poc.x86_64 --headless -- --record 3

# The sound library's own tests, and the bench:
(cd rust && cargo test -p sdr-sound && cargo run --release --bin sdr-bench -- asr)
```

The web build in headless Chrome, with a WAV of calls as the microphone
(16-bit PCM; Chrome loops it):

```sh
chromium --headless=new --enable-logging=stderr --v=0 \
  --autoplay-policy=no-user-gesture-required \
  --use-fake-ui-for-media-stream --use-fake-device-for-media-stream \
  --use-file-for-fake-audio-capture=/tmp/mic.wav \
  --enable-unsafe-swiftshader --user-data-dir=/tmp/chrome-profile \
  'http://localhost:8765/?record=20' 2>&1 | grep CONSOLE
```

The app's `status:` and `heard:` lines show up as console messages.  To
keep the downloads, set `download.default_directory` in the profile's
`Default/Preferences` before the run.

## Known issues and open questions

- **Android is untested.**  The APK builds and its signature verifies,
  but nobody has started it.  Watch `adb logcat -s godot` on the first
  run.
- **Godot crashes the first time it opens the project** (SIGSEGV on
  exit, in Godot's own code, with our extension loaded).  This happens
  with `--import` and with the editor alike, and only when
  `project/.godot` does not exist yet.  The import is complete by then,
  and later runs are clean.  `export.sh` expects it and imports a second
  time.  If you open a fresh checkout in the editor, expect one crash on
  quit.  The cause is not yet known.  Finding it needs a Godot build with
  symbols.
- **Bluetooth headsets on Android**: to get a Bluetooth headset's
  microphone, an app normally has to start SCO, a call-style link
  (`AudioManager.startBluetoothSco()` or `setCommunicationDevice()`).
  Godot does not, as far as I know.  So with a Bluetooth headset, Godot
  may record from the phone's own mic while it plays through the
  headset.  The `.json` lists the devices Godot reports, and the
  recording shows which mic was used.  If it is the phone's mic, a small
  Android plugin can fix that.
- **The OS's own echo cancelling**: mobile platforms and browsers may run
  their own AEC on the mic, and the reference for it is what *they*
  play.  Godot mixes our music itself, so the OS may or may not see it.
  Channel 2 (the raw mic) shows what we actually get: if the music is
  already mostly gone from it, the OS is cancelling it.
- **Web early commits**: on the web, "all eight circulate" was heard
  correctly 5 times out of 8 (natively, 6 out of 6).  The misses commit
  early on a partial result (see the README).
- **The web debug build aborts** (`RuntimeError: Aborted(native code
  called abort())`) once the page starts loading the model; the release
  build is fine.  Use `./export.sh web release`.  The cause is not yet
  known.
- **Web load**: the recognizer's load reads about 0 on the web, because
  Vosk runs in a worker that we do not measure.
- **Latency on Bluetooth**: the ball's sync depends on Godot's reported
  output latency, which may not include the Bluetooth link.
- **The web build's "raw" mic is not raw.**  Godot opens the microphone
  with `getUserMedia({audio: true})`, so the browser's own echo
  cancelling, noise suppression and automatic gain are on.  Channel 2 of
  a web recording is what is left after the browser's processing.  Look
  at it before you compare it with the native builds.  Whether the
  browser's AEC sees Godot's music as its reference (it plays through the
  same page's WebAudio) is one of the things the recordings will show.

## Retrospective: three builds from one code base

### How much is shared

Lines of code, from `wc -l`, tests included:

| Part | Lines | Linux | Android | Web |
|---|---|---|---|---|
| `sdr-sound`: the sequencer, synths, resampler, AEC, grammar, recognizer trait, pipeline, recording | 2970 | ✔ | ✔ | ✔ |
| `sdr-godot`: `SdrMusic`, `SdrListener` | 810 | ✔ | ✔ | ✔, less ~45 lines `cfg`'d out |
| `main.gd`: the demo's UI | 390 | ✔ | ✔ | ✔ |
| platform branches in `main.gd` | ~20 | 3 (find libvosk) | 3 (ask for the mic) | ~15 (model URL, downloads, `?record=`) |
| `web.rs` + `web/sdr-vosk.js`: the bridge to vosk-browser | 170 | | | ✔ |
| `sdr-bench`: the offline bench | 545 | ✔ (a tool) | | |

So about **99.9% of the app is shared between Linux and Android**: only
the code that finds libvosk and the code that asks for permission
differ.  Android's cost was all in toolchains and packaging (the NDK,
SDK, keystore, texture compression, stripping).  **The web build shares
about 95% of the source**, and it is the only build where shared code
behaves differently.  Its recognizer is a different program
(vosk-browser, Vosk compiled separately to its own wasm, in a worker).
The pipeline runs on the main thread instead of its own thread.  And
three runtime constraints changed shared code for every platform:
panics abort, there are no threads (midly's rayon), and the audio
playback type is Stream.  The web's cost was in the runtime, not in
packaging.

The engine-independent core is ~70% of the code, and it has no Godot
in it: the Godot layer is ~1200 lines (GDExtension + GDScript).  That is
the part a change of engine would rewrite.

### Each build's strengths and weaknesses

**Linux**: the reference build.
- \+ Everything works as designed.  The pipeline runs on its own thread,
  and Vosk is native (0.3.45, the newest Linux build published).  The offline bench runs here.
  PulseAudio/PipeWire does no processing of its own on the mic, so our
  AEC is the only one in the path, and the recordings are clean data.
- − Only tested headless so far.  We read the driver's input buffer
  (`AudioServer.get_input_frames`) at its input rate and resample it to
  16 kHz.  Not through `AudioStreamMicrophone`, which pads and skips to
  keep pace with the output (README, the loud recordings).  We
  cannot ask for a low-latency or a voice-tuned input.
- − Device switching goes through Godot's device names; there is no
  hot-plug notice.

**Android**: the same app, untested.
- \+ No code of its own.  Everything runs offline.  The native Vosk is
  0.3.75 from Maven Central (Linux has 0.3.45, the newest Linux build
  published).  0.3.75 is the first build with 16 KB pages.  Without them,
  Android 15+ warns about the app, and phones with 16 KB pages cannot
  load it.
- − **96 MB APK**, and the model is copied out of the APK on first run
  (Vosk wants real files), so it is stored twice (~70 MB more).
  `libgodot_android.so` alone is 76 MB uncompressed.  It is arm64 only.
- − **No control over the audio session.**  Godot opens the mic itself.
  We cannot choose the input preset (`VOICE_COMMUNICATION`, which turns
  on the phone's own AEC and NS, vs. `VOICE_RECOGNITION`/`UNPROCESSED`),
  start Bluetooth SCO, or route output to the earpiece or speaker.  For
  the "mobile: bluetooth headset" setup, this may be the deciding
  weakness.
- − Godot's input and output latency on Android (OpenSL ES, not AAudio)
  is unmeasured.

**Web**: zero-install, and the most different.
- \+ Anyone can try it from a link.  That is the best way to collect
  recordings from many people's devices.  It needs no special headers.
- − **A second recognizer.**  vosk-browser is a separate build with no
  n-best results.  It runs in a worker that our pipeline reaches through
  a 1-frame-at-a-time `eval` bridge, so its results arrive a few frames
  late.  The early-commit misses ("all eight circulate" 5/8) are
  probably due to that.
- − **Single-threaded**: the AEC and the pipeline run in the main loop,
  so a slow frame there costs rendering frames, and the reverse.
- − **The browser processes the mic** (AEC/NS/AGC, see above), and we do
  not turn that off.  It may help or hurt; we cannot tell yet.
- − Downloads: a 44 MB engine plus a 41 MB model (28 MB more for `fst`
  mode), held in IndexedDB.  The first load is slow on a phone.
- − Rust-on-emscripten friction: gdext leaves out `JavaScriptBridge`,
  panics abort, there are no threads, and a nightly toolchain with
  `build-std` is required.

### Variations worth exploring

In rough order of what I expect to learn from them, and how much they
address the weaknesses above:

1. **One recognizer compiled into our own module everywhere.**
   sherpa-onnx (streaming zipformer, with hotwords for contextual
   biasing) builds for Linux, Android and wasm.  Built into
   `libsdr_godot`, it would remove the web's bridge, its worker lag and
   the second code path.  It also tests a modern neural recognizer
   against Vosk's Kaldi models.  The `Recognizer` trait is ready for it,
   and the bench can compare the two on the same audio.  (The
   alternative of building Vosk itself into our wasm means compiling
   Kaldi with Emscripten, the job vosk-browser already did.  That is
   harder, and still leaves Vosk.)
2. **Native audio I/O instead of Godot's.**  Open the mic (and maybe
   play the music) ourselves: Oboe/AAudio on Android, cpal on desktop,
   and on the web our own `getUserMedia` with explicit
   `echoCancellation`/`noiseSuppression` settings and an AudioWorklet.
   This is the only way to get the input preset, Bluetooth SCO and the
   lowest latency.  It also makes a clean experiment possible: **the
   platform's AEC vs. our AEC3 vs. both**, on the same device.  Godot
   would still draw the game; only the audio would leave it.  The
   recordings from this round will show how much this matters.
3. **Platform recognizers**: Android's `SpeechRecognizer` (on-device
   mode) and the Web Speech API.  They cost nothing to ship, but they
   take audio from the mic themselves, not from our echo canceller, and
   take no grammar (only biasing, on some versions).  Chrome's Web
   Speech API sends the audio to Google's servers.  Worth one
   measurement each, because "is our own pipeline worth it?" is the
   question they answer.
4. **A threaded web build.**  Godot's threaded web templates, with
   COOP/COEP headers on the server, would move the pipeline off the main
   thread.  Rayon would come back too.  It is cheap to try, and it shows
   whether the main thread is part of the web's accuracy gap.  It does
   not help if variation 1 happens.
5. **A different engine, same core.**  Only the ~1200-line Godot layer
   depends on Godot.  A Bevy front end (all Rust: no GDExtension, no
   gdext gaps, a smaller wasm; but a thinner editor and Android story),
   or a native Kotlin/web front end calling the Rust core, would show
   what Godot costs in APK size and web download.  Only worth it if
   Godot's audio (variation 2) or size turns out to be the problem.
6. **Other echo cancellers, offline.**  The 3-channel recordings let
   anything be tried after the fact: AEC3 tuned (the linear filter's
   low ERLE is still unexplained), Speex's MDF, or a learned canceller
   (DTLN-aec, ~1 MB ONNX, which would share sherpa-onnx's runtime).
   This is the cheapest variation, since it needs no new build.  It
   only needs `sdr-bench` to take a recording as a scene.

A change of language for the core does not look worth exploring.  Rust
gave us the AEC3 port, rustfst, rustysynth and a GDExtension binding,
and its only cost was the web toolchain's friction.  C++ would have
avoided gdext's gaps but not the emscripten constraints, and would have
lost those crates.
