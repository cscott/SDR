//! The sequencer: plays a [`Song`] through a [`Synth`] at a tempo the game
//! can change at any moment, and is the game's clock.
//!
//! It runs inside the audio callback and advances the song by the number of
//! frames it renders, so the beat it reports is exact for the samples it
//! produced: *the music is the clock*.  The game reads a [`ClockSnapshot`]
//! (beat at a frame, and beats per frame) and extrapolates it to "now" with
//! the engine's output latency.
//!
//! Each block is split at event times, so events land on their exact
//! sample, whatever the block size.

use crate::song::Song;
use crate::synth::Synth;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering::*};
use std::sync::Arc;
use std::time::Instant;

/// Beat position of one frame, as published by the audio thread.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct ClockSnapshot {
    /// Frames rendered before the current block.
    pub frame: u64,
    /// Song position (beats) at `frame`.  Grows without bound; it does not
    /// wrap when the song loops.
    pub beat: f64,
    /// Tempo in force from `frame` on.
    pub beats_per_frame: f64,
}

impl ClockSnapshot {
    /// Beat at `frame`, which may be fractional, and later than
    /// `self.frame` (extrapolated at the current tempo).
    pub fn beat_at(&self, frame: f64) -> f64 {
        self.beat + (frame - self.frame as f64) * self.beats_per_frame
    }
}

/// State shared between the audio thread (writer) and everyone else.
/// Lock-free: the audio thread never waits.
#[derive(Default)]
pub struct Shared {
    // Seqlock around the snapshot: odd while being written.
    seq: AtomicU64,
    frame: AtomicU64,
    beat: AtomicU64,
    beats_per_frame: AtomicU64,
    bpm: AtomicU64,
    restart: AtomicBool,
    /// Duration of the last render call, and the worst so far (ns).
    pub render_ns_last: AtomicU64,
    pub render_ns_max: AtomicU64,
    /// Render calls, and frames rendered by the last one.
    pub renders: AtomicU64,
    pub last_block_frames: AtomicU64,
}

impl Shared {
    pub fn snapshot(&self) -> ClockSnapshot {
        loop {
            let s1 = self.seq.load(Acquire);
            if s1 & 1 == 1 {
                std::hint::spin_loop();
                continue;
            }
            let snap = ClockSnapshot {
                frame: self.frame.load(Relaxed),
                beat: f64::from_bits(self.beat.load(Relaxed)),
                beats_per_frame: f64::from_bits(self.beats_per_frame.load(Relaxed)),
            };
            std::sync::atomic::fence(Acquire);
            if self.seq.load(Relaxed) == s1 {
                return snap;
            }
        }
    }

    fn publish(&self, snap: ClockSnapshot) {
        let s = self.seq.load(Relaxed);
        self.seq.store(s + 1, Relaxed);
        std::sync::atomic::fence(Release);
        self.frame.store(snap.frame, Relaxed);
        self.beat.store(snap.beat.to_bits(), Relaxed);
        self.beats_per_frame
            .store(snap.beats_per_frame.to_bits(), Relaxed);
        self.seq.store(s + 2, Release);
    }

    pub fn bpm(&self) -> f64 {
        f64::from_bits(self.bpm.load(Relaxed))
    }

    /// Takes effect at the start of the next block.
    pub fn set_bpm(&self, bpm: f64) {
        self.bpm.store(bpm.clamp(20.0, 400.0).to_bits(), Relaxed);
    }

    pub fn restart(&self) {
        self.restart.store(true, Relaxed);
    }
}

pub struct Sequencer {
    song: Song,
    synth: Box<dyn Synth>,
    sample_rate: f64,
    shared: Arc<Shared>,
    /// Position in the song, in [0, song.length_beats).  Kept as a start
    /// and a whole number of frames since, at one tempo, so that it does
    /// not drift by adding up rounding errors.
    seg_beat: f64,
    seg_frames: u64,
    beats_per_frame: f64,
    /// Beats played before the current pass through the song.
    loops_beats: f64,
    next: usize,
    frame: u64,
    /// Mono copy of the output, for the echo canceller.
    reference: Option<rtrb::Producer<f32>>,
}

impl Sequencer {
    pub fn new(song: Song, synth: Box<dyn Synth>, sample_rate: u32) -> Sequencer {
        let shared = Arc::new(Shared::default());
        shared.set_bpm(song.file_bpm);
        Sequencer {
            song,
            synth,
            sample_rate: sample_rate as f64,
            shared,
            seg_beat: 0.0,
            seg_frames: 0,
            beats_per_frame: 0.0,
            loops_beats: 0.0,
            next: 0,
            frame: 0,
            reference: None,
        }
    }

    pub fn shared(&self) -> Arc<Shared> {
        self.shared.clone()
    }

    pub fn synth_name(&self) -> &'static str {
        self.synth.name()
    }

    /// Also send a mono copy of everything rendered to `reference`.
    /// Samples that don't fit are dropped.
    pub fn set_reference(&mut self, reference: rtrb::Producer<f32>) {
        self.reference = Some(reference);
    }

    fn song_beat(&self) -> f64 {
        self.seg_beat + self.seg_frames as f64 * self.beats_per_frame
    }

    /// Starts a new segment at song position `beat`.
    fn rebase(&mut self, beat: f64) {
        self.seg_beat = beat;
        self.seg_frames = 0;
    }

    /// Renders the next `out.len() / 2` frames (interleaved stereo).
    /// Real-time safe: no locks, no allocation.
    pub fn render(&mut self, out: &mut [f32]) {
        let start = Instant::now();
        if self.shared.restart.swap(false, Relaxed) {
            self.synth.all_sounds_off();
            self.loops_beats += self.song_beat();
            self.rebase(0.0);
            self.next = 0;
        }
        let beats_per_frame = self.shared.bpm() / 60.0 / self.sample_rate;
        if beats_per_frame != self.beats_per_frame {
            self.rebase(self.song_beat());
            self.beats_per_frame = beats_per_frame;
        }
        self.shared.publish(ClockSnapshot {
            frame: self.frame,
            beat: self.loops_beats + self.song_beat(),
            beats_per_frame,
        });

        let frames = out.len() / 2;
        let events = &self.song.events;
        let mut pos = 0;
        while pos < frames {
            let beat = self.song_beat();
            while self.next < events.len() && events[self.next].beat <= beat + 1e-9 {
                self.synth.handle(events[self.next].msg);
                self.next += 1;
            }
            if beat >= self.song.length_beats - 1e-9 {
                self.loops_beats += self.song.length_beats;
                self.seg_beat = beat - self.song.length_beats;
                self.seg_frames = 0;
                self.next = 0;
                continue;
            }
            let until = events
                .get(self.next)
                .map_or(self.song.length_beats, |e| e.beat)
                .min(self.song.length_beats);
            let n = (((until - beat) / beats_per_frame - 1e-6).ceil() as usize).clamp(1, frames - pos);
            self.synth.render(&mut out[2 * pos..2 * (pos + n)]);
            self.seg_frames += n as u64;
            pos += n;
        }
        self.frame += frames as u64;

        if let Some(r) = &mut self.reference {
            let n = r.slots().min(frames);
            if let Ok(mut chunk) = r.write_chunk_uninit(n) {
                let (a, b) = chunk.as_mut_slices();
                for (i, slot) in a.iter_mut().chain(b.iter_mut()).enumerate() {
                    slot.write(0.5 * (out[2 * i] + out[2 * i + 1]));
                }
                unsafe { chunk.commit_all() };
            }
        }

        let ns = start.elapsed().as_nanos() as u64;
        self.shared.render_ns_last.store(ns, Relaxed);
        self.shared.render_ns_max.fetch_max(ns, Relaxed);
        self.shared.renders.fetch_add(1, Relaxed);
        self.shared.last_block_frames.store(frames as u64, Relaxed);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::song::{Event, MidiMsg};

    /// Records the frame at which each message arrives.
    struct Probe {
        frame: u64,
        log: Arc<std::sync::Mutex<Vec<(u64, MidiMsg)>>>,
    }

    impl Synth for Probe {
        fn name(&self) -> &'static str {
            "probe"
        }
        fn handle(&mut self, msg: MidiMsg) {
            self.log.lock().unwrap().push((self.frame, msg));
        }
        fn render(&mut self, out: &mut [f32]) {
            self.frame += out.len() as u64 / 2;
        }
        fn all_sounds_off(&mut self) {}
    }

    fn note(beat: f64, key: u8) -> Event {
        Event {
            beat,
            msg: MidiMsg::NoteOn {
                channel: 0,
                key,
                velocity: 100,
            },
        }
    }

    #[test]
    fn events_land_on_exact_frames_across_blocks_and_tempo_changes() {
        let song = Song {
            events: vec![note(0.0, 60), note(1.0, 62), note(2.5, 64), note(4.0, 65)],
            file_bpm: 120.0,
            length_beats: 8.0,
        };
        let log = Arc::new(std::sync::Mutex::new(Vec::new()));
        let probe = Probe {
            frame: 0,
            log: log.clone(),
        };
        // 120 bpm at 48 kHz: 24000 frames per beat.
        let mut seq = Sequencer::new(song, Box::new(probe), 48_000);
        let shared = seq.shared();
        let mut buf = vec![0.0; 2 * 1000];
        for _ in 0..48 {
            seq.render(&mut buf);
        }
        // 48000 frames = 2 beats.
        assert_eq!(shared.snapshot().beat_at(48_000.0), 2.0);
        shared.set_bpm(60.0); // 48000 frames per beat from here
        for _ in 0..200 {
            seq.render(&mut buf);
        }
        let frames: Vec<u64> = log.lock().unwrap().iter().map(|e| e.0).collect();
        assert_eq!(frames, [0, 24_000, 48_000 + 24_000, 48_000 + 2 * 48_000]);
    }

    #[test]
    fn beat_keeps_counting_when_the_song_loops() {
        let song = Song {
            events: vec![note(0.0, 60)],
            file_bpm: 120.0,
            length_beats: 4.0,
        };
        let log = Arc::new(std::sync::Mutex::new(Vec::new()));
        let mut seq = Sequencer::new(song, Box::new(Probe { frame: 0, log: log.clone() }), 48_000);
        let mut buf = vec![0.0; 2 * 24_000];
        for _ in 0..9 {
            seq.render(&mut buf);
        }
        assert_eq!(seq.shared().snapshot().beat, 8.0);
        let frames: Vec<u64> = log.lock().unwrap().iter().map(|e| e.0).collect();
        assert_eq!(frames, [0, 96_000, 192_000]);
    }
}
