# Recorded music instead of MIDI

The first plan was to synthesize the music from MIDI, so that the tempo would be
rock solid and could change at will.  Scott's newer idea: play a recording, work out
beforehand where its beats fall, and stretch it to change the tempo.  The dancers
don't need a steady tempo.  They need to know where the beat is.

It works.  Tried on three commercial records (two singing calls and a patter
tune), which are not in this repository.

## Use

```sh
pip install librosa soundfile
./beatmap.py tune.ogg --clicks check.wav     # makes tune.beats.json; 20 s or so
cd ../godot/rust
cargo run --release -p sdr-sound --bin sdr-music -- tune.ogg tune.beats.json \
    -o out.wav --tempo 120,132 --every 32 --clicks   # through the game's own player
```

Listen to the clicks once for each tune.  Beats have come out right; where the first
figure starts is a guess (see `--first`).  `test_beatmap.py` checks both on made-up music.

## What there is

- `beatmap.py`: when each beat falls, where the figures start and how long they are.
- `../godot/rust/sdr-sound/src/track.rs`: reads the recording (Ogg, MP3, FLAC, WAV)
  and the beat map.
- `../godot/rust/sdr-sound/src/player.rs`: plays it at any tempo, and publishes the same
  clock as the MIDI sequencer (`Shared`), so nothing that follows the beat
  changes.  It can repeat some figures for ever, for patter.  Two ways to keep a tempo:
  - `Band`: everything faster or slower by one factor; the band's own small
    changes stay.  At the recording's own tempo it is played untouched (but for
    conversion to the output's sample rate).
  - `Steady`: exactly the tempo asked for on every beat, by stretching unevenly.
- The stretching is Signalsmith Stretch (MIT), in `sdr-sound/vendor/signalsmith`.

## Measurements (2026-12-22)

The recordings:

| | Tempo, over 16 beats | Before | Figures | After |
|---|---|---|---|---|
| Singing call 1 | 123.1 to 126.7 | 2 beats | 7 of 64 | 6 |
| Singing call 2 | 129.6 to 131.5 | 8 | 7 of 64 | 13 |
| Patter tune | 128.0 to 130.9 | 4 | 10 of 48 | 1 |

- **No fixed tempo would do.**  The first drifts from 127 to 123, so a grid at its mean
  tempo would soon be beats out.
- Strong onsets are typically 7 to 11 ms from the map's beats and half-beats.  On made-up
  music with known beats, the map is right to 1.3 ms (sd), at most 3.
- **The clock against the sound**, by finding the beat again in what the player
  made: 0 to 2 ms on average, sd 0.5 to 1.7, for each tune at its own tempo, at
  112, steady at 126 and 140, and changing among four tempos every 32 beats.
- **Load**: about 2% of one processor here (a server's, not a phone's).  The slowest
  block took 3 ms of its 10.7.
- **Attacks stay sharp**: the rise at the "chuck", above 2 kHz, is within 1 dB of the
  recording's from 90% to 110% of its tempo.  Rubber Band (GPL, larger) is
  no better by this measure.
- A tempo change is heard about a tenth of a second after it is asked for.  The clock
  allows for that.
- A track is decoded whole, 10 MB a minute: 0.4 s here, but 3.3 s if it must be
  converted from 44.1 to 48 kHz.  Convert it beforehand, or stream it, for a phone.

## Not done

- **By ear, so far**: Scott finds the beats, the stretching from 120 to 142, and the join
  of a repeating figure all fine.  The start of the figures was right at first for two tunes.  For
  the second singing call it was too early: a bass run leads into the first figure, and
  only that one.  The tool now also looks for where the record begins to
  repeat itself, and gets all three; but it was adjusted on those three, so listen to the next.
- Not built for Android or the web.  `build.rs` links the C++ library statically for
  Android; that is untried.
- Not in either Godot project yet.  `Player` has the interface of `Sequencer`, but
  for the late-render counter, which Part 3's xrun count should replace.
- In the game, for a player's own music, `beatmap.py` has to become Rust.  Finding the beat is
  a spectrogram and some smoothing.  Finding the form needs chroma, or the player
  can tap the first beat.
- Which music could ship with the game?  Records like these can't.
- Stopping the music on a phrase, and joining patter tunes.
