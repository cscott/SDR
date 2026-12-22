//! Both directions of sound at once, and what belongs with what.
//!
//! The device calls [`Duplex::callback`] for every block it wants to play,
//! and in the same call hands over whatever the microphone has caught.  Output
//! and microphone frames are each numbered from 0 as they are written and
//! read.  From time to time the device says that frame number so-and-so
//! passes the speaker, or passed the microphone, at a certain time
//! ([`Mark`]).  From those, [`Duplex`] knows which output frame was leaving
//! the speaker as each microphone frame was caught.
//!
//! When the device drops out (an underrun, say), one of the two streams slips
//! against the other.  The marks show it, and the pairing moves over.

use super::Music;
use crate::sequencer::Shared;
use rtrb::{Consumer, Producer, RingBuffer};
use std::sync::atomic::{AtomicBool, AtomicI64, AtomicU32, AtomicU64, Ordering::*};
use std::sync::{Arc, Mutex};

/// `[microphone, what the speaker was playing just then]`, mono, at the
/// device's rate.
pub type Pairs = Consumer<[f32; 2]>;

/// Frame number `frame` passes the speaker or the microphone at `ns`, on a
/// monotonic clock that both use.
#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Mark {
    pub frame: i64,
    pub ns: i64,
}

/// The reference runs ahead of the speaker by this much, so that errors in the
/// marks can't put an echo before its cause.  Seconds.
pub const LEAD: f64 = 0.006;
/// Pairs wait this long at most to be read.  Seconds.
const PATIENCE: usize = 2;

/// Follows when frame 0 of a stream was, or would have been: a constant, if
/// the stream never slips and the clocks agree.
struct Tracker {
    ns_per_frame: f64,
    recent: [f64; Tracker::WINDOW],
    n: usize,
    /// ns; NAN before there is one.
    start: f64,
    /// The last window's, if that was far from `start`.
    far: Option<f64>,
    slips: u32,
}

impl Tracker {
    const WINDOW: usize = 24;
    /// ns.  A window that is out by more, and then another, is a slip.
    const SLIP: f64 = 2e6;

    fn new(rate: u32) -> Tracker {
        Tracker {
            ns_per_frame: 1e9 / rate as f64,
            recent: [0.0; Tracker::WINDOW],
            n: 0,
            start: f64::NAN,
            far: None,
            slips: 0,
        }
    }

    fn mark(&mut self, m: Mark) {
        self.recent[self.n] = m.ns as f64 - m.frame as f64 * self.ns_per_frame;
        self.n += 1;
        // a first idea soon, and then by whole windows
        if self.n < Tracker::WINDOW && !(self.start.is_nan() && self.n == 8) {
            return;
        }
        let all = &mut self.recent[..self.n];
        all.sort_unstable_by(f64::total_cmp);
        let median = all[self.n / 2];
        self.n = 0;
        if self.start.is_nan() {
            self.start = median;
            return;
        }
        let off = median - self.start;
        if off.abs() < Tracker::SLIP {
            // The two clocks drift, or the marks wobble.
            self.start += 0.15 * off;
            self.far = None;
        } else if self.far.is_some_and(|f| (f - median).abs() < Tracker::SLIP) {
            self.start = median;
            self.far = None;
            self.slips += 1;
        } else {
            self.far = Some(median);
        }
    }

    fn ns_of(&self, frame: f64) -> f64 {
        self.start + frame * self.ns_per_frame
    }

    fn frame_at(&self, ns: f64) -> f64 {
        (ns - self.start) / self.ns_per_frame
    }
}

/// What the audio thread tells everyone else.
#[derive(Default)]
struct Told {
    playing: AtomicBool,
    /// When output frame 0 was, or would have been, heard: f64 bits; ns.
    speaker_start: AtomicU64,
    /// The output frame at which the music would have started, had it never paused.
    music_start: AtomicI64,
    output_frames: AtomicI64,
    mic_frames: AtomicI64,
    pairs_lost: AtomicU64,
    /// f64 bits; ms from rendering to hearing, and from hearing to reading.
    output_ms: AtomicU64,
    mic_ms: AtomicU64,
    slips: AtomicU32,
    /// Counted by the device.
    underruns: AtomicU32,
    buffer_frames: AtomicU32,
    callback_ns_max: AtomicU64,
    /// The device has gone, for this reason.
    lost: Mutex<Option<String>>,
}

/// For a device to say that it has gone.
pub struct Alarm(Arc<Told>);

impl Alarm {
    pub fn lost(&self, why: &str) {
        *self.0.lost.lock().unwrap() = Some(why.to_owned());
    }
}

/// To be called by a device, on its audio thread.
pub struct Duplex {
    rate: u32,
    music: Box<dyn Music>,
    /// Music to change to; and the old, to be dropped elsewhere.
    next: Consumer<Box<dyn Music>>,
    old: Producer<Box<dyn Music>>,
    pairs: Producer<[f32; 2]>,
    /// The last few seconds played, mono; output frame f is at f % len.
    played: Vec<f32>,
    out_frames: i64,
    mic_frames: i64,
    music_start: i64,
    speaker: Tracker,
    mic: Tracker,
    /// Microphone frame i goes with output frame i + offset.
    offset: Option<i64>,
    sliding: bool,
    /// For fading in and out.
    gain: f32,
    buf: Vec<f32>,
    told: Arc<Told>,
}

/// For everyone but the audio thread.  Dropping it stops the sound.
pub struct Handle {
    rate: u32,
    told: Arc<Told>,
    shared: Mutex<Arc<Shared>>,
    next: Mutex<(Producer<Box<dyn Music>>, Consumer<Box<dyn Music>>)>,
    now: fn() -> i64,
    status: Mutex<String>,
    /// Keeps the device's streams open.
    #[cfg_attr(not(any(target_os = "android", feature = "cpal")), allow(dead_code))]
    device: Option<Box<dyn std::any::Any + Send + Sync>>,
}

/// `now` reads the clock that the device's marks are on.
pub fn duplex(rate: u32, music: Box<dyn Music>, now: fn() -> i64) -> (Duplex, Handle, Pairs) {
    let (to_audio, next) = RingBuffer::new(2);
    let (old, from_audio) = RingBuffer::new(4);
    let (pairs, consumer) = RingBuffer::new(PATIENCE * rate as usize);
    let told = Arc::new(Told::default());
    told.speaker_start.store(f64::NAN.to_bits(), Relaxed);
    let handle = Handle {
        rate,
        told: told.clone(),
        shared: Mutex::new(music.shared()),
        next: Mutex::new((to_audio, from_audio)),
        now,
        status: Mutex::new(String::new()),
        device: None,
    };
    let d = Duplex {
        rate,
        music,
        next,
        old,
        pairs,
        played: vec![0.0; 4 * rate as usize],
        out_frames: 0,
        mic_frames: 0,
        music_start: 0,
        speaker: Tracker::new(rate),
        mic: Tracker::new(rate),
        offset: None,
        sliding: false,
        gain: 0.0,
        buf: vec![0.0; rate as usize],
        told,
    };
    (d, handle, consumer)
}

impl Duplex {
    pub fn output_frames(&self) -> i64 {
        self.out_frames
    }

    pub fn mic_frames(&self) -> i64 {
        self.mic_frames
    }

    pub fn speaker_mark(&mut self, m: Mark) {
        self.speaker.mark(m);
        self.told.speaker_start.store(self.speaker.start.to_bits(), Relaxed);
    }

    pub fn mic_mark(&mut self, m: Mark) {
        self.mic.mark(m);
    }

    pub fn alarm(&self) -> Alarm {
        Alarm(self.told.clone())
    }

    /// The device played silence for want of anything better.
    pub fn underrun(&self) {
        self.told.underruns.fetch_add(1, Relaxed);
    }

    pub fn buffer_frames(&self, n: u32) {
        self.told.buffer_frames.store(n, Relaxed);
    }

    /// Fills `out` (interleaved stereo), and takes in what `read` has of the
    /// microphone.  `read` fills as much of what it is given as it can (mono), and
    /// returns how much; it is called until there is no more.  `now` is the time.
    pub fn callback(&mut self, out: &mut [f32], read: &mut dyn FnMut(&mut [f32]) -> usize, now: i64) {
        self.play(out);
        // After playing, so that what goes with the newest of it is there.
        let mut buf = std::mem::take(&mut self.buf);
        self.align();
        loop {
            let n = read(&mut buf);
            self.pair(&buf[..n]);
            if n < buf.len() {
                break;
            }
        }
        self.buf = buf;

        let t = &self.told;
        t.output_frames.store(self.out_frames, Relaxed);
        t.mic_frames.store(self.mic_frames, Relaxed);
        t.slips.store(self.speaker.slips + self.mic.slips, Relaxed);
        let ms = |ns: f64| (ns / 1e6).to_bits();
        t.output_ms.store(ms(self.speaker.ns_of(self.out_frames as f64) - now as f64), Relaxed);
        t.mic_ms.store(ms(now as f64 - self.mic.ns_of(self.mic_frames as f64)), Relaxed);
    }

    /// The time the callback took.
    pub fn took(&self, ns: u64) {
        self.told.callback_ns_max.fetch_max(ns, Relaxed);
    }

    fn play(&mut self, out: &mut [f32]) {
        let frames = out.len() / 2;
        if !self.old.is_full()
            && let Ok(music) = self.next.pop()
        {
            let old = std::mem::replace(&mut self.music, music);
            let _ = self.old.push(old);
            self.music_start = self.out_frames;
        }
        let playing = self.told.playing.load(Relaxed);
        if playing || self.gain > 0.0 {
            self.music.render(out);
            if !playing || self.gain < 1.0 {
                // 5 ms
                let step = if playing { 1.0 } else { -1.0 } / (0.005 * self.rate as f32);
                for f in out.chunks_exact_mut(2) {
                    self.gain = (self.gain + step).clamp(0.0, 1.0);
                    f[0] *= self.gain;
                    f[1] *= self.gain;
                }
            }
        } else {
            out.fill(0.0);
            self.music_start += frames as i64;
        }
        self.told.music_start.store(self.music_start, Relaxed);
        let len = self.played.len();
        for (i, f) in out.chunks_exact(2).enumerate() {
            self.played[(self.out_frames as usize + i) % len] = 0.5 * (f[0] + f[1]);
        }
        self.out_frames += frames as i64;
    }

    fn align(&mut self) {
        if self.speaker.start.is_nan() || self.mic.start.is_nan() {
            return;
        }
        let want = self.speaker.frame_at(self.mic.ns_of(0.0)) + LEAD * self.rate as f64;
        let Some(offset) = self.offset else {
            self.offset = Some(want.round() as i64);
            return;
        };
        // Leave it while it is near enough: a canceller likes it still.
        // Otherwise move a frame at a time, or all at once after a slip.
        let off = want - offset as f64;
        let ms = self.rate as f64 / 1000.0;
        if off.abs() > ms {
            self.offset = Some(want.round() as i64);
        } else if off.abs() > 0.25 * ms || self.sliding {
            self.sliding = off.abs() > 1.0;
            self.offset = Some(offset + off.signum() as i64);
        }
    }

    fn pair(&mut self, mic: &[f32]) {
        let first = self.mic_frames;
        self.mic_frames += mic.len() as i64;
        let Some(offset) = self.offset else { return };
        let len = self.played.len() as i64;
        let n = mic.len().min(self.pairs.slots());
        self.told.pairs_lost.fetch_add((mic.len() - n) as u64, Relaxed);
        if let Ok(chunk) = self.pairs.write_chunk_uninit(n) {
            chunk.fill_from_iter(mic.iter().enumerate().map(|(i, m)| {
                let f = first + i as i64 + offset;
                let known = f >= 0 && f < self.out_frames && f > self.out_frames - len;
                [*m, if known { self.played[(f % len) as usize] } else { 0.0 }]
            }));
        }
    }
}

/// How the device is doing.
#[derive(Clone, Debug, Default)]
pub struct Stats {
    pub rate: u32,
    pub output_frames: i64,
    pub mic_frames: i64,
    /// From rendering a frame to its being heard; from hearing one to our reading it.
    pub output_ms: f64,
    pub mic_ms: f64,
    /// Times the output ran dry, as counted by the device.
    pub underruns: u32,
    /// Times either stream was found to have slipped, and was put right.
    pub slips: u32,
    /// Microphone frames nobody read in time.
    pub pairs_lost: u64,
    pub buffer_frames: u32,
    pub callback_ms_max: f64,
}

#[cfg_attr(not(any(target_os = "android", feature = "cpal")), allow(dead_code))]
impl Handle {
    pub(super) fn keep(&mut self, device: Box<dyn std::any::Any + Send + Sync>) {
        self.device = Some(device);
    }

    pub(super) fn say(&self, status: String) {
        *self.status.lock().unwrap() = status;
    }

    /// About the device; what is wrong, if anything is.
    pub fn status(&self) -> String {
        self.status.lock().unwrap().clone()
    }

    /// If the device has gone (headphones were plugged in or out, say), why.  Drop
    /// this then, and open it again.
    pub fn lost(&self) -> Option<String> {
        self.told.lost.lock().unwrap().clone()
    }

    pub fn rate(&self) -> u32 {
        self.rate
    }

    /// Starts or pauses the music.  The device goes on, and so does the
    /// microphone.
    pub fn play(&self, on: bool) {
        self.told.playing.store(on, Relaxed);
    }

    pub fn is_playing(&self) -> bool {
        self.told.playing.load(Relaxed)
    }

    /// Changes the music, which must be at [`Handle::rate`].  False if the
    /// audio thread has not taken up the last change yet.
    pub fn set_music(&self, music: Box<dyn Music>) -> bool {
        let mut next = self.next.lock().unwrap();
        while next.1.pop().is_ok() {} // drop the old ones here
        let shared = music.shared();
        let ok = next.0.push(music).is_ok();
        if ok {
            *self.shared.lock().unwrap() = shared;
        }
        ok
    }

    /// The music's clock and tempo.
    pub fn shared(&self) -> Arc<Shared> {
        self.shared.lock().unwrap().clone()
    }

    /// The beat leaving the speaker now.
    pub fn beat_now(&self) -> f64 {
        let snap = self.shared().snapshot();
        let start = f64::from_bits(self.told.speaker_start.load(Relaxed));
        if start.is_nan() {
            return snap.beat; // the device has not said yet
        }
        let frame = ((self.now)() as f64 - start) * self.rate as f64 / 1e9;
        if !self.is_playing() {
            return snap.beat;
        }
        snap.beat_at(frame - self.told.music_start.load(Relaxed) as f64)
    }

    pub fn stats(&self) -> Stats {
        let t = &self.told;
        Stats {
            rate: self.rate,
            output_frames: t.output_frames.load(Relaxed),
            mic_frames: t.mic_frames.load(Relaxed),
            output_ms: f64::from_bits(t.output_ms.load(Relaxed)),
            mic_ms: f64::from_bits(t.mic_ms.load(Relaxed)),
            underruns: t.underruns.load(Relaxed),
            slips: t.slips.load(Relaxed),
            pairs_lost: t.pairs_lost.load(Relaxed),
            buffer_frames: t.buffer_frames.load(Relaxed),
            callback_ms_max: t.callback_ns_max.load(Relaxed) as f64 / 1e6,
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::sequencer::ClockSnapshot;

    const RATE: u32 = 48_000;

    /// Noise, at 120 beats a minute.
    struct Noise(u32, u64, Arc<Shared>);
    impl Music for Noise {
        fn render(&mut self, out: &mut [f32]) {
            self.2.publish(ClockSnapshot { frame: self.1, beat: self.1 as f64 / 24_000.0, beats_per_frame: 1.0 / 24_000.0 });
            self.1 += out.len() as u64 / 2;
            for f in out.chunks_exact_mut(2) {
                self.0 = self.0.wrapping_mul(1_664_525).wrapping_add(1_013_904_223);
                f.fill((self.0 >> 8) as f32 / (1 << 24) as f32 - 0.5);
            }
        }
        fn shared(&self) -> Arc<Shared> {
            self.2.clone()
        }
    }

    /// A pretend device: its speaker sounds in its microphone 2 ms later.
    struct Room {
        out_latency: i64,
        mic_latency: i64,
        /// Output frame at which the speaker gives a gap, and how long.
        gap: Option<(i64, i64)>,
        /// Marks are out by up to this much; ns.
        noise: i64,
        /// The microphone's clock runs fast by this much.
        skew: f64,
    }

    /// Runs it for some seconds and gives the pairs.
    fn run(room: &Room, seconds: f64) -> (Vec<[f32; 2]>, Stats) {
        let (mut d, handle, mut pairs) = duplex(RATE, Box::new(Noise(1, 0, Default::default())), || 0);
        handle.play(true);
        let (block, frames) = (192i64, (seconds * RATE as f64) as i64);
        // the sound in the air at each frame of true time
        let mut air = vec![0.0f32; (frames + 48_000) as usize];
        let mut all = Vec::new();
        let mut out = vec![0.0; 2 * block as usize];
        let mut rng = 7u64;
        let mut jitter = |n: i64| {
            rng = rng.wrapping_mul(6_364_136_223_846_793_005).wrapping_add(1);
            if n == 0 { 0 } else { ((rng >> 33) as i64) % (2 * n) - n }
        };
        let ns = |f: f64| (f * 1e9 / RATE as f64) as i64;
        let mut t = 0i64;
        while t < frames {
            let first = d.output_frames();
            let slip = |f: i64| room.gap.map_or(0, |(at, len)| if f >= at { len } else { 0 });
            // the marks: where the streams are now, by the true clock
            let heard = t - room.out_latency;
            if heard > 0 {
                let f = if heard > room.gap.map_or(i64::MAX, |g| g.0 + g.1) { heard - slip(i64::MAX) } else { heard };
                d.speaker_mark(Mark { frame: f, ns: ns(t as f64) + jitter(room.noise) });
            }
            let caught = ((t - room.mic_latency) as f64 * (1.0 + room.skew)).max(0.0) as i64;
            if caught > 0 {
                d.mic_mark(Mark { frame: caught, ns: ns((t - room.mic_latency) as f64) + jitter(room.noise) });
            }
            let from = d.mic_frames();
            let air_ref = &air;
            let mut given = from;
            let mut read = |b: &mut [f32]| {
                let n = ((caught - given).max(0) as usize).min(b.len());
                for (i, x) in b[..n].iter_mut().enumerate() {
                    let at = ((given + i as i64) as f64 / (1.0 + room.skew)).round() as i64 - 96;
                    *x = if at >= 0 { 0.4 * air_ref[at as usize] } else { 0.0 };
                }
                given += n as i64;
                n
            };
            d.callback(&mut out, &mut read, ns(t as f64));
            for i in 0..block {
                let at = t + room.out_latency + i + slip(first + i);
                if (at as usize) < air.len() {
                    air[at as usize] = out[2 * i as usize];
                }
            }
            while let Ok(p) = pairs.pop() {
                all.push(p);
            }
            t += block;
        }
        (all, handle.stats())
    }

    /// By how many frames the echo follows its reference, over some pairs.
    fn delay(p: &[[f32; 2]]) -> i64 {
        (0..1500)
            .max_by(|a, b| {
                let c = |d: usize| p[d..].iter().zip(p).map(|(m, r)| m[0] * r[1]).sum::<f32>();
                c(*a as usize).total_cmp(&c(*b as usize))
            })
            .unwrap()
    }

    const WANT: i64 = 96 + 288; // 2 ms of air, and LEAD

    #[test]
    fn the_echo_is_where_it_should_be_whatever_the_latency() {
        for (out_latency, mic_latency) in [(480, 240), (3000, 1000), (9600, 4800)] {
            let room = Room { out_latency, mic_latency, gap: None, noise: 0, skew: 0.0 };
            let (p, s) = run(&room, 2.0);
            let d = delay(&p[p.len() - 20_000..]);
            assert!((d - WANT).abs() <= 1, "{d}");
            assert!((s.output_ms - (out_latency + 192) as f64 / 48.0).abs() < 0.1, "{s:?}");
            assert_eq!(s.slips, 0);
        }
    }

    #[test]
    fn rough_timestamps_don_t_disturb_it() {
        let room = Room { out_latency: 2000, mic_latency: 960, gap: None, noise: 1_000_000, skew: 0.0 };
        let (p, s) = run(&room, 8.0);
        for k in 1..8 {
            let d = delay(&p[k * 40_000..k * 40_000 + 20_000]);
            assert!((d - WANT).abs() <= 24, "{d}"); // half a ms
        }
        assert_eq!(s.slips, 0);
    }

    #[test]
    fn after_a_dropout_it_puts_itself_right() {
        let room = Room { out_latency: 2000, mic_latency: 960, gap: Some((96_000, 1100)), noise: 200_000, skew: 0.0 };
        let (p, s) = run(&room, 5.0);
        assert!((delay(&p[50_000..70_000]) - WANT).abs() <= 6);
        let after = delay(&p[p.len() - 60_000..p.len() - 40_000]);
        assert!((after - WANT).abs() <= 6, "{after}");
        assert_eq!(s.slips, 1);
    }

    #[test]
    fn clocks_that_differ_are_followed() {
        // 60 parts in a million: 12 ms over 200 s, or here 1.2 ms over 20
        let room = Room { out_latency: 2000, mic_latency: 960, gap: None, noise: 50_000, skew: 6e-5 };
        let (p, s) = run(&room, 20.0);
        let d = delay(&p[p.len() - 20_000..]);
        assert!((d - WANT).abs() <= 24, "{d}");
        assert_eq!(s.slips, 0);
    }

    #[test]
    fn the_beat_heard_allows_for_the_latency_and_for_pauses() {
        use std::sync::atomic::AtomicI64;
        static NOW: AtomicI64 = AtomicI64::new(0);
        let (mut d, handle, _pairs) = duplex(RATE, Box::new(Noise(1, 0, Default::default())), || NOW.load(Relaxed));
        let mut out = vec![0.0; 2 * 480];
        // 10 ms blocks, heard 50 ms after they are rendered
        let mut block = |d: &mut Duplex| {
            let now = NOW.load(Relaxed);
            let f = d.output_frames();
            d.speaker_mark(Mark { frame: f, ns: now + 50_000_000 });
            d.callback(&mut out, &mut |_| 0, now);
            NOW.fetch_add(10_000_000, Relaxed);
        };
        (0..100).for_each(|_| block(&mut d)); // 1 s of silence
        handle.play(true);
        (0..100).for_each(|_| block(&mut d)); // 1 s of music: 2 beats rendered
        let b = handle.beat_now();
        assert!((b - 1.9).abs() < 0.001, "{b}"); // less 50 ms
        handle.play(false);
        (0..100).for_each(|_| block(&mut d));
        handle.play(true);
        (0..50).for_each(|_| block(&mut d));
        // one block was the fade out
        let b = handle.beat_now();
        assert!((b - 2.92).abs() < 0.001, "{b}");
    }

    #[test]
    fn music_can_be_changed() {
        let (mut d, handle, _pairs) = duplex(RATE, Box::new(Noise(1, 0, Default::default())), || 0);
        handle.play(true);
        let mut out = vec![0.0; 960];
        d.callback(&mut out, &mut |_| 0, 0);
        let other: Arc<Shared> = Default::default();
        assert!(handle.set_music(Box::new(Noise(2, 0, other.clone()))));
        d.callback(&mut out, &mut |_| 0, 0);
        d.callback(&mut out, &mut |_| 0, 0);
        assert_eq!(other.snapshot().frame, 480);
        assert!(Arc::ptr_eq(&handle.shared(), &other));
    }
}
