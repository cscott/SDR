//! Plays a recording at any tempo, by stretching it, and is the game's clock.
//!
//! As with the MIDI [`crate::sequencer`], *the music is the clock*: each
//! block publishes the beat of its first frame.  The stretcher holds sound
//! back for about a tenth of a second, so the beat *heard* is not the beat
//! being read: `sent` remembers what was read for each output frame, and
//! the clock looks it up that much earlier.  The clock, then, is right
//! through changes of tempo too.
//!
//! Positions here are frames of the recording, "unrolled": when part of it
//! repeats ([`Player::set_repeat`]), they and the beats just go on counting.

use crate::sequencer::{ClockSnapshot, Shared};
use crate::track::{BeatMap, Track};
use std::collections::VecDeque;
use std::ffi::{c_double, c_int, c_void};
use std::sync::atomic::Ordering::Relaxed;
use std::sync::Arc;
use std::time::Instant;

unsafe extern "C" {
    fn sdr_stretch_new(block: c_int, interval: c_int) -> *mut c_void;
    fn sdr_stretch_free(s: *mut c_void);
    fn sdr_stretch_reset(s: *mut c_void);
    fn sdr_stretch_input_latency(s: *mut c_void) -> c_int;
    fn sdr_stretch_output_latency(s: *mut c_void) -> c_int;
    fn sdr_stretch_seek(s: *mut c_void, input: *mut f32, frames: c_int, rate: c_double);
    fn sdr_stretch_process(s: *mut c_void, input: *mut f32, in_frames: c_int, out: *mut f32, out_frames: c_int);
}

struct Stretch(*mut c_void);
unsafe impl Send for Stretch {}
impl Drop for Stretch {
    fn drop(&mut self) {
        unsafe { sdr_stretch_free(self.0) }
    }
}

/// How the tempo asked for is kept.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Keep {
    /// Faster or slower by one factor throughout: the band's own small
    /// changes of tempo stay.  At the recording's own tempo it is played
    /// untouched.
    Band,
    /// Exactly the tempo asked for on every beat.
    Steady,
}

/// The tempo is looked at this often, in frames.
const STEP: usize = 128;
/// Between the stretched sound and the untouched, and across a repeat.
const FADE: i64 = 1024;

pub struct Player {
    track: Arc<Track>,
    map: BeatMap,
    keep: Keep,
    shared: Arc<Shared>,
    stretch: Stretch,
    /// Its delays before and after the stretching, in frames.
    before: i64,
    after: i64,
    /// Repeats these beats, if any, and the same in frames.
    repeat: Option<[f64; 2]>,
    /// Read up to here.
    head: f64,
    /// (output frame, `head` then), at every step for as long as it takes to be heard.
    sent: VecDeque<(i64, f64)>,
    frame: u64,
    /// Frames for which the tempo has been the recording's own.
    natural: i64,
    untouched: f32,
    input: Vec<f32>,
    reference: Option<rtrb::Producer<f32>>,
}

impl Player {
    pub fn new(track: impl Into<Arc<Track>>, map: BeatMap, keep: Keep) -> Player {
        let track = track.into();
        let rate = track.rate as f64;
        let shared = Arc::new(Shared::default());
        shared.set_bpm(map.bpm());
        // 120 ms blocks every 30 ms: the library's defaults.
        let s = Stretch(unsafe { sdr_stretch_new((rate * 0.12) as c_int, (rate * 0.03) as c_int) });
        let (before, after) =
            unsafe { (sdr_stretch_input_latency(s.0) as i64, sdr_stretch_output_latency(s.0) as i64) };
        let mut p = Player {
            map,
            keep,
            shared,
            stretch: s,
            before,
            after,
            repeat: None,
            head: 0.0,
            sent: VecDeque::with_capacity(after as usize / STEP + 16),
            frame: 0,
            natural: 0,
            untouched: 0.0,
            input: Vec::with_capacity(2 * (rate as usize)),
            reference: None,
            track,
        };
        p.start_at(0.0);
        p
    }

    pub fn shared(&self) -> Arc<Shared> {
        self.shared.clone()
    }

    pub fn map(&self) -> &BeatMap {
        &self.map
    }

    pub fn set_reference(&mut self, reference: rtrb::Producer<f32>) {
        self.reference = Some(reference);
    }

    /// When the music comes to beat `to`, go back to beat `from`.  Set it
    /// before playing.
    pub fn set_repeat(&mut self, from: f64, to: f64) {
        self.repeat = Some([from, to]);
    }

    /// The first frame rendered from here on is this many seconds into the
    /// recording.  It takes a few ms, so there may be a hitch.
    pub fn start_at(&mut self, seconds: f64) {
        let heard = seconds * self.track.rate as f64;
        let speed = self.speed_at(heard);
        self.sent.clear();
        // As if it had been playing at this speed all along.
        self.head = heard + self.before as f64;
        let from = -self.after - STEP as i64;
        self.sent.push_back((self.frame as i64 + from, self.head + from as f64 * speed + self.after as f64 * speed));
        self.sent.push_back((self.frame as i64 - self.after, self.head));
        self.natural = if speed == 1.0 { self.after + 2 * FADE } else { 0 };
        self.untouched = if speed == 1.0 { 1.0 } else { 0.0 };
        let roll = self.before + self.after;
        self.input.clear();
        for v in self.head.floor() as i64 - 2 * roll..self.head.floor() as i64 {
            let s = self.sample(v);
            self.input.extend(s);
        }
        unsafe {
            sdr_stretch_reset(self.stretch.0);
            sdr_stretch_seek(self.stretch.0, self.input.as_mut_ptr(), self.input.len() as c_int / 2, speed);
        }
        // Run through the output's delay, and throw that away.
        let mut waste = [0.0; 2 * STEP];
        let mut left = self.after as usize;
        while left > 0 {
            let n = left.min(STEP);
            self.advance(&mut waste[..2 * n], self.frame as i64 - left as i64);
            left -= n;
        }
    }

    /// The same by beat, counted through the repeats as the clock does.
    pub fn start_at_beat(&mut self, beat: f64) {
        self.start_at(self.frame_of(beat) / self.track.rate as f64);
    }

    // ---- Unrolling repeats

    fn repeat_frames(&self) -> Option<(f64, f64)> {
        let rate = self.track.rate as f64;
        self.repeat.map(|[a, b]| (self.map.time_of(a) * rate, self.map.time_of(b) * rate))
    }

    /// The frame of the recording for an unrolled one, and which time through.
    fn roll(&self, v: f64) -> (f64, f64) {
        match self.repeat_frames() {
            Some((a, b)) if v >= b => {
                let k = ((v - a) / (b - a)).floor();
                (v - k * (b - a), k)
            }
            _ => (v, 0.0),
        }
    }

    pub fn beat_of(&self, v: f64) -> f64 {
        let (real, k) = self.roll(v);
        self.map.beat_at(real / self.track.rate as f64) + k * self.repeat.map_or(0.0, |[a, b]| b - a)
    }

    fn frame_of(&self, beat: f64) -> f64 {
        let rate = self.track.rate as f64;
        match self.repeat {
            Some([a, b]) if beat >= b => {
                let k = ((beat - a) / (b - a)).floor();
                let (fa, fb) = self.repeat_frames().unwrap();
                self.map.time_of(beat - k * (b - a)) * rate + k * (fb - fa)
            }
            _ => self.map.time_of(beat) * rate,
        }
    }

    fn sample(&self, v: i64) -> [f32; 2] {
        let (real, _) = self.roll(v as f64);
        let r = real.round() as i64;
        let s = self.track.at(r);
        // Fade into what comes before the place it goes back to.
        if let Some((a, b)) = self.repeat_frames() {
            let left = b.round() as i64 - r;
            if (0..FADE).contains(&left) {
                let g = left as f32 / FADE as f32;
                let t = self.track.at(a.round() as i64 - left);
                let (g, h) = (g.sqrt(), (1.0 - g).sqrt());
                return [g * s[0] + h * t[0], g * s[1] + h * t[1]];
            }
        }
        s
    }

    // ---- Playing

    /// Frames of the recording for each frame played, at frame `v`.
    fn speed_at(&self, v: f64) -> f64 {
        let bpm = self.shared.bpm();
        match self.keep {
            Keep::Band => {
                let speed = bpm / self.map.bpm();
                if (speed - 1.0).abs() < 1e-3 { 1.0 } else { speed }
            }
            Keep::Steady => {
                let b = self.beat_of(v);
                (self.frame_of(b + 0.01) - v) / 0.01 * bpm / 60.0 / self.track.rate as f64
            }
        }
    }

    /// Plays a step or less, whose first frame is `at`.
    fn advance(&mut self, out: &mut [f32], at: i64) {
        let n = out.len() / 2;
        let speed = self.speed_at(self.head);
        let next = match self.keep {
            Keep::Band => self.head + n as f64 * speed,
            // By beats, so that rounding doesn't add up.
            Keep::Steady => {
                let beats = n as f64 * self.shared.bpm() / 60.0 / self.track.rate as f64;
                self.frame_of(self.beat_of(self.head) + beats)
            }
        };
        self.input.clear();
        for v in self.head.floor() as i64..next.floor() as i64 {
            let s = self.sample(v);
            self.input.extend(s);
        }
        self.head = next;
        self.sent.push_back((at + n as i64, next));
        while self.sent.len() > 2 && self.sent[1].0 < at - self.after - STEP as i64 {
            self.sent.pop_front();
        }
        unsafe {
            sdr_stretch_process(
                self.stretch.0,
                self.input.as_mut_ptr(),
                self.input.len() as c_int / 2,
                out.as_mut_ptr(),
                n as c_int,
            );
        }
        // At the recording's own speed, once all in the stretcher is at
        // that speed, fade to the recording itself.
        self.natural = if speed == 1.0 { self.natural + n as i64 } else { 0 };
        let want = if self.natural > self.after + FADE { 1.0 } else { 0.0 };
        if self.untouched > 0.0 || want > 0.0 {
            let from = self.heard(at).round() as i64;
            for i in 0..n {
                let step = 1.0 / FADE as f32;
                self.untouched += (want - self.untouched).clamp(-step, step);
                let s = self.sample(from + i as i64);
                for c in 0..2 {
                    let x = &mut out[2 * i + c];
                    *x += self.untouched * (s[c] - *x);
                }
            }
        }
    }

    /// Which (unrolled) frame of the recording is heard at output frame `at`.
    fn heard(&self, at: i64) -> f64 {
        let x = at - self.after;
        let i = self.sent.partition_point(|s| s.0 <= x).clamp(1, self.sent.len() - 1);
        let ((x0, v0), (x1, v1)) = (self.sent[i - 1], self.sent[i]);
        v0 + (v1 - v0) * (x - x0) as f64 / (x1 - x0) as f64 - self.before as f64
    }

    /// Renders the next `out.len() / 2` frames (interleaved stereo).  No
    /// locks; no allocation, once running.
    pub fn render(&mut self, out: &mut [f32]) {
        let start = Instant::now();
        if self.shared.take_restart() {
            self.start_at(0.0);
        }
        let frames = out.len() / 2;
        let at = self.frame as i64;
        let beat = self.beat_of(self.heard(at));
        let ahead = 0.02 * self.track.rate as f64;
        let mut done = 0;
        while done < frames {
            let n = (frames - done).min(STEP);
            self.advance(&mut out[2 * done..2 * (done + n)], at + done as i64);
            done += n;
        }
        // The tempo as heard, over the 20 ms to come, for looking ahead.
        self.shared.publish(ClockSnapshot {
            frame: self.frame,
            beat,
            beats_per_frame: (self.beat_of(self.heard(at + ahead as i64)) - beat) / ahead,
        });
        self.frame += frames as u64;
        if let Some(r) = &mut self.reference {
            crate::sequencer::send_mono(r, out);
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

    const RATE: u32 = 48_000;

    /// A short tick on every beat, over a hum, of a band that wanders by 3%.
    fn band(beats: usize) -> (Track, BeatMap) {
        let mut times = vec![0.3];
        for i in 1..beats {
            times.push(times[i - 1] + 0.48 * (1.0 + 0.03 * (i as f64 / 9.0).sin()));
        }
        let n = ((times[beats - 1] + 1.0) * RATE as f64) as usize;
        let mut mono: Vec<f64> = (0..n).map(|i| 0.02 * (i as f64 * 0.02).sin()).collect();
        for t in &times {
            let k = (t * RATE as f64).round() as usize;
            for i in 0..400 {
                mono[k + i] += 0.8 * (i as f64 * 0.35).cos() * (-(i as f64) / 60.0).exp();
            }
        }
        let samples = mono.iter().flat_map(|x| [(x * 30000.0) as i16; 2]).collect();
        (Track { rate: RATE, samples }, BeatMap { times, first: 4, form: 16, figures: 2 })
    }

    /// Plays for a while, setting the tempo now and then, and gives the
    /// times (s) of ticks, and what the clock said the beat was at each.
    fn ticks(p: &mut Player, blocks: usize, tempo: impl Fn(usize) -> Option<f64>) -> Vec<(f64, f64)> {
        let shared = p.shared();
        let mut all = Vec::new();
        let mut clock = Vec::new();
        let mut buf = vec![0.0; 2 * 480];
        for b in 0..blocks {
            if let Some(t) = tempo(b) {
                shared.set_bpm(t);
            }
            p.render(&mut buf);
            clock.push(shared.snapshot());
            all.extend(buf.chunks(2).map(|f| f[0].abs()));
        }
        // the loudest point of each burst
        let mut found = Vec::new();
        let mut i = 0;
        while i + 2400 < all.len() {
            if all[i] > 0.2 {
                let k = (i..i + 1200).max_by(|a, b| all[*a].total_cmp(&all[*b])).unwrap();
                found.push((k as f64 / RATE as f64, clock[k / 480].beat_at(k as f64)));
                i = k + 2400;
            } else {
                i += 1;
            }
        }
        found
    }

    fn worst(found: &[(f64, f64)]) -> f64 {
        // in beats of about half a second
        found.iter().map(|f| (f.1 - f.1.round()).abs()).fold(0.0, f64::max)
    }

    #[test]
    fn at_its_own_tempo_it_is_untouched() {
        let (track, map) = band(30);
        let want: Vec<f32> = (0..96_000).map(|i| track.at(i)[0]).collect();
        let mut p = Player::new(track, map, Keep::Band);
        let mut buf = vec![0.0; 2 * 96_000];
        p.render(&mut buf);
        assert!((0..96_000).all(|i| (buf[2 * i] - want[i]).abs() < 1e-6));
    }

    #[test]
    fn the_clock_is_on_the_beat_at_other_tempos() {
        for (keep, tempo) in [(Keep::Band, 100.0), (Keep::Band, 140.0), (Keep::Steady, 110.0), (Keep::Steady, 125.0)] {
            let (track, map) = band(30);
            let mut p = Player::new(track, map, keep);
            p.shared().set_bpm(tempo);
            p.start_at(0.0);
            let found = ticks(&mut p, 1000, |_| None);
            assert!(found.len() > 15, "{keep:?} {tempo}: {} ticks", found.len());
            assert!(worst(&found) < 0.012, "{keep:?} {tempo}: {} beats off", worst(&found));
        }
    }

    #[test]
    fn steady_makes_a_wandering_band_even() {
        let (track, map) = band(40);
        let mut p = Player::new(track, map, Keep::Steady);
        p.shared().set_bpm(120.0);
        p.start_at(0.0);
        let found = ticks(&mut p, 1500, |_| None);
        for w in found.windows(2) {
            assert!((w[1].0 - w[0].0 - 0.5).abs() < 0.006, "{:?}", w);
        }
    }

    #[test]
    fn the_clock_stays_right_as_the_tempo_changes() {
        let (track, map) = band(60);
        let mut p = Player::new(track, map, Keep::Band);
        let found = ticks(&mut p, 2000, |b| (b % 150 == 149).then(|| [100.0, 135.0, 118.0][b / 150 % 3]));
        assert!(found.len() > 30);
        assert!(worst(&found) < 0.015, "{} beats off", worst(&found));
    }

    #[test]
    fn a_repeat_goes_on_counting() {
        let (track, map) = band(50);
        let mut p = Player::new(track, map, Keep::Steady);
        p.set_repeat(0.0, 16.0);
        p.shared().set_bpm(130.0);
        p.start_at(0.0);
        let found = ticks(&mut p, 2400, |_| None);
        assert_eq!(found.last().unwrap().1.round() as usize, found.len() - 1 - 4);
        assert!(found.len() > 45, "{}", found.len());
        assert!(worst(&found) < 0.012, "{} beats off", worst(&found));
    }
}
