//! Plays a recording through the game's player, into a file.
//!
//! ```text
//! sdr-music RECORDING MAP.json -o OUT.wav [options]
//!     --tempo BPM[,BPM...]   change to each in turn [the recording's own]
//!     --every BEATS          this often [64]
//!     --steady               exactly that tempo; otherwise the band's own
//!                            small changes stay
//!     --repeat N             go round the first N figures for ever
//!     --from BEAT            [0]
//!     --beats N              how much to play [128]
//!     --clicks               a click on each beat of the game's clock, higher on
//!                            every eighth, and highest at each figure
//!     --clock OUT.json       when the clock said each beat was (s)
//!     --rate HZ              [48000]
//! ```
//!
//! It prints how much of one processor the player takes.

use sdr_sound::player::{Keep, Player};
use sdr_sound::track::{BeatMap, Track};
use std::path::Path;
use std::time::Instant;

fn main() -> Result<(), Box<dyn std::error::Error>> {
    let args: Vec<String> = std::env::args().skip(1).collect();
    let flag = |k: &str| args.iter().any(|a| a == k);
    let get = |k: &str| args.iter().position(|a| a == k).and_then(|i| args.get(i + 1)).cloned();
    if args.len() < 2 || get("-o").is_none() {
        return Err("usage: sdr-music RECORDING MAP.json -o OUT.wav [options]; see the source".into());
    }
    let num = |k: &str, d: f64| get(k).map_or(Ok(d), |v| v.parse::<f64>());
    let rate = num("--rate", 48_000.0)? as u32;
    let t = Instant::now();
    let track = Track::load(Path::new(&args[0]), rate)?;
    let map = BeatMap::load(Path::new(&args[1]))?;
    let seconds = track.frames() as f64 / rate as f64;
    println!("{seconds:.1} s, loaded in {:.2} s; {:.1} beats a minute", t.elapsed().as_secs_f64(), map.bpm());
    let tempos: Vec<f64> = match get("--tempo") {
        Some(v) => v.split(',').map(str::parse).collect::<Result<_, _>>()?,
        None => vec![map.bpm()],
    };
    let every = num("--every", 64.0)?;
    let from = num("--from", 0.0)?;
    let until = from + num("--beats", 128.0)?;
    let form = map.form as i64;
    let start = map.time_of(from);
    let mut player = Player::new(track, map, if flag("--steady") { Keep::Steady } else { Keep::Band });
    if let Some(n) = get("--repeat") {
        player.set_repeat(0.0, n.parse::<f64>()? * form as f64);
    }
    let shared = player.shared();
    shared.set_bpm(tempos[0]);
    player.start_at(start);

    let block = 512;
    let mut out: Vec<f32> = Vec::new();
    let mut buf = vec![0.0; 2 * block];
    let mut beats = Vec::new();
    let mut worst = 0.0f64;
    let t = Instant::now();
    loop {
        let now = shared.snapshot().beat;
        if now >= until {
            break;
        }
        let k = ((now - from) / every).max(0.0) as usize;
        shared.set_bpm(tempos[k.min(tempos.len() - 1)]);
        let t = Instant::now();
        player.render(&mut buf);
        worst = worst.max(t.elapsed().as_secs_f64());
        let c = shared.snapshot();
        let mut b = c.beat.ceil().max(beats.last().map_or(f64::MIN, |l: &(i64, f64)| l.0 as f64 + 1.0));
        while (b - c.beat) / c.beats_per_frame < block as f64 {
            beats.push((b as i64, (c.frame as f64 + (b - c.beat) / c.beats_per_frame) / rate as f64));
            b += 1.0;
        }
        out.extend(&buf);
    }
    let played = out.len() as f64 / 2.0 / rate as f64;
    println!(
        "{played:.1} s played with {:.1}% of one processor; the slowest block took {:.1} ms of its {:.1}",
        100.0 * t.elapsed().as_secs_f64() / played,
        1000.0 * worst,
        1000.0 * block as f64 / rate as f64
    );
    if flag("--clicks") {
        // The music well down, or its own beat hides them.
        out.iter_mut().for_each(|o| *o *= 0.3);
        for (b, at) in &beats {
            let (hz, gain) = match b.rem_euclid(form) {
                0 => (2800.0, 0.8),
                k if k % 8 == 0 => (1800.0, 0.65),
                _ => (1100.0, 0.5),
            };
            let first = (at * rate as f64) as usize;
            for i in 0..(rate as usize * 8 / 100) {
                let s = i as f32 / rate as f32;
                let x = gain * (std::f32::consts::TAU * hz * s).sin() * (-45.0 * s).exp();
                for c in 0..2 {
                    if let Some(o) = out.get_mut(2 * (first + i) + c) {
                        *o += x;
                    }
                }
            }
        }
    }
    if let Some(path) = get("--clock") {
        std::fs::write(path, serde_json::to_string(&beats)?)?;
    }
    let spec = hound::WavSpec { channels: 2, sample_rate: rate, bits_per_sample: 16, sample_format: hound::SampleFormat::Int };
    let mut wav = hound::WavWriter::create(get("-o").unwrap(), spec)?;
    for x in out {
        wav.write_sample((x.clamp(-1.0, 1.0) * 32767.0) as i16)?;
    }
    wav.finalize()?;
    Ok(())
}
