# Handoff, part 3: try the sound device on the phone

For an agent starting cold, with the Android NDK and the network.  Read
"Part 3" in [`../PLAN.md`](../PLAN.md) and "The sound device" in
[`../godot/README.md`](../godot/README.md).  Work on the branch
`engine-exploration`, in `explore/godot`.

**Goal:** know whether, on the Pixel, our own music and microphone run
together without gaps, with an echo delay that holds; then pick the echo
canceller by calls heard.

## State

| | Built | Run |
|---|---|---|
| `io::duplex`, pairing and clock | yes | 6 simulated tests |
| `io::desktop`, cpal | yes | virtual sound card only (PulseAudio null sink): delay held to 0.3 ms over 20 s, and settled again 1–4 s after forced stalls of 60–250 ms |
| `io::android`, AAudio | **type-checked only**: never linked, never run | no |
| `SdrAudio` in Godot, and the demo's UI | yes | Linux: songs, tempo, reopening, recording |
| `SdrListener` fed by it | yes | Linux, with no recognizer (no Vosk model was reachable) |
| `kalman` echo canceller | yes | tests, and the October recordings, by level only |
| The web | type-checked only | no; it still uses Godot's audio |

## 1. Build

```sh
cd explore/godot
SDR_SONGS=DIR ./setup.sh          # DIR: NAME.ogg and NAME.beats.json; see ../music/README.md
./export.sh linux && ./export.sh android release
```

- Try Linux first, with the model: does it still hear calls?  `-- --audio godot`
  is the old path, to compare.  Needs `libasound2-dev`.
- `rust/build.sh` now builds for **API 28** (it was 24): the input presets need it.
  The app will not load on Android 8 or older.
- Likely first trouble: **the C++ runtime**.  `sdr-sound/build.rs` asks for a
  static libc++ for the time-stretcher; that has never been linked.  If the
  library fails to load on the phone, look at `llvm-readelf -d` for
  `libc++_shared.so`.
- Sign with the user's key so that updates install over each other:
  `~/.android/sdr-dancers.keystore` (alias and password as in
  `../anim-proto/android.sh`).  He has it; it must not go in the repo.
- The user installs it on his phone himself: give him the `.apk` file.

## 2. On the phone

The last lines of the screen show the device: latencies, buffer, underruns,
slips, reopenings, and the longest callback.  `adb logcat -s godot` has the
status line, which says whether the low-latency path was given.

Ask the user for these, at a loud volume on the speaker, about a minute each:

1. **Does it play?**  Listen for hiccups, and watch the underruns.  Is the
   ball on the beat?
2. **Permission**: on first start it opens without the microphone, then again
   once allowed.  Reopening left a silence of 0.6–1.2 s on the virtual card,
   where the first callback came at once and the next only then.  I think that
   is the null sink sleeping, but have not shown it.  Does the phone do it?
3. **Record** with no one talking, 30 s; then 20–30 calls with prompts.
   Miss Sawyer (MIDI) and one song.
4. The same with **Mic** at `unprocessed`, and at `communication` (Android's own
   echo canceller; its delay and what it does to the music are unknown).
5. Unplug or plug in a headset while it plays: it should reopen itself.

**A recording holds the music as well as the voice.**  Commit only those made
with Miss Sawyer, to `recordings/` on this branch.  The songs are
commercial records: never commit them, nor recordings made with them.

## 3. What to find out

- `sdr-aec --align NEW.wav` prints the echo's delay every half second.  It should
  stay within a millisecond.  In October it stepped by 23 ms and, in 000836,
  drifted by 200.  (6 ms is what `io` aims for; the time from the
  speaker to the microphone, and whatever the timestamps get wrong, add to it.)
- If it is steady but far from 6 ms, the phone's timestamps are off by a
  constant.  `kalman` takes 0–250 ms.  Before 0 is fatal to any
  canceller: raise `LEAD` in `io/duplex.rs`.
- **Then the canceller, by calls heard**, on old recordings and new:
  `sdr-bench replay --aec NAME RECORDING.wav` for `aec3-linear`, `kalman`, `none`.
  The old ones have a wandering delay, so replay does `aec3-linear` a favour there:
  it looks for the delay, and `kalman` has to learn the path again.
  `--align` is only in `sdr-aec` so far; it would be fair to give it to `replay`.
- If `kalman` wins, make it the default (`echo_canceller` in `listener.rs`).
  I left `aec3-linear`.  `SDR_KALMAN=tail_ms,keep,smooth` tunes it.
- If too much echo is left, the loudspeaker's distortion is what remains.
  Things to try: a gentle suppressor, for a few dB and no more; or a second
  `kalman` on a distorted copy of the reference (its square or cube).

## 4. Then, into the dancers

The dancers ran at 60 fps on every venue, but without sound.  The question
is whether that holds with this running.

- `../anim-proto` is on Godot 4.6.1 and this extension asks for 4.7
  (`api-4-7`, twice in `sdr-godot/Cargo.toml`).  Move `anim-proto` up to
  4.7.2, or lower that.
- Drive its beat from `SdrAudio.beat_now()`: beat 0 is the first of a figure.
- Show the frame times beside the device's line.

## Not done

- A stream that goes quiet without an error is not noticed.
- MIDI starts again when the device is reopened; a recording goes on.
- Decoding a song (three minutes, about half a second on this machine) blocks
  the screen, once per song.
- Godot still opens its own output, and plays silence on it.
- Whether the two directions share a clock on real hardware: `io` follows a
  difference, so it should not matter.
