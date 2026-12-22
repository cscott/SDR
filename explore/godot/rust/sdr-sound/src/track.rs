//! Recorded music, and where its beats fall.
//!
//! A [`BeatMap`] is made ahead of time, by `../../music/beatmap.py`.  Beats
//! are counted from the first beat of the first figure, which is 0; a pickup
//! or an introduction before it has negative beats.

use crate::resample::Resampler;
use std::path::Path;
use symphonia::core::audio::SampleBuffer;
use symphonia::core::codecs::DecoderOptions;
use symphonia::core::errors::Error;
use symphonia::core::formats::FormatOptions;
use symphonia::core::io::MediaSourceStream;
use symphonia::core::meta::MetadataOptions;
use symphonia::core::probe::Hint;

type R<T> = Result<T, Box<dyn std::error::Error>>;

/// Interleaved stereo, decoded whole: 10 MB a minute.
pub struct Track {
    pub rate: u32,
    pub samples: Vec<i16>,
}

impl Track {
    pub fn frames(&self) -> i64 {
        self.samples.len() as i64 / 2
    }

    pub fn at(&self, frame: i64) -> [f32; 2] {
        if frame < 0 || frame >= self.frames() {
            return [0.0; 2];
        }
        let i = 2 * frame as usize;
        [self.samples[i] as f32 / 32768.0, self.samples[i + 1] as f32 / 32768.0]
    }

    /// An Ogg Vorbis, MP3, FLAC or WAV file, at `rate`.
    pub fn load(path: &Path, rate: u32) -> R<Track> {
        Track::decode(std::fs::read(path)?, path.extension().and_then(|e| e.to_str()), rate)
    }

    /// The same, from memory.  `extension` is a hint.
    pub fn decode(file: Vec<u8>, extension: Option<&str>, rate: u32) -> R<Track> {
        let mut hint = Hint::new();
        if let Some(e) = extension {
            hint.with_extension(e);
        }
        let source = MediaSourceStream::new(Box::new(std::io::Cursor::new(file)), Default::default());
        let gapless = FormatOptions { enable_gapless: true, ..Default::default() };
        let mut format = symphonia::default::get_probe()
            .format(&hint, source, &gapless, &MetadataOptions::default())?
            .format;
        let track = format.default_track().ok_or("no audio in the file")?;
        let id = track.id;
        let mut decoder = symphonia::default::get_codecs().make(&track.codec_params, &DecoderOptions::default())?;
        let mut from = 0;
        let mut sides: [Vec<f32>; 2] = Default::default();
        loop {
            let packet = match format.next_packet() {
                Ok(p) => p,
                Err(Error::IoError(e)) if e.kind() == std::io::ErrorKind::UnexpectedEof => break,
                Err(e) => return Err(e.into()),
            };
            if packet.track_id() != id {
                continue;
            }
            let audio = match decoder.decode(&packet) {
                Ok(a) => a,
                Err(Error::DecodeError(_)) => continue, // skip a bad packet
                Err(e) => return Err(e.into()),
            };
            let spec = *audio.spec();
            from = spec.rate;
            let mut buf = SampleBuffer::<f32>::new(audio.capacity() as u64, spec);
            buf.copy_interleaved_ref(audio);
            let n = spec.channels.count();
            for f in buf.samples().chunks_exact(n) {
                sides[0].push(f[0]);
                sides[1].push(f[if n > 1 { 1 } else { 0 }]);
            }
        }
        if sides[0].is_empty() {
            return Err("no audio in the file".into());
        }
        if from != rate {
            for s in &mut sides {
                let mut out = Vec::new();
                Resampler::new(from, rate).process(s, &mut out);
                *s = out;
            }
        }
        let i16 = |x: f32| (x * 32767.0).round().clamp(-32768.0, 32767.0) as i16;
        let samples = sides[0].iter().zip(&sides[1]).flat_map(|(l, r)| [i16(*l), i16(*r)]).collect();
        Ok(Track { rate, samples })
    }
}

#[derive(Clone, Debug)]
pub struct BeatMap {
    /// When each beat falls, in seconds.
    pub times: Vec<f64>,
    /// The index in `times` of beat 0.
    pub first: usize,
    /// Beats in a figure (64 for a singing call), and how many there are.
    pub form: u32,
    pub figures: u32,
}

impl BeatMap {
    pub fn load(path: &Path) -> R<BeatMap> {
        BeatMap::parse(&std::fs::read_to_string(path)?)
    }

    pub fn parse(json: &str) -> R<BeatMap> {
        let v: serde_json::Value = serde_json::from_str(json)?;
        let int = |k: &str| v[k].as_u64().ok_or(format!("no {k} in the beat map"));
        let map = BeatMap {
            times: v["beats"].as_array().ok_or("no beats in the beat map")?.iter().filter_map(|b| b.as_f64()).collect(),
            first: int("first")? as usize,
            form: int("form")? as u32,
            figures: int("figures")? as u32,
        };
        if map.times.len() < 2 || map.times.windows(2).any(|w| w[1] <= w[0]) {
            return Err("the beat map's beats don't go forwards".into());
        }
        Ok(map)
    }

    /// Mean tempo of the figures, in beats a minute.
    pub fn bpm(&self) -> f64 {
        let (a, b) = (self.first, (self.first + (self.form * self.figures) as usize).min(self.times.len() - 1));
        60.0 * (b - a) as f64 / (self.times[b] - self.times[a])
    }

    fn piece(&self, i: isize) -> (usize, f64) {
        let i = i.clamp(0, self.times.len() as isize - 2) as usize;
        (i, self.times[i + 1] - self.times[i])
    }

    /// Straight lines between beats, carried on past both ends.
    pub fn time_of(&self, beat: f64) -> f64 {
        let x = beat + self.first as f64;
        let (i, len) = self.piece(x.floor() as isize);
        self.times[i] + (x - i as f64) * len
    }

    pub fn beat_at(&self, time: f64) -> f64 {
        let (i, len) = self.piece(self.times.partition_point(|t| *t <= time) as isize - 1);
        i as f64 + (time - self.times[i]) / len - self.first as f64
    }
}
