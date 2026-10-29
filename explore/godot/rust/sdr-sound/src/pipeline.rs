//! Microphone in, calls out: resampling, echo cancellation against the
//! music we played, the recognizer, and the grammar.
//!
//! The grammar also decides when a call is over.  A recognizer left to
//! itself waits for half a second or more of silence; but once the words so
//! far are a call that nothing can extend ("heads square thru four"), there
//! is nothing to wait for.  If they are a call that something *could*
//! extend ("heads square thru"), we wait a little ([`Config::hold_ms`]).

use crate::aec::{self, EchoCanceller};
use crate::asr::{Hypothesis, Recognizer, Update};
use crate::grammar::{Dfa, Status};
use crate::recording::Recording;
use crate::resample::Resampler;
use std::collections::VecDeque;
use std::time::Instant;

#[derive(Clone, Debug)]
pub struct Config {
    pub mic_rate: u32,
    pub reference_rate: u32,
    /// Echo canceller name; see [`aec::names`].
    pub aec: String,
    /// End the utterance as soon as the grammar says it is complete.
    pub early_commit: bool,
    /// How long a call that could still go on must stay unchanged before
    /// we end the utterance anyway.  0 waits for the recognizer.
    pub hold_ms: u32,
    /// Audio per recognizer call, in 10 ms frames.
    pub asr_frames: usize,
    /// A call whose least confident word is below this is not taken (when
    /// the recognizer gives word confidences: Vosk in `fst` mode).
    pub min_word_confidence: f32,
}

impl Default for Config {
    fn default() -> Config {
        Config {
            mic_rate: 16_000,
            reference_rate: 16_000,
            aec: "aec3".into(),
            early_commit: true,
            hold_ms: 300,
            asr_frames: 3,
            min_word_confidence: 0.6,
        }
    }
}

#[derive(Clone, Debug, PartialEq)]
pub enum Event {
    Partial {
        text: String,
        /// Seconds of microphone audio processed when it was produced.
        at: f64,
    },
    Final {
        alternatives: Vec<Hypothesis>,
        /// The first alternative that is a call in the grammar, if its
        /// words are confident enough.
        call: Option<String>,
        /// The lowest word confidence of that alternative (or the first),
        /// if the recognizer gives them.
        confidence: Option<f32>,
        at: f64,
        /// Ended by the grammar rather than by the recognizer.
        early: bool,
    },
}

#[derive(Clone, Debug, Default)]
pub struct Stats {
    pub frames: u64,
    pub aec_ns: u64,
    pub asr_ns: u64,
    pub asr_ns_max: u64,
    pub aec_delay_ms: Option<f32>,
}

pub struct Listener {
    config: Config,
    mic_rs: Option<Resampler>,
    ref_rs: Option<Resampler>,
    mic: VecDeque<f32>,
    reference: VecDeque<f32>,
    aec: Box<dyn EchoCanceller>,
    rec: Box<dyn Recognizer>,
    dfa: Option<Dfa>,
    chunk: Vec<f32>,
    scratch: Vec<f32>,
    frame: Vec<f32>,
    samples: u64,
    extendable_since: Option<(String, u64)>,
    pub stats: Stats,
    /// If set, every cleaned frame is appended here (for listening, and
    /// for measuring the canceller).
    pub record: Option<Vec<f32>>,
    /// If set, every frame of the microphone, the reference and the
    /// cleaned audio goes here, and every result is labelled in it.
    pub recording: Option<Recording>,
    /// The reference and microphone frames, kept for `recording`.
    frame_in: Vec<f32>,
}

impl Listener {
    pub fn new(config: Config, rec: Box<dyn Recognizer>, dfa: Option<Dfa>) -> Result<Listener, String> {
        let aec = aec::create(&config.aec).ok_or_else(|| format!("no echo canceller {:?}", config.aec))?;
        let rs = |rate| (rate != aec::RATE).then(|| Resampler::new(rate, aec::RATE));
        Ok(Listener {
            mic_rs: rs(config.mic_rate),
            ref_rs: rs(config.reference_rate),
            mic: VecDeque::new(),
            reference: VecDeque::new(),
            aec,
            rec,
            dfa,
            chunk: Vec::new(),
            scratch: Vec::new(),
            frame: vec![0.0; aec::FRAME],
            samples: 0,
            extendable_since: None,
            stats: Stats::default(),
            record: None,
            recording: None,
            frame_in: Vec::new(),
            config,
        })
    }

    pub fn recognizer_name(&self) -> String {
        self.rec.name()
    }

    pub fn aec_name(&self) -> &str {
        self.aec.name()
    }

    fn now(&self) -> f64 {
        self.samples as f64 / aec::RATE as f64
    }

    /// What the speakers played (mono, at `reference_rate`).
    pub fn push_reference(&mut self, audio: &[f32]) {
        match &mut self.ref_rs {
            Some(rs) => {
                self.scratch.clear();
                rs.process(audio, &mut self.scratch);
                self.reference.extend(&self.scratch);
            }
            None => self.reference.extend(audio),
        }
        // Don't let it grow without bound when the microphone stops.
        let cap = aec::RATE as usize * 2;
        if self.reference.len() > cap {
            self.reference.drain(..self.reference.len() - cap);
        }
    }

    /// What the microphone heard (mono, at `mic_rate`).
    pub fn push_mic(&mut self, audio: &[f32]) -> Vec<Event> {
        match &mut self.mic_rs {
            Some(rs) => {
                self.scratch.clear();
                rs.process(audio, &mut self.scratch);
                self.mic.extend(&self.scratch);
            }
            None => self.mic.extend(audio),
        }
        let mut events = Vec::new();
        while self.mic.len() >= aec::FRAME {
            self.process_frame(&mut events);
        }
        events
    }

    fn process_frame(&mut self, events: &mut Vec<Event>) {
        // One frame of reference per frame of microphone, so the two keep
        // whatever offset they started with; the canceller finds it.
        for (i, x) in self.frame.iter_mut().enumerate() {
            *x = if self.reference.len() >= aec::FRAME - i {
                self.reference.pop_front().unwrap()
            } else {
                0.0
            };
        }
        let t = Instant::now();
        self.aec.render(&self.frame);
        if self.recording.is_some() {
            self.frame_in.clear();
            self.frame_in.extend_from_slice(&self.frame);
        }
        for x in self.frame.iter_mut() {
            *x = self.mic.pop_front().unwrap();
        }
        if self.recording.is_some() {
            self.frame_in.extend_from_slice(&self.frame);
        }
        self.aec.capture(&mut self.frame);
        if let Some(r) = &mut self.recording {
            let (reference, mic) = self.frame_in.split_at(aec::FRAME);
            r.push(&self.frame, mic, reference);
        }
        self.stats.aec_ns += t.elapsed().as_nanos() as u64;
        self.stats.aec_delay_ms = self.aec.delay_ms();
        self.stats.frames += 1;
        self.samples += aec::FRAME as u64;
        if let Some(r) = &mut self.record {
            r.extend_from_slice(&self.frame);
        }

        self.chunk.extend_from_slice(&self.frame);
        if self.chunk.len() < self.config.asr_frames * aec::FRAME {
            return;
        }
        let t = Instant::now();
        let update = self.rec.accept(&self.chunk);
        self.chunk.clear();
        let update = match update {
            Update::Partial(text) => {
                events.push(Event::Partial {
                    text: text.clone(),
                    at: self.now(),
                });
                self.grammar_endpoint(Some(&text))
            }
            Update::None => self.grammar_endpoint(None),
            f @ Update::Final(_) => f,
        };
        if let Update::Final(alternatives) = update {
            let early = self.extendable_since.take().is_some_and(|e| e.0.is_empty());
            self.final_event(alternatives, early, events);
        }
        let ns = t.elapsed().as_nanos() as u64;
        self.stats.asr_ns += ns;
        self.stats.asr_ns_max = self.stats.asr_ns_max.max(ns);
    }

    /// Ends the utterance early if the grammar says it is over.  `partial`
    /// is the new partial result, if it changed.
    fn grammar_endpoint(&mut self, partial: Option<&str>) -> Update {
        let Some(dfa) = &self.dfa else {
            return Update::None;
        };
        if !self.config.early_commit {
            return Update::None;
        }
        if let Some(text) = partial {
            let words: Vec<&str> = text.split_whitespace().collect();
            match dfa.status(&words) {
                Status::Complete => {
                    // Mark it early with an empty text.
                    self.extendable_since = Some((String::new(), self.samples));
                    return self.rec.finish();
                }
                Status::Extendable if self.config.hold_ms > 0 => {
                    self.extendable_since = Some((text.to_owned(), self.samples));
                }
                _ => self.extendable_since = None,
            }
            return Update::None;
        }
        if let Some((text, since)) = &self.extendable_since {
            let held = (self.samples - since) * 1000 / aec::RATE as u64;
            if !text.is_empty() && held >= self.config.hold_ms as u64 {
                self.extendable_since = Some((String::new(), *since));
                return self.rec.finish();
            }
        }
        Update::None
    }

    fn final_event(&mut self, alternatives: Vec<Hypothesis>, early: bool, events: &mut Vec<Event>) {
        let found = self.dfa.as_ref().and_then(|dfa| {
            alternatives
                .iter()
                .find(|h| dfa.accepts(&h.text.split_whitespace().collect::<Vec<_>>()))
        });
        let confidence = found.or(alternatives.first()).and_then(Hypothesis::word_confidence);
        let sure = confidence.is_none_or(|c| c >= self.config.min_word_confidence);
        let call = found
            .filter(|_| sure)
            .map(|h| h.text.split_whitespace().collect::<Vec<_>>().join(" "));
        if let Some(r) = &mut self.recording
            && let Some(best) = alternatives.first()
        {
            let mut notes: Vec<String> = Vec::new();
            if early {
                notes.push("early".into());
            }
            if let Some(c) = confidence {
                notes.push(format!("{c:.2}"));
            }
            if found.is_some() && !sure {
                notes.push("unsure".into());
            }
            let notes = if notes.is_empty() { String::new() } else { format!(" ({})", notes.join(", ")) };
            r.label(&format!("heard: {}{notes}", best.text));
        }
        // An utterance of silence or `[unk]`.
        if alternatives.is_empty() || alternatives.iter().all(|h| h.text == "[unk]") && call.is_none() {
            if !alternatives.is_empty() {
                events.push(Event::Final {
                    alternatives,
                    call: None,
                    confidence,
                    at: self.now(),
                    early,
                });
            }
            return;
        }
        events.push(Event::Final {
            alternatives,
            call,
            confidence,
            at: self.now(),
            early,
        });
    }

    /// Ends the current utterance (at the end of a test recording).
    pub fn finish(&mut self) -> Vec<Event> {
        let mut events = Vec::new();
        if !self.chunk.is_empty() {
            let chunk = std::mem::take(&mut self.chunk);
            let _ = self.rec.accept(&chunk);
        }
        if let Update::Final(alternatives) = self.rec.finish() {
            self.final_event(alternatives, false, &mut events);
        }
        events
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::grammar::Grammar;

    /// Plays back a script of updates, one per call.
    struct Scripted(VecDeque<Update>, u32);

    impl Recognizer for Scripted {
        fn name(&self) -> String {
            "scripted".into()
        }
        fn accept(&mut self, _audio: &[f32]) -> Update {
            self.0.pop_front().unwrap_or(Update::None)
        }
        fn finish(&mut self) -> Update {
            self.1 += 1;
            Update::Final(vec![Hypothesis {
                text: "heads square thru four".into(),
                confidence: 1.0,
                ..Default::default()
            }])
        }
    }

    fn listener(script: Vec<Update>) -> Listener {
        let g = Grammar::parse("<call> = heads square thru [four] | sides pass thru ;").unwrap();
        let config = Config {
            aec: "none".into(),
            asr_frames: 1,
            hold_ms: 50,
            ..Config::default()
        };
        Listener::new(config, Box::new(Scripted(script.into(), 0)), Some(g.dfa().unwrap())).unwrap()
    }

    fn finals(events: &[Event]) -> Vec<(Option<String>, bool, f64)> {
        events
            .iter()
            .filter_map(|e| match e {
                Event::Final { call, early, at, .. } => Some((call.clone(), *early, *at)),
                _ => None,
            })
            .collect()
    }

    #[test]
    fn a_complete_call_ends_the_utterance_at_once() {
        let mut l = listener(vec![
            Update::Partial("heads".into()),
            Update::Partial("heads square thru four".into()),
        ]);
        let ev = l.push_mic(&vec![0.0; 160 * 5]);
        assert_eq!(finals(&ev), [(Some("heads square thru four".into()), true, 0.02)]);
    }

    #[test]
    fn an_extendable_call_waits_for_the_hold_time() {
        let mut l = listener(vec![Update::Partial("heads square thru".into())]);
        let ev = l.push_mic(&vec![0.0; 160 * 10]);
        // Partial at 10 ms, then 50 ms with no change.
        assert_eq!(finals(&ev), [(Some("heads square thru four".into()), true, 0.06)]);
    }

    #[test]
    fn the_recognizers_own_final_is_passed_on() {
        let mut l = listener(vec![
            Update::Partial("sides".into()),
            Update::Final(vec![Hypothesis {
                text: "sides pass thru".into(),
                confidence: 0.9,
                ..Default::default()
            }]),
        ]);
        let ev = l.push_mic(&vec![0.0; 160 * 3]);
        assert_eq!(finals(&ev), [(Some("sides pass thru".into()), false, 0.02)]);
    }

    #[test]
    fn a_call_with_an_unsure_word_is_not_taken() {
        let word = |text: &str, conf| crate::asr::Word {
            text: text.into(),
            conf: Some(conf),
            ..Default::default()
        };
        let heard = |conf| {
            Update::Final(vec![Hypothesis {
                text: "sides pass thru".into(),
                words: vec![word("sides", 0.9), word("pass", conf), word("thru", 1.0)],
                ..Default::default()
            }])
        };
        let mut l = listener(vec![heard(0.4), heard(0.7)]);
        let ev = l.push_mic(&vec![0.0; 160 * 2]);
        let got: Vec<(Option<String>, Option<f32>)> = ev
            .iter()
            .filter_map(|e| match e {
                Event::Final { call, confidence, .. } => Some((call.clone(), *confidence)),
                _ => None,
            })
            .collect();
        assert_eq!(got, [(None, Some(0.4)), (Some("sides pass thru".into()), Some(0.7))]);
    }

    #[test]
    fn a_recognizer_may_answer_finish_later() {
        let g = Grammar::parse("<call> = heads square thru [four] | sides pass thru ;").unwrap();
        let config = Config {
            aec: "none".into(),
            asr_frames: 1,
            ..Config::default()
        };
        let (bridge, port) = crate::asr::bridge::new("bridge".into());
        let mut l = Listener::new(config, Box::new(bridge), Some(g.dfa().unwrap())).unwrap();
        port.partial("sides pass thru");
        assert_eq!(finals(&l.push_mic(&vec![0.0; 160])), []);
        let asked: Vec<bool> = port
            .take_requests()
            .iter()
            .map(|r| matches!(r, crate::asr::bridge::Request::Finish))
            .collect();
        assert_eq!(asked, [false, true]);
        port.result(r#"{"text": "sides pass thru"}"#);
        let ev = l.push_mic(&vec![0.0; 160]);
        assert_eq!(finals(&ev), [(Some("sides pass thru".into()), true, 0.02)]);
    }

    #[test]
    fn a_recording_keeps_mic_reference_and_results() {
        let mut l = listener(vec![Update::Partial("heads square thru four".into())]);
        l.recording = Some(Recording::new());
        l.push_reference(&vec![0.25; 320]);
        l.push_mic(&vec![0.5; 320]);
        let r = l.recording.take().unwrap();
        assert_eq!(r.seconds(), 0.02);
        assert_eq!(r.labels(), [(0.01, "heard: heads square thru four (early)".to_owned())]);
        let dir = std::env::temp_dir().join(format!("sdr-pipeline-rec-{}", std::process::id()));
        let wav = r.write(&dir.join("t"), serde_json::json!({}), serde_json::json!({})).unwrap();
        let s: Vec<i16> = hound::WavReader::open(wav).unwrap().samples::<i16>().map(|s| s.unwrap()).collect();
        // Cleaned (no canceller: the mic), mic, reference.
        assert_eq!(&s[..3], &[16384, 16384, 8192]);
        std::fs::remove_dir_all(dir).unwrap();
    }
}
