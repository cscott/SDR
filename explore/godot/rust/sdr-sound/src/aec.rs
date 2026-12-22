//! Echo cancellation: remove the game's own music from the microphone
//! signal, using the music we rendered as the reference.
//!
//! All cancellers take 10 ms frames at 16 kHz ([`FRAME`] samples), mono,
//! in -1..1.  The reference and microphone frames are passed in the order
//! they were captured; the canceller estimates the delay between them.
//!
//! Cancellers are not `Send` (the `aec3` pipeline is built on `Rc`):
//! create one on the thread that will use it.

pub mod kalman;

pub const RATE: u32 = 16_000;
pub const FRAME: usize = 160;

pub trait EchoCanceller {
    fn name(&self) -> &str;
    /// Feeds the next frame of reference (what the speakers played).
    fn render(&mut self, reference: &[f32]);
    /// Cancels echo from the next microphone frame, in place.
    fn capture(&mut self, mic: &mut [f32]);
    /// The canceller's current estimate of the echo delay, if it has one.
    fn delay_ms(&self) -> Option<f32> {
        None
    }
}

/// Every canceller this build has, by name.
pub fn names() -> Vec<&'static str> {
    let mut v = vec!["none", "kalman"];
    if cfg!(feature = "aec3") {
        v.extend(["aec3", "aec3-ns", "aec3-linear"]);
    }
    v
}

pub fn create(name: &str) -> Option<Box<dyn EchoCanceller>> {
    match name {
        "none" => Some(Box::new(Bypass)),
        "kalman" => Some(Box::new(kalman::Kalman::new(kalman::Tuning::from_env()))),
        #[cfg(feature = "aec3")]
        "aec3" | "aec3-ns" | "aec3-linear" => {
            let name = names().into_iter().find(|n| *n == name)?;
            Some(Box::new(webrtc::Aec3::new(name)))
        }
        _ => None,
    }
}

pub struct Bypass;

impl EchoCanceller for Bypass {
    fn name(&self) -> &str {
        "none"
    }
    fn render(&mut self, _reference: &[f32]) {}
    fn capture(&mut self, _mic: &mut [f32]) {}
}

#[cfg(feature = "aec3")]
mod webrtc {
    //! The `aec3` crate: a pure-Rust port of WebRTC's AEC3, in its
    //! "linear" pipeline (high-pass, AEC3, optionally noise suppression).
    //! No automatic gain control: it would fight the recognizer's own
    //! normalization.
    //!
    //! - `aec3`: AEC3's usual output, after its non-linear suppressor,
    //!   which mutes whatever still sounds like echo.
    //! - `aec3-ns`: that, then noise suppression.
    //! - `aec3-linear`: the adaptive filter's output, before the
    //!   suppressor.  More echo is left, but speech over the music is not
    //!   chopped up, which matters more to a recognizer than to a listener.
    use super::*;
    use aec3::nodes::audio::AudioFormat;
    use aec3::pipelines::linear::{self, LinearPipeline};

    pub struct Aec3 {
        pipeline: LinearPipeline,
        name: &'static str,
        linear: bool,
        out: Vec<f32>,
        delay_ms: Option<f32>,
    }

    impl Aec3 {
        pub fn new(name: &'static str) -> Aec3 {
            let blocks = std::env::var("SDR_AEC3_BLOCKS").ok().and_then(|b| b.parse().ok()).unwrap_or(13);
            let format = AudioFormat::ten_ms(RATE, 1);
            let linear = name == "aec3-linear";
            let pipeline = linear::builder(format, format)
                .enable_high_pass_filter(true)
                .enable_noise_suppression(name == "aec3-ns")
                .enable_gain_controller2(false)
                .export_linear_output(linear)
                .export_metrics(true)
                .aec3_config(config(blocks))
                .build()
                .expect("AEC3 pipeline");
            Aec3 {
                pipeline,
                name,
                linear,
                out: vec![0.0; FRAME],
                delay_ms: None,
            }
        }
    }

    fn config(blocks: usize) -> aec3::api::EchoCanceller3Config {
        let mut c = aec3::api::EchoCanceller3Config::default();
        c.filter.main.length_blocks = blocks;
        c.filter.main_initial.length_blocks = blocks.min(c.filter.main_initial.length_blocks);
        c
    }

    impl EchoCanceller for Aec3 {
        fn name(&self) -> &str {
            self.name
        }

        fn render(&mut self, reference: &[f32]) {
            let _ = self.pipeline.handle_render_frame(reference);
        }

        fn capture(&mut self, mic: &mut [f32]) {
            let ok = matches!(self.pipeline.process_capture_frame(mic, &mut self.out), Ok(true));
            if self.linear {
                while let Ok(Some(p)) = self.pipeline.try_pull_linear_output() {
                    let x = p.payload().samples();
                    if x.len() == mic.len() {
                        mic.copy_from_slice(x);
                    }
                }
            } else if ok {
                mic.copy_from_slice(&self.out);
            }
            while let Ok(Some(m)) = self.pipeline.try_pull_metrics() {
                self.delay_ms = Some(m.payload().delay_ms as f32);
            }
        }

        fn delay_ms(&self) -> Option<f32> {
            self.delay_ms
        }
    }
}
