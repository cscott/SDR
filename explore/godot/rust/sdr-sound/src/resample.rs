//! Streaming sample-rate conversion (windowed sinc), for bringing the
//! engine's mix rate (44.1 or 48 kHz) down to the 16 kHz that the echo
//! canceller and the recognizers use.

pub struct Resampler {
    /// Input samples per output sample.
    step: f64,
    /// Kernel half-width, in input samples.
    half: usize,
    /// Kernel sampled at `PHASES` points per input sample, from 0 to `half`.
    table: Vec<f32>,
    /// Input not yet consumed, starting at input index `base`.
    history: Vec<f32>,
    /// Position of the next output sample, relative to history[0].
    t: f64,
}

const PHASES: usize = 64;
const ZEROS: f64 = 12.0; // zero crossings of the sinc on each side

impl Resampler {
    pub fn new(from_hz: u32, to_hz: u32) -> Resampler {
        let step = from_hz as f64 / to_hz as f64;
        // Low-pass a little below the lower Nyquist rate.
        let cutoff = 0.92 * (1.0 / step).min(1.0);
        let half = (ZEROS / cutoff).ceil() as usize;
        let table = (0..=half * PHASES + 1)
            .map(|i| {
                let x = i as f64 / PHASES as f64;
                let sinc = if x == 0.0 {
                    1.0
                } else {
                    let a = std::f64::consts::PI * x * cutoff;
                    a.sin() / a
                };
                // Blackman window over [-half, half].
                let w = x / half as f64;
                let window = if w >= 1.0 {
                    0.0
                } else {
                    0.42 + 0.5 * (std::f64::consts::PI * w).cos()
                        + 0.08 * (2.0 * std::f64::consts::PI * w).cos()
                };
                (cutoff * sinc * window) as f32
            })
            .collect();
        Resampler {
            step,
            half,
            table,
            // Start with silence before the first sample.
            history: vec![0.0; half],
            t: half as f64,
        }
    }

    fn kernel(&self, x: f64) -> f32 {
        let p = x.abs() * PHASES as f64;
        let i = p as usize;
        if i + 1 >= self.table.len() {
            return 0.0;
        }
        let f = (p - i as f64) as f32;
        self.table[i] * (1.0 - f) + self.table[i + 1] * f
    }

    /// Converts `input`, appending to `out`.  Output lags the input by the
    /// kernel's half-width (12 output samples, under 1 ms).
    pub fn process(&mut self, input: &[f32], out: &mut Vec<f32>) {
        self.history.extend_from_slice(input);
        let h = self.half as f64;
        while self.t + h < self.history.len() as f64 {
            let centre = self.t.floor() as isize;
            let mut acc = 0.0f32;
            for i in (centre - self.half as isize + 1)..=(centre + self.half as isize) {
                acc += self.history[i as usize] * self.kernel(self.t - i as f64);
            }
            out.push(acc);
            self.t += self.step;
        }
        // Keep what the next outputs still need.
        let keep_from = (self.t.floor() as usize).saturating_sub(self.half);
        self.history.drain(..keep_from);
        self.t -= keep_from as f64;
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn tone(hz: f64, rate: u32, n: usize) -> Vec<f32> {
        (0..n)
            .map(|i| (2.0 * std::f64::consts::PI * hz * i as f64 / rate as f64).sin() as f32)
            .collect()
    }

    fn rms(x: &[f32]) -> f32 {
        (x.iter().map(|v| v * v).sum::<f32>() / x.len() as f32).sqrt()
    }

    #[test]
    fn keeps_speech_band_and_removes_aliases() {
        for from in [44_100, 48_000] {
            let mut pass = Vec::new();
            let mut r = Resampler::new(from, 16_000);
            // In uneven chunks, as the audio thread delivers them.
            for chunk in tone(1000.0, from, from as usize).chunks(441) {
                r.process(chunk, &mut pass);
            }
            assert!((pass.len() as i64 - 16_000).abs() <= 13, "{}", pass.len());
            assert!((rms(&pass[1000..]) - 0.7071).abs() < 0.01, "{}", rms(&pass[1000..]));

            // 12 kHz would alias to 4 kHz.
            let mut stop = Vec::new();
            Resampler::new(from, 16_000).process(&tone(12_000.0, from, from as usize), &mut stop);
            assert!(rms(&stop[1000..]) < 0.01, "{}", rms(&stop[1000..]));
        }
    }
}
