//! A recording of what the echo canceller saw and did, for test and
//! training data from real devices.
//!
//! Three channels at [`aec::RATE`], 16-bit: what came out of the canceller
//! (what the recognizer heard), the microphone before it, and the music it
//! was given as the echo reference.  With the last two, any canceller can
//! be run on it again later.  Labels mark times in it: the calls we asked
//! for, and what was heard.
//!
//! [`Recording::write`] makes, for a base path `p`:
//!
//! - `p.wav`: the audio, channels cleaned, mic, reference;
//! - `p.txt`: the labels, as an Audacity label track (File > Import >
//!   Labels);
//! - `p.json`: the caller's metadata, the pipeline's, and the labels.

use crate::aec;
use std::path::{Path, PathBuf};

/// The most we keep: 30 minutes (about 170 MB).
const MAX_SECONDS: usize = 30 * 60;

#[derive(Default)]
pub struct Recording {
    /// Interleaved: cleaned, mic, reference.
    samples: Vec<i16>,
    labels: Vec<(f64, String)>,
    /// Frames lost to the cap.
    dropped: u64,
}

fn i16_of(x: f32) -> i16 {
    (x.clamp(-1.0, 1.0) * 32767.0).round() as i16
}

impl Recording {
    pub fn new() -> Recording {
        Recording::default()
    }

    pub fn seconds(&self) -> f64 {
        (self.samples.len() / 3) as f64 / aec::RATE as f64
    }

    /// One frame of each.
    pub fn push(&mut self, cleaned: &[f32], mic: &[f32], reference: &[f32]) {
        if self.samples.len() / 3 >= MAX_SECONDS * aec::RATE as usize {
            self.dropped += cleaned.len() as u64;
            return;
        }
        for i in 0..cleaned.len() {
            self.samples.extend([i16_of(cleaned[i]), i16_of(mic[i]), i16_of(reference[i])]);
        }
    }

    /// A label at the end of what has been recorded so far.
    pub fn label(&mut self, text: &str) {
        self.labels.push((self.seconds(), text.to_owned()));
    }

    pub fn labels(&self) -> &[(f64, String)] {
        &self.labels
    }

    /// Writes `base.wav`, `base.txt` and `base.json` and returns the
    /// `.wav`'s path.  `metadata` and `pipeline` are JSON objects to
    /// include.
    pub fn write(
        &self,
        base: &Path,
        metadata: serde_json::Value,
        pipeline: serde_json::Value,
    ) -> std::io::Result<PathBuf> {
        if let Some(dir) = base.parent() {
            std::fs::create_dir_all(dir)?;
        }
        let with = |ext: &str| {
            let mut p = base.as_os_str().to_owned();
            p.push(ext);
            PathBuf::from(p)
        };
        let wav = with(".wav");
        let spec = hound::WavSpec {
            channels: 3,
            sample_rate: aec::RATE,
            bits_per_sample: 16,
            sample_format: hound::SampleFormat::Int,
        };
        let mut w = hound::WavWriter::create(&wav, spec).map_err(std::io::Error::other)?;
        for &s in &self.samples {
            w.write_sample(s).map_err(std::io::Error::other)?;
        }
        w.finalize().map_err(std::io::Error::other)?;

        let mut txt = String::new();
        for (t, l) in &self.labels {
            txt += &format!("{t:.3}\t{t:.3}\t{}\n", l.replace(['\t', '\n'], " "));
        }
        std::fs::write(with(".txt"), txt)?;

        let json = serde_json::json!({
            "metadata": metadata,
            "pipeline": pipeline,
            "audio": {
                "file": wav.file_name().map(|f| f.to_string_lossy()),
                "rate": aec::RATE,
                "channels": ["cleaned", "mic", "reference"],
                "seconds": self.seconds(),
                "dropped_seconds": self.dropped as f64 / aec::RATE as f64,
            },
            "labels": self.labels.iter().map(|(t, l)| serde_json::json!({"t": t, "label": l})).collect::<Vec<_>>(),
        });
        std::fs::write(with(".json"), serde_json::to_string_pretty(&json).unwrap())?;
        Ok(wav)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn writes_three_channels_and_labels() {
        let dir = std::env::temp_dir().join(format!("sdr-recording-{}", std::process::id()));
        let mut r = Recording::new();
        let f = aec::FRAME;
        r.push(&vec![0.5; f], &vec![-0.5; f], &vec![0.0; f]);
        r.label("prompt: heads square thru four");
        r.push(&vec![0.5; f], &vec![-0.5; f], &vec![1.0; f]);
        let wav = r
            .write(&dir.join("take"), serde_json::json!({"setup": "test"}), serde_json::json!({}))
            .unwrap();
        let mut rd = hound::WavReader::open(&wav).unwrap();
        assert_eq!(rd.spec().channels, 3);
        let s: Vec<i16> = rd.samples::<i16>().map(|s| s.unwrap()).collect();
        assert_eq!(s.len(), 6 * f);
        assert_eq!(&s[..3], &[16384, -16384, 0]);
        assert_eq!(s[s.len() - 1], 32767);
        let txt = std::fs::read_to_string(dir.join("take.txt")).unwrap();
        assert_eq!(txt, "0.010\t0.010\tprompt: heads square thru four\n");
        let json: serde_json::Value =
            serde_json::from_str(&std::fs::read_to_string(dir.join("take.json")).unwrap()).unwrap();
        assert_eq!(json["metadata"]["setup"], "test");
        assert_eq!(json["audio"]["seconds"], 0.02);
        std::fs::remove_dir_all(dir).unwrap();
    }
}
