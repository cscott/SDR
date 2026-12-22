//! Plays a recording through the sound device, listens to the microphone, and
//! measures how the two line up.
//!
//! ```text
//! sdr-io RECORDING MAP.json [--seconds N] [--tempo BPM] [--bursts N] [--no-mic]
//!        [-o OUT.wav]        what was heard and its reference, in the form
//!                            of the demo's recordings
//!        [--stall S,MS]      hold up the audio thread for MS ms after S seconds
//! ```
//!
//! Every second it prints the delay from the reference to its echo, found
//! by comparing the two, which should be constant.

use sdr_sound::io::{self, Music, Settings};
use sdr_sound::player::{Keep, Player};
use sdr_sound::sequencer::Shared;
use sdr_sound::track::{BeatMap, Track};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};

/// Holds up the audio thread, once.
struct Stall {
    music: Box<dyn Music>,
    after: Option<(u64, Duration)>,
    frames: u64,
}

impl Music for Stall {
    fn render(&mut self, out: &mut [f32]) {
        self.frames += out.len() as u64 / 2;
        if let Some((at, how_long)) = self.after
            && self.frames > at
        {
            self.after = None;
            std::thread::sleep(how_long);
        }
        self.music.render(out);
    }
    fn shared(&self) -> Arc<Shared> {
        self.music.shared()
    }
}

/// The delay (frames) at which the second of each pair best matches the first,
/// and how well (0 to 1).
fn delay(p: &[[f32; 2]], most: usize) -> (usize, f32) {
    let n = p.len() - most;
    // differences, which have a sharper peak than music has
    let d: Vec<[f32; 2]> = p.windows(2).map(|w| [w[1][0] - w[0][0], w[1][1] - w[0][1]]).collect();
    let e1: f32 = d[..n - 1].iter().map(|x| x[1] * x[1]).sum();
    (0..most)
        .map(|k| {
            let (mut c, mut e0) = (0.0f32, 1e-9f32);
            for i in 0..n - 1 {
                c += d[i + k][0] * d[i][1];
                e0 += d[i + k][0] * d[i + k][0];
            }
            (k, c.abs() / (e0 * e1 + 1e-12).sqrt())
        })
        .max_by(|a, b| a.1.total_cmp(&b.1))
        .unwrap()
}

fn main() -> io::Result<()> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let get = |k: &str| args.iter().position(|a| a == k).and_then(|i| args.get(i + 1)).cloned();
    if args.len() < 2 {
        return Err("usage: sdr-io RECORDING MAP.json [options]; see the source".into());
    }
    let seconds: u64 = get("--seconds").map_or(Ok(20), |s| s.parse())?;
    let stall = match get("--stall") {
        Some(s) => {
            let (at, ms) = s.split_once(',').ok_or("--stall S,MS")?;
            Some((at.parse::<f64>()?, Duration::from_millis(ms.parse()?)))
        }
        None => None,
    };
    let settings = Settings {
        mic: !args.iter().any(|a| a == "--no-mic"),
        bursts: get("--bursts").map_or(Ok(2), |s| s.parse())?,
        ..Settings::default()
    };
    let (handle, mut pairs) = io::open(&settings, |rate| {
        let track = Track::load(Path::new(&args[0]), rate).map_err(|e| e.to_string())?;
        let map = BeatMap::load(Path::new(&args[1])).map_err(|e| e.to_string())?;
        let player = Player::new(track, map, Keep::Band);
        Ok(Box::new(Stall {
            music: Box::new(player),
            after: stall.map(|(s, d)| ((s * rate as f64) as u64, d)),
            frames: 0,
        }))
    })?;
    println!("{} Hz: {}", handle.rate(), handle.status());
    if let Some(t) = get("--tempo") {
        handle.shared().set_bpm(t.parse()?);
    }
    std::thread::sleep(Duration::from_millis(500)); // for the streams to settle
    handle.play(true);
    let rate = handle.rate() as usize;
    let mut recording = get("-o").map(|_| sdr_sound::recording::Recording::new());
    let mut to_16k = [0, 1].map(|_| sdr_sound::resample::Resampler::new(rate as u32, 16_000));
    let mut low: [Vec<f32>; 2] = Default::default();
    let start = Instant::now();
    let mut last = Vec::new();
    println!("  s   beat    echo after    match   out ms  mic ms  underruns  slips  buffer  longest ms");
    for s in 1..=seconds {
        while start.elapsed() < Duration::from_secs(s) {
            std::thread::sleep(Duration::from_millis(10));
            let n = pairs.slots();
            if let Ok(chunk) = pairs.read_chunk(n) {
                last.extend(chunk);
            }
        }
        let beat = handle.beat_now();
        let st = handle.stats();
        let line = if last.len() > rate / 2 {
            let (d, r) = delay(&last[last.len() - rate / 2..], rate / 25);
            format!("{:7.2} ms    {r:.2}", d as f64 * 1000.0 / rate as f64)
        } else {
            "      -        -".into()
        };
        println!(
            "{s:3} {beat:6.2}  {line}   {:6.1}  {:6.1}  {:9}  {:5}  {:6}  {:.2}",
            st.output_ms, st.mic_ms, st.underruns, st.slips, st.buffer_frames, st.callback_ms_max
        );
        if let Some(r) = &mut recording {
            for k in 0..2 {
                let x: Vec<f32> = last.iter().map(|p| p[k]).collect();
                to_16k[k].process(&x, &mut low[k]);
            }
            let n = low[0].len().min(low[1].len());
            r.push(&vec![0.0; n], &low[0][..n], &low[1][..n]);
            low.iter_mut().for_each(|l| drop(l.drain(..n)));
        }
        last.clear();
    }
    if let (Some(r), Some(path)) = (recording, get("-o")) {
        let base = PathBuf::from(path).with_extension("");
        let wav = r.write(&base, serde_json::json!({"made_by": "sdr-io"}), serde_json::json!({}))?;
        println!("wrote {}", wav.display());
    }
    Ok(())
}
