//! A linear echo canceller with a long tail and no delay estimator: a
//! partitioned-block frequency-domain Kalman filter (Enzner and Vary,
//! "Frequency-domain adaptive Kalman filter for acoustic echo control in
//! hands-free telephones", 2006, in its usual partitioned, diagonal form).
//!
//! It keeps, for each frequency and partition, how unsure it is of the
//! echo path, and weighs that against how much of the error is *not* echo.
//! So it learns fast at first, slows down once it knows the path, and nearly
//! stops while someone is talking, with nothing to detect any of these.
//! It wants the echo within its tail, after the reference, and at a
//! constant delay: what [`crate::io`] gives it.
//!
//! It adds no delay, and does nothing to what isn't linear echo: there is no
//! suppressor.

use super::{EchoCanceller, FRAME, RATE};
use rustfft::num_complex::Complex;
use rustfft::{Fft, FftPlanner};
use std::sync::Arc;

type C = Complex<f32>;
const N: usize = FRAME;
const M: usize = 2 * N;
const BINS: usize = N + 1;

#[derive(Clone, Debug)]
pub struct Tuning {
    /// How long after the reference echo can come.
    pub tail_ms: usize,
    /// How much of the echo path stays, from one 10 ms frame to the next.
    /// Less is quicker to follow a change, and learns more from noise.
    pub keep: f32,
    /// Smoothing of the estimate of what isn't echo.
    pub smooth: f32,
}

impl Default for Tuning {
    fn default() -> Tuning {
        Tuning { tail_ms: 250, keep: 0.998, smooth: 0.9 }
    }
}

impl Tuning {
    /// `SDR_KALMAN=tail_ms,keep,smooth`, for trying others.
    pub fn from_env() -> Tuning {
        let mut t = Tuning::default();
        if let Ok(v) = std::env::var("SDR_KALMAN") {
            let mut v = v.split(',');
            if let Some(x) = v.next().and_then(|x| x.parse().ok()) {
                t.tail_ms = x;
            }
            if let Some(x) = v.next().and_then(|x| x.parse().ok()) {
                t.keep = x;
            }
            if let Some(x) = v.next().and_then(|x| x.parse().ok()) {
                t.smooth = x;
            }
        }
        t
    }
}

pub struct Kalman {
    t: Tuning,
    parts: usize,
    fft: Arc<dyn Fft<f32>>,
    ifft: Arc<dyn Fft<f32>>,
    work: Vec<C>,
    /// The last frame of the reference, and the newest.
    x: Vec<f32>,
    /// Spectra of the reference, newest at `at` and older after it.
    xs: Vec<[C; BINS]>,
    at: usize,
    w: Vec<[C; BINS]>,
    /// How unsure each of `w` is.
    p: Vec<[f32; BINS]>,
    /// Power of what isn't echo.
    s: [f32; BINS],
    a: Vec<C>,
}

impl Kalman {
    pub fn new(t: Tuning) -> Kalman {
        let parts = (t.tail_ms * RATE as usize / 1000).div_ceil(N).max(1);
        let mut planner = FftPlanner::new();
        let (fft, ifft) = (planner.plan_fft_forward(M), planner.plan_fft_inverse(M));
        let work = fft.get_inplace_scratch_len().max(ifft.get_inplace_scratch_len());
        let zero = [C::default(); BINS];
        Kalman {
            t,
            parts,
            fft,
            ifft,
            work: vec![C::default(); work],
            x: vec![0.0; M],
            xs: vec![zero; parts],
            at: 0,
            w: vec![zero; parts],
            // Rooms fade: less is expected of the later partitions.
            p: (0..parts).map(|i| [0.5 * 0.85f32.powi(i as i32).max(0.01); BINS]).collect(),
            s: [1e-3; BINS],
            a: vec![C::default(); M],
        }
    }

    /// `a` is a half spectrum: makes it whole, and a signal.
    fn inverse(&mut self) {
        for k in 1..N {
            self.a[M - k] = self.a[k].conj();
        }
        self.a[0].im = 0.0;
        self.a[N].im = 0.0;
        self.ifft.process_with_scratch(&mut self.a, &mut self.work);
        for v in &mut self.a {
            *v /= M as f32;
        }
    }

    fn forward(&mut self) {
        self.fft.process_with_scratch(&mut self.a, &mut self.work);
    }
}

impl EchoCanceller for Kalman {
    fn name(&self) -> &str {
        "kalman"
    }

    fn render(&mut self, reference: &[f32]) {
        self.x.copy_within(N.., 0);
        self.x[N..].copy_from_slice(reference);
        for (a, x) in self.a.iter_mut().zip(&self.x) {
            *a = C::new(*x, 0.0);
        }
        self.forward();
        self.at = (self.at + self.parts - 1) % self.parts;
        self.xs[self.at].copy_from_slice(&self.a[..BINS]);
    }

    fn capture(&mut self, mic: &mut [f32]) {
        let parts = self.parts;
        // The echo, as far as we know, and what is left without it.
        self.a.fill(C::default());
        for i in 0..parts {
            let x = &self.xs[(self.at + i) % parts];
            for k in 0..BINS {
                self.a[k] += self.w[i][k] * x[k];
            }
        }
        self.inverse();
        for i in 0..N {
            mic[i] -= self.a[N + i].re;
        }
        self.a[..N].fill(C::default());
        for i in 0..N {
            self.a[N + i] = C::new(mic[i], 0.0);
        }
        self.forward();
        let mut e = [C::default(); BINS];
        e.copy_from_slice(&self.a[..BINS]);

        // The gain: how unsure we are of the echo over all that the error is.
        let mut g = [0.0; BINS];
        for i in 0..parts {
            let x = &self.xs[(self.at + i) % parts];
            for k in 0..BINS {
                g[k] += self.p[i][k] * x[k].norm_sqr();
            }
        }
        const HALF: f32 = N as f32 / M as f32;
        for k in 0..BINS {
            // The error holds both; what we expect of the echo is not the rest.
            self.s[k] = self.t.smooth * self.s[k] + (1.0 - self.t.smooth) * e[k].norm_sqr();
            g[k] = 1.0 / (HALF * g[k] + self.s[k] + 1e-6);
        }
        let (keep, keep2) = (self.t.keep, self.t.keep * self.t.keep);
        for i in 0..parts {
            let at = (self.at + i) % parts;
            self.a.fill(C::default());
            for k in 0..BINS {
                let x = self.xs[at][k];
                let gain = self.p[i][k] * g[k];
                self.a[k] = x.conj() * e[k] * gain;
                self.p[i][k] *= 1.0 - HALF * gain * x.norm_sqr();
            }
            // Only this partition's 10 ms.
            self.inverse();
            self.a[N..].fill(C::default());
            for v in &mut self.a[..N] {
                v.im = 0.0;
            }
            self.forward();
            for k in 0..BINS {
                let w = (self.w[i][k] + self.a[k]) * keep;
                self.w[i][k] = w;
                self.p[i][k] = keep2 * self.p[i][k] + (1.0 - keep2) * w.norm_sqr();
            }
        }
    }

    /// Where the strongest part of the echo path is, to 10 ms.
    fn delay_ms(&self) -> Option<f32> {
        let power = |w: &[C; BINS]| w.iter().map(|c| c.norm_sqr()).sum::<f32>();
        let best = (0..self.parts).max_by(|&a, &b| power(&self.w[a]).total_cmp(&power(&self.w[b])))?;
        (power(&self.w[best]) > 0.0).then_some(best as f32 * 10.0)
    }
}

#[cfg(test)]
mod test {
    use super::*;

    struct Noise(u32);
    impl Noise {
        fn next(&mut self) -> f32 {
            self.0 = self.0.wrapping_mul(1664525).wrapping_add(1013904223);
            (self.0 >> 8) as f32 / (1 << 23) as f32 - 1.0
        }
    }

    /// Echo removed in dB over the last second, and the worst that the near
    /// end was spoilt while it talked (its level over the error's, dB).
    fn run(seconds: usize, talk: bool) -> (f32, f32) {
        let mut rng = Noise(1);
        // A room: 6 ms to the microphone, then fading over 60 ms.
        let path: Vec<f32> = (0..2400)
            .map(|i| if i < 96 { 0.0 } else { 0.1 * rng.next() * (-(i as f32 - 96.0) / 320.0).exp() })
            .collect();
        let mut far = vec![0.0; path.len()];
        let mut last = 0.0;
        let total = seconds * 100;
        let mut kalman = Kalman::new(Tuning::default());
        let (mut echo2, mut left2, mut near2, mut spoilt2) = (0.0, 0.0, 0.0, 0.0);
        for f in 0..total {
            // Coloured, like music.
            let new: Vec<f32> = (0..N)
                .map(|_| {
                    last = 0.9 * last + 0.1 * rng.next();
                    last
                })
                .collect();
            far.extend(&new);
            let start = far.len() - N;
            let echo: Vec<f32> =
                (0..N).map(|i| path.iter().enumerate().map(|(j, p)| p * far[start + i - j]).sum()).collect();
            let talking = talk && f >= total / 2 && f % 100 < 60;
            let near: Vec<f32> = (0..N).map(|_| if talking { 0.05 * rng.next() } else { 1e-5 * rng.next() }).collect();
            let mut mic: Vec<f32> = echo.iter().zip(&near).map(|(a, b)| a + b).collect();
            kalman.render(&new);
            kalman.capture(&mut mic);
            for i in 0..N {
                let err = (mic[i] - near[i]).powi(2);
                if f >= total - 100 {
                    echo2 += echo[i].powi(2);
                    left2 += err;
                }
                if talking {
                    near2 += near[i].powi(2);
                    spoilt2 += err;
                }
            }
        }
        (10.0 * (echo2 / left2).log10(), 10.0 * (near2 / spoilt2).log10())
    }

    #[test]
    fn removes_echo() {
        let (erle, _) = run(8, false);
        assert!(erle > 25.0, "{erle:.1} dB");
    }

    #[test]
    fn talking_does_not_upset_it() {
        let (erle, near) = run(10, true);
        // (The talk is louder than the echo.)
        assert!(erle > 8.0, "{erle:.1} dB");
        assert!(near > 8.0, "{near:.1} dB");
    }
}
