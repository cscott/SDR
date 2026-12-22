//! Compares echo cancellers on recordings from the phone, by level alone:
//! no recognizer needed.
//!
//! ```text
//! sdr-aec [--align] [--aec NAME,NAME..] [--speech FILE.wav] [--out DIR] RECORDING.wav..
//! ```
//!
//! For each recording: the dB taken off the microphone where no one is
//! talking (from each result heard to the next prompt), which is
//! mostly echo when it is loud.
//!
//! `--align` first finds how much later than the reference the echo is, each
//! half second, and shifts the reference to keep it at 6 ms, as `io` does.
//!
//! `--speech` adds a recording of speech (16 kHz mono) to the microphone,
//! over and over, and reports how much of it is right after cancelling:
//! speech over (output with it - speech - output without it).

use sdr_sound::aec::{self, FRAME, RATE};
use std::path::{Path, PathBuf};

type R<T> = Result<T, Box<dyn std::error::Error>>;

fn read(path: &Path) -> R<Vec<Vec<f32>>> {
    let mut r = hound::WavReader::open(path)?;
    let n = r.spec().channels as usize;
    if r.spec().sample_rate != RATE {
        return Err(format!("{}: want {RATE} Hz", path.display()).into());
    }
    let mut out = vec![Vec::new(); n];
    for (i, s) in r.samples::<i16>().enumerate() {
        out[i % n].push(s? as f32 / 32768.0);
    }
    Ok(out)
}

fn quiet_spans(wav: &Path) -> R<Vec<(usize, usize)>> {
    let mut labels = Vec::new();
    for line in std::fs::read_to_string(wav.with_extension("txt"))?.lines() {
        let f: Vec<&str> = line.splitn(3, '\t').collect();
        if f.len() == 3 {
            labels.push((f[0].parse::<f64>()?, f[2].to_owned()));
        }
    }
    let at = |t: f64| (t * RATE as f64) as usize;
    Ok(labels
        .windows(2)
        .filter(|w| w[0].1.starts_with("heard: ") && w[1].1.starts_with("prompt: "))
        .map(|w| (at(w[0].0 + 0.05), at(w[1].0 + 0.3)))
        .filter(|s| s.1 > s.0)
        .collect())
}

fn cancel(name: &str, mic: &[f32], reference: &[f32]) -> (Vec<f32>, f64) {
    let mut aec = aec::create(name).unwrap_or_else(|| panic!("no canceller {name}; there are {:?}", aec::names()));
    let mut out = mic.to_vec();
    let t = std::time::Instant::now();
    for (m, r) in out.chunks_exact_mut(FRAME).zip(reference.chunks_exact(FRAME)) {
        aec.render(r);
        aec.capture(m);
    }
    (out, t.elapsed().as_secs_f64() / (mic.len() as f64 / RATE as f64))
}

/// How many samples `out` is behind `x`, up to 30 ms.
fn lateness(x: &[f32], out: &[f32]) -> usize {
    (0..RATE as usize * 30 / 1000)
        .max_by(|&a, &b| {
            let c = |lag: usize| x.iter().zip(&out[lag..]).map(|(x, y)| (x * y) as f64).sum::<f64>();
            c(a).total_cmp(&c(b))
        })
        .unwrap()
}

/// Without what is below 100 Hz, which some cancellers take out and no one
/// hears: a second-order Butterworth.
fn high_pass(x: &[f32]) -> Vec<f32> {
    let w = std::f64::consts::TAU * 100.0 / RATE as f64;
    let (c, a) = (w.cos(), w.sin() / std::f64::consts::SQRT_2);
    let (b, a0, a1, a2) = ((1.0 + c) / 2.0, 1.0 + a, -2.0 * c, 1.0 - a);
    let (mut x1, mut x2, mut y1, mut y2) = (0.0, 0.0, 0.0, 0.0);
    x.iter()
        .map(|&x| {
            let x = x as f64;
            let y = (b * (x - 2.0 * x1 + x2) - a1 * y1 - a2 * y2) / a0;
            (x2, x1, y2, y1) = (x1, x, y1, y);
            y as f32
        })
        .collect()
}

fn power(x: &[f32], spans: &[(usize, usize)]) -> f64 {
    let (mut s, mut n) = (0.0, 1e-9);
    for &(a, b) in spans {
        for v in &x[a.min(x.len())..b.min(x.len())] {
            s += (*v as f64).powi(2);
            n += 1.0;
        }
    }
    s / n + 1e-12
}

fn db(x: f64) -> f64 {
    10.0 * x.log10()
}

/// The reference, moved so that the echo comes 6 ms after it.  Also the
/// delays found, in ms.
fn align(mic: &[f32], reference: &[f32]) -> (Vec<f32>, Vec<f32>) {
    use rustfft::{FftPlanner, num_complex::Complex};
    const W: usize = 1 << 15;
    const HOP: usize = RATE as usize / 2;
    let max = (0.4 * RATE as f32) as i64;
    let mut planner = FftPlanner::<f32>::new();
    let (fwd, inv) = (planner.plan_fft_forward(W), planner.plan_fft_inverse(W));
    let n = mic.len();
    // Cross spectra, whitened, smoothed over a few seconds.
    let mut acc = vec![Complex::<f32>::default(); W];
    let mut lags: Vec<i64> = Vec::new();
    let mut last = 0;
    for start in (0..n).step_by(HOP) {
        let spectrum = |x: &[f32]| {
            let mut b: Vec<Complex<f32>> = (0..W)
                .map(|i| {
                    let h = (std::f32::consts::PI * i as f32 / W as f32).sin().powi(2);
                    // Centred on this half second.
                    let at = start as i64 + i as i64 + HOP as i64 / 2 - W as i64 / 2;
                    let v = if at >= 0 && (at as usize) < n { x[at as usize] } else { 0.0 };
                    Complex::new(v * h, 0.0)
                })
                .collect();
            fwd.process(&mut b);
            b
        };
        let (m, r) = (spectrum(mic), spectrum(reference));
        for k in 0..W {
            let c = m[k] * r[k].conj();
            acc[k] = acc[k] * 0.5 + c / (c.norm() + 1e-9);
        }
        let mut c = acc.clone();
        // (100 Hz to 6 kHz.)
        for (k, v) in c.iter_mut().enumerate() {
            let f = k.min(W - k) * RATE as usize / W;
            if !(100..6000).contains(&f) {
                *v = Complex::default();
            }
        }
        inv.process(&mut c);
        let at = |lag: i64| c[lag.rem_euclid(W as i64) as usize].norm();
        let best = (-max..max).max_by(|&a, &b| at(a).total_cmp(&at(b))).unwrap();
        let mean = (-max..max).map(at).sum::<f32>() / (2 * max) as f32;
        if at(best) > 12.0 * mean && (best - last).abs() > 8 {
            last = best;
        }
        lags.push(last);
    }
    // Nothing found yet at first: as the first found.
    let first = lags.iter().copied().find(|&l| l != 0).unwrap_or(0);
    for l in lags.iter_mut().take_while(|l| **l == 0) {
        *l = first;
    }
    let lead = (0.006 * RATE as f32) as i64;
    let out = (0..n)
        .map(|i| {
            let j = i as i64 - (lags[i / HOP] - lead);
            if j >= 0 && (j as usize) < n { reference[j as usize] } else { 0.0 }
        })
        .collect();
    (out, lags.iter().map(|&l| l as f32 * 1000.0 / RATE as f32).collect())
}

fn main() -> R<()> {
    let (mut names, mut speech, mut files, mut aligned, mut out_dir) =
        (vec!["kalman".to_owned()], None, Vec::new(), false, None);
    if cfg!(feature = "aec3") {
        names = ["aec3-linear", "aec3", "kalman"].map(str::to_owned).to_vec();
    }
    let mut args = std::env::args().skip(1);
    while let Some(a) = args.next() {
        match a.as_str() {
            "--align" => aligned = true,
            "--aec" => names = args.next().ok_or("--aec?")?.split(',').map(str::to_owned).collect(),
            "--speech" => speech = Some(read(Path::new(&args.next().ok_or("--speech?")?))?.swap_remove(0)),
            "--out" => out_dir = Some(PathBuf::from(args.next().ok_or("--out?")?)),
            _ => files.push(PathBuf::from(a)),
        }
    }
    if files.is_empty() {
        return Err("usage: sdr-aec [--align] [--aec NAMES] [--speech FILE.wav] [--out DIR] RECORDING.wav..".into());
    }
    let mut sums = vec![(0.0, 0.0, 0.0); names.len()];
    for f in &files {
        let mut ch = read(f)?;
        if ch.len() != 3 {
            return Err(format!("{}: want 3 channels: cleaned, microphone, reference", f.display()).into());
        }
        let (reference, mic) = (ch.pop().unwrap(), ch.pop().unwrap());
        let spans = quiet_spans(f)?;
        let (reference, lags) = if aligned { align(&mic, &reference) } else { (reference, vec![]) };
        println!("{}", f.file_stem().unwrap().to_string_lossy());
        if aligned {
            let mut steps: Vec<String> = Vec::new();
            for (i, l) in lags.iter().enumerate() {
                if i == 0 || (l - lags[i - 1]).abs() > 2.0 {
                    steps.push(format!("{:.0}s:{l:.0}", i as f32 / 2.0));
                }
            }
            println!("  echo delay (ms): {}", steps.join(" "));
        }
        let before = power(&high_pass(&mic), &spans);
        println!("  microphone {:.1} dB in {} spans", db(before), spans.len());
        for (i, name) in names.iter().enumerate() {
            let (out, load) = cancel(name, &mic, &reference);
            let off = db(before / power(&high_pass(&out), &spans));
            print!("  {name:12} {off:5.1} dB off, {:.2}% of a CPU", 100.0 * load);
            if let Some(dir) = &out_dir {
                std::fs::create_dir_all(dir)?;
                let spec = hound::WavSpec { channels: 1, sample_rate: RATE, bits_per_sample: 16, sample_format: hound::SampleFormat::Int };
                let name = format!("{}-{name}.wav", f.file_stem().unwrap().to_string_lossy());
                let mut w = hound::WavWriter::create(dir.join(name), spec)?;
                for x in &out {
                    w.write_sample((x.clamp(-1.0, 1.0) * 32767.0) as i16)?;
                }
                w.finalize()?;
            }
            sums[i].0 += off;
            if let Some(s) = &speech {
                let near: Vec<f32> = s.iter().copied().cycle().take(mic.len()).collect();
                let both: Vec<f32> = mic.iter().zip(&near).map(|(a, b)| a + b).collect();
                let (both, _) = cancel(name, &both, &reference);
                // After it has had five seconds.
                let all = [(5 * RATE as usize, mic.len())];
                // Some cancellers hold the sound back.
                let late = lateness(&near, &both);
                let (both, out) = (&both[late..], &out[late..]);
                let near = &near[..both.len()];
                // The speech, against all else that is in what comes out.
                let rest: Vec<f32> = both.iter().zip(near).map(|(a, b)| a - b).collect();
                let hurt: Vec<f32> = rest.iter().zip(out).map(|(a, b)| a - b).collect();
                let near = power(&high_pass(near), &all);
                let (snr, sdr) = (db(near / power(&high_pass(&rest), &all)), db(near / power(&high_pass(&hurt), &all)));
                let was = db(near / power(&high_pass(&mic), &all));
                print!("; speech {was:.1} dB over the rest -> {snr:.1}; harmed by {sdr:.1} dB below it");
                sums[i].1 += snr - was;
                sums[i].2 += sdr;
            }
            println!();
        }
    }
    let n = files.len() as f64;
    println!("average");
    for (name, (off, gain, sdr)) in names.iter().zip(sums) {
        print!("  {name:12} {:5.1} dB off", off / n);
        if speech.is_some() {
            print!("; speech better by {:.1} dB, harm {:.1} dB below it", gain / n, sdr / n);
        }
        println!();
    }
    Ok(())
}
