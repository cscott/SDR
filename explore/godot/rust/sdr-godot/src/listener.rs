//! [`SdrListener`]: microphone in, calls out.
//!
//! The work is done by an [`Engine`]: echo cancelling, the recognizer and
//! the grammar.  Natively it runs on a thread of its own with Vosk; on the
//! web, where the build has no threads, it runs inside `_process`, and its
//! recognizer is a bridge to vosk-browser (see `web.rs`).

use crate::{global_path, Reference, SdrMusic};
use godot::classes::{AudioServer, FileAccess, INode, Node};
use godot::global::Error;
use godot::prelude::*;
use sdr_sound::asr::{Deaf, GrammarMode, Recognizer};
use sdr_sound::grammar::Grammar;
use sdr_sound::pipeline::{self, Event, Listener};
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, Sender};
use std::time::{Duration, Instant};

enum ToEngine {
    Mic(Vec<f32>, Instant),
    /// Recognize a 16-bit WAV file, as fast as possible, with no echo.
    Wav(PathBuf),
    RecordStart,
    /// A label at the current point of the recording.
    Label(String),
    /// Ends the recording and writes it (see `sdr_sound::recording`) with
    /// this base path and metadata (JSON).
    RecordStop(PathBuf, String),
}

enum FromEngine {
    Status(String),
    Event(Event, f64),
    Stats(pipeline::Stats),
    /// The recording's `.wav`, written.
    Recorded(PathBuf),
}

/// What it takes to make an engine.
struct EngineConfig {
    grammar: String,
    #[cfg_attr(target_family = "wasm", allow(dead_code))]
    mode: GrammarMode,
    pipeline: pipeline::Config,
    reference: Option<Reference>,
    #[cfg(not(target_family = "wasm"))]
    pairs: Option<crate::audio::SharedPairs>,
    recognizer: RecognizerConfig,
}

enum RecognizerConfig {
    #[cfg(not(target_family = "wasm"))]
    Vosk {
        library: Option<PathBuf>,
        model: PathBuf,
        cache: PathBuf,
    },
    #[cfg_attr(target_family = "wasm", allow(dead_code))]
    Deaf,
    #[cfg_attr(not(target_family = "wasm"), allow(dead_code))]
    Bridge(sdr_sound::asr::bridge::Bridge),
}

type MakeRecognizer = Box<dyn FnMut() -> Result<Box<dyn Recognizer>, String>>;

struct Engine {
    listener: Listener,
    reference: Option<Reference>,
    #[cfg(not(target_family = "wasm"))]
    pairs: Option<crate::audio::SharedPairs>,
    /// When it was made; what the microphone heard before is dropped.
    ready: Instant,
    scratch: Vec<f32>,
    /// For files; `None` where a second recognizer can't be made.
    make: Option<MakeRecognizer>,
    mic_config: pipeline::Config,
    dfa: sdr_sound::grammar::Dfa,
    /// For a recording's metadata.
    grammar_mode: &'static str,
    last_stats: Instant,
}

impl Engine {
    /// Also returns a status line.
    fn new(c: EngineConfig) -> Result<(Engine, String), String> {
        let t = Instant::now();
        let grammar = Grammar::parse(&c.grammar).map_err(|e| e.to_string())?;
        let phrases = grammar.phrases().map_err(|e| e.to_string())?;
        let dfa = grammar.dfa().map_err(|e| e.to_string())?;
        let (rec, make): (Box<dyn Recognizer>, Option<MakeRecognizer>) = match c.recognizer {
            #[cfg(not(target_family = "wasm"))]
            RecognizerConfig::Vosk { library, model, cache } => {
                use sdr_sound::asr::vosk::{Factory, Vosk};
                let vosk = Vosk::load(library.as_deref()).map_err(|e| e.to_string())?;
                let factory = Factory::new(vosk, &model, &cache);
                let rec = factory.create(c.mode, &dfa, &phrases).map_err(|e| e.to_string())?;
                let (mode, dfa, phrases) = (c.mode, dfa.clone(), phrases.clone());
                let make: MakeRecognizer = Box::new(move || {
                    Ok(Box::new(factory.create(mode, &dfa, &phrases).map_err(|e| e.to_string())?))
                });
                (Box::new(rec), Some(make))
            }
            RecognizerConfig::Deaf => (Box::new(Deaf), None),
            RecognizerConfig::Bridge(b) => (Box::new(b), None),
        };
        let listener = Listener::new(c.pipeline.clone(), rec, Some(dfa.clone()))?;
        let status = format!(
            "listening: {} + {} ({} phrases, ready in {:.1} s)",
            listener.recognizer_name(),
            listener.aec_name(),
            phrases.len(),
            t.elapsed().as_secs_f64()
        );
        // What the music played while the model loaded.
        if let Some(r) = &c.reference {
            let r = &mut *r.lock().unwrap();
            if let Ok(chunk) = r.read_chunk(r.slots()) {
                chunk.commit_all();
            }
        }
        #[cfg(not(target_family = "wasm"))]
        if let Some(p) = &c.pairs
            && let Some(p) = &mut *p.lock().unwrap()
            && let Ok(chunk) = p.read_chunk(p.slots())
        {
            chunk.commit_all();
        }
        let engine = Engine {
            listener,
            reference: c.reference,
            #[cfg(not(target_family = "wasm"))]
            pairs: c.pairs,
            ready: Instant::now(),
            scratch: Vec::new(),
            make,
            mic_config: c.pipeline,
            dfa,
            grammar_mode: c.mode.name(),
            last_stats: Instant::now(),
        };
        Ok((engine, status))
    }

    /// What the microphone heard since the last time, with its reference, when both
    /// come from `SdrAudio`.
    #[cfg(not(target_family = "wasm"))]
    fn pump(&mut self, out: &mut Vec<FromEngine>) {
        let Some(pairs) = &self.pairs else { return };
        let (mut mic, mut reference) = (Vec::new(), std::mem::take(&mut self.scratch));
        reference.clear();
        if let Some(p) = &mut *pairs.lock().unwrap()
            && let Ok(chunk) = p.read_chunk(p.slots())
        {
            for [m, r] in chunk {
                mic.push(m);
                reference.push(r);
            }
        }
        let captured = Instant::now();
        self.listener.push_reference(&reference);
        self.scratch = reference;
        for e in self.listener.push_mic(&mic) {
            out.push(FromEngine::Event(e, captured.elapsed().as_secs_f64() * 1000.0));
        }
        self.tell_stats(out);
    }

    fn tell_stats(&mut self, out: &mut Vec<FromEngine>) {
        if self.last_stats.elapsed() > Duration::from_millis(500) {
            self.last_stats = Instant::now();
            out.push(FromEngine::Stats(self.listener.stats.clone()));
        }
    }

    fn step(&mut self, msg: ToEngine, out: &mut Vec<FromEngine>) -> Result<(), String> {
        match msg {
            ToEngine::Mic(audio, captured) => {
                if let Some(r) = &self.reference {
                    let r = &mut *r.lock().unwrap();
                    self.scratch.clear();
                    if let Ok(chunk) = r.read_chunk(r.slots()) {
                        let (a, b) = chunk.as_slices();
                        self.scratch.extend_from_slice(a);
                        self.scratch.extend_from_slice(b);
                        chunk.commit_all();
                    }
                    // Both streams start once the engine is ready: the
                    // pipeline keeps whatever offset they start with, and
                    // while the model loaded, the microphone queued here
                    // and the reference filled up (and stopped).
                    if captured < self.ready {
                        return Ok(());
                    }
                    self.listener.push_reference(&self.scratch);
                }
                for e in self.listener.push_mic(&audio) {
                    let lag = captured.elapsed().as_secs_f64() * 1000.0;
                    out.push(FromEngine::Event(e, lag));
                }
            }
            ToEngine::Wav(path) => {
                let make = self.make.as_mut().ok_or("this recognizer can't read files")?;
                let mut r = hound::WavReader::open(&path).map_err(|e| e.to_string())?;
                let spec = r.spec();
                let x: Vec<f32> = r
                    .samples::<i16>()
                    .step_by(spec.channels as usize)
                    .map(|s| s.unwrap_or(0) as f32 / 32768.0)
                    .collect();
                let config = pipeline::Config {
                    mic_rate: spec.sample_rate,
                    aec: "none".into(),
                    ..self.mic_config.clone()
                };
                let mut l = Listener::new(config, make()?, Some(self.dfa.clone()))?;
                let t = Instant::now();
                let mut events = l.push_mic(&x);
                events.extend(l.finish());
                let ms = t.elapsed().as_secs_f64() * 1000.0;
                out.extend(events.into_iter().map(|e| FromEngine::Event(e, ms)));
            }
            ToEngine::RecordStart => {
                self.listener.recording = Some(sdr_sound::recording::Recording::new());
            }
            ToEngine::Label(text) => {
                if let Some(r) = &mut self.listener.recording {
                    r.label(&text);
                }
            }
            ToEngine::RecordStop(base, metadata) => {
                let r = self.listener.recording.take().ok_or("not recording")?;
                let metadata = serde_json::from_str(&metadata).unwrap_or(serde_json::Value::String(metadata));
                let wav = r
                    .write(&base, metadata, self.pipeline_json())
                    .map_err(|e| format!("writing {}: {e}", base.display()))?;
                out.push(FromEngine::Recorded(wav));
            }
        }
        self.tell_stats(out);
        Ok(())
    }
}

impl Engine {
    fn has_pairs(&self) -> bool {
        #[cfg(not(target_family = "wasm"))]
        return self.pairs.is_some();
        #[cfg(target_family = "wasm")]
        false
    }

    fn pipeline_json(&self) -> serde_json::Value {
        let c = &self.mic_config;
        let s = &self.listener.stats;
        let secs = (s.frames as f64 / 100.0).max(1e-9);
        serde_json::json!({
            "recognizer": self.listener.recognizer_name(),
            "grammar_mode": self.grammar_mode,
            "echo_canceller": self.listener.aec_name(),
            "early_commit": c.early_commit,
            "hold_ms": c.hold_ms,
            "min_word_confidence": c.min_word_confidence,
            "mic_rate": c.mic_rate,
            "reference_rate": c.reference_rate,
            "aec_delay_ms": s.aec_delay_ms,
            "aec_load": s.aec_ns as f64 / 1e9 / secs,
            "asr_load": s.asr_ns as f64 / 1e9 / secs,
        })
    }
}

/// Where the engine runs.
enum Runner {
    #[cfg_attr(target_family = "wasm", allow(dead_code))]
    Thread {
        // Dropped in this order: the closed channel ends the thread, and
        // the join waits for it.
        tx: Sender<ToEngine>,
        rx: Receiver<FromEngine>,
        thread: Joined,
    },
    #[cfg_attr(not(target_family = "wasm"), allow(dead_code))]
    Inline(Box<Engine>),
}

/// A thread that is joined when dropped.  Godot unloads the extension
/// at exit, and a thread still running in it then crashes.
struct Joined(Option<std::thread::JoinHandle<()>>);

impl Drop for Joined {
    fn drop(&mut self) {
        if let Some(t) = self.0.take() {
            let _ = t.join();
        }
    }
}

#[cfg_attr(target_family = "wasm", allow(dead_code))]
fn spawn(config: EngineConfig) -> Runner {
    let (to_tx, to_rx) = mpsc::channel();
    let (tx, rx) = mpsc::channel();
    let thread = std::thread::Builder::new()
        .name("sdr-listener".into())
        .spawn(move || {
            let run = || -> Result<(), String> {
                let _ = tx.send(FromEngine::Status("loading".into()));
                let (mut engine, status) = Engine::new(config)?;
                let _ = tx.send(FromEngine::Status(status));
                let mut out = Vec::new();
                loop {
                    let wait = if engine.has_pairs() { 10 } else { 100 };
                    match to_rx.recv_timeout(Duration::from_millis(wait)) {
                        Ok(m) => engine.step(m, &mut out)?,
                        Err(mpsc::RecvTimeoutError::Timeout) => {}
                        Err(mpsc::RecvTimeoutError::Disconnected) => return Ok(()),
                    }
                    #[cfg(not(target_family = "wasm"))]
                    engine.pump(&mut out);
                    for m in out.drain(..) {
                        let _ = tx.send(m);
                    }
                }
            };
            if let Err(e) = run() {
                let _ = tx.send(FromEngine::Status(format!("error: {e}")));
            }
        })
        .expect("spawn listener thread");
    Runner::Thread {
        tx: to_tx,
        rx,
        thread: Joined(Some(thread)),
    }
}

#[derive(GodotClass)]
#[class(base=Node, init)]
pub struct SdrListener {
    /// Music to cancel from the microphone, if any.
    #[export]
    music: Option<Gd<SdrMusic>>,
    /// Or: take the microphone, and what to cancel from it, from here.
    #[cfg(not(target_family = "wasm"))]
    #[export]
    audio: Option<Gd<crate::audio::SdrAudio>>,
    /// Empty: look for libvosk on the library search path.
    #[export]
    vosk_library: GString,
    /// The model's directory; on the web, the URL of its `.tar.gz`
    /// (`fst` mode adds `-fst` before `.tar.gz`).
    #[export]
    model_path: GString,
    #[export]
    grammar_path: GString,
    /// open, phrases, bigram-cover or fst.
    #[export]
    #[init(val = "phrases".into())]
    grammar_mode: GString,
    /// none, aec3, aec3-ns or aec3-linear.
    #[export]
    #[init(val = "aec3-linear".into())]
    echo_canceller: GString,
    #[export]
    #[init(val = true)]
    early_commit: bool,
    #[export]
    #[init(val = 300)]
    hold_ms: i32,
    /// A call with a word less sure than this is not taken (`fst` mode).
    #[export]
    #[init(val = pipeline::Config::default().min_word_confidence)]
    min_confidence: f32,
    runner: Option<Runner>,
    recording: bool,
    /// The grammar's phrases, for `random_call`.
    phrases: Vec<String>,
    #[cfg(target_family = "wasm")]
    web: Option<crate::web::WebVosk>,
    stats: VarDictionary,
    base: Base<Node>,
}

#[godot_api]
impl INode for SdrListener {
    fn process(&mut self, _delta: f64) {
        if self.runner.is_none() {
            return;
        }
        #[cfg(not(target_family = "wasm"))]
        let mic = if self.audio.is_some() { None } else { self.capture() };
        #[cfg(target_family = "wasm")]
        let mic = self.capture();
        let mut out = Vec::new();
        match self.runner.as_mut().unwrap() {
            Runner::Thread { tx, rx, .. } => {
                if let Some(m) = mic {
                    let _ = tx.send(m);
                }
                out.extend(rx.try_iter());
            }
            Runner::Inline(engine) => {
                if let Some(m) = mic
                    && let Err(e) = engine.step(m, &mut out)
                {
                    out.push(FromEngine::Status(format!("error: {e}")));
                }
            }
        }
        #[cfg(target_family = "wasm")]
        if let Some(w) = &mut self.web {
            out.extend(w.pump().into_iter().map(FromEngine::Status));
        }
        for m in out {
            self.deliver(m);
        }
    }
}

#[godot_api]
impl SdrListener {
    /// Words heard so far in the utterance in progress.
    #[signal]
    fn partial(text: GString);

    /// An utterance is over.  `call` is empty if it was not a call, or a
    /// word in it was less sure than `min_confidence`; `text` is the
    /// recognizer's best guess either way.  `confidence` is its least sure
    /// word's, 0..1, or -1 if the recognizer gives none.  `lag_ms` is how
    /// long after its last audio was captured the result came; `early` is
    /// true when the grammar ended the utterance.
    #[signal]
    fn heard(
        call: GString,
        text: GString,
        confidence: f32,
        alternatives: PackedStringArray,
        lag_ms: f64,
        early: bool,
    );

    #[signal]
    fn status(text: GString);

    /// A recording was written: its `.wav`, with `.txt` and `.json` beside
    /// it.
    #[signal]
    fn recorded(wav_path: GString);

    #[func]
    fn grammar_modes() -> PackedStringArray {
        GrammarMode::ALL.iter().map(|m| GString::from(m.name())).collect()
    }

    #[func]
    fn echo_cancellers() -> PackedStringArray {
        sdr_sound::aec::names().into_iter().map(GString::from).collect()
    }

    /// Starts (or restarts) listening with the current settings.  Watch
    /// the `status` signal.
    #[func]
    fn start(&mut self) {
        self.stop();
        if let Err(e) = self.try_start() {
            self.deliver(FromEngine::Status(format!("error: {e}")));
        }
    }

    /// Stops listening.
    #[func]
    fn stop(&mut self) {
        // The thread finishes what it was sent (a recording to save, say)
        // before it ends, and what it says about it is still delivered.
        if let Some(Runner::Thread { tx, rx, thread }) = self.runner.take() {
            drop(tx);
            drop(thread);
            for m in rx.try_iter() {
                self.deliver(m);
            }
        }
        self.recording = false;
        #[cfg(target_family = "wasm")]
        {
            self.web = None;
        }
    }

    /// Recognizes a WAV file (16-bit), without echo cancellation; results
    /// arrive as `heard` signals like the microphone's.  Not on the web.
    #[func]
    fn recognize_file(&mut self, path: GString) {
        self.send(ToEngine::Wav(global_path(&path)));
    }

    #[func]
    fn stats(&self) -> VarDictionary {
        self.stats.clone()
    }

    /// Starts recording the microphone, the echo reference and the
    /// cleaned audio, from now.  Restarting the listener loses it.
    #[func]
    fn start_recording(&mut self) {
        self.recording = self.runner.is_some();
        self.send(ToEngine::RecordStart);
    }

    #[func]
    fn is_recording(&self) -> bool {
        self.recording
    }

    /// Marks this point of the recording ("prompt: ...", say).  What was
    /// heard is labelled already.
    #[func]
    fn label(&mut self, text: GString) {
        self.send(ToEngine::Label(text.to_string()));
    }

    /// Ends the recording and writes `base_path` + `.wav`, `.txt` and
    /// `.json`; `metadata_json` goes in the last.  Watch `recorded`.
    #[func]
    fn stop_recording(&mut self, base_path: GString, metadata_json: GString) {
        self.recording = false;
        self.send(ToEngine::RecordStop(global_path(&base_path), metadata_json.to_string()));
    }

    /// A call from the grammar, at random, to ask the speaker for.
    #[func]
    fn random_call(&mut self) -> GString {
        if self.phrases.is_empty() {
            let text = FileAccess::get_file_as_string(&self.grammar_path).to_string();
            match Grammar::parse(&text).map_err(|e| e.to_string()).and_then(|g| g.phrases().map_err(|e| e.to_string())) {
                Ok(p) => self.phrases = p.into_iter().map(|w| w.join(" ")).collect(),
                Err(e) => {
                    godot_error!("SdrListener: {e}");
                }
            }
        }
        if self.phrases.is_empty() {
            return GString::new();
        }
        let i = godot::global::randi() as usize % self.phrases.len();
        GString::from(self.phrases[i].as_str())
    }
}

impl SdrListener {
    fn try_start(&mut self) -> Result<(), String> {
        let mode = GrammarMode::from_name(&self.grammar_mode.to_string())
            .ok_or_else(|| format!("no grammar mode {}", self.grammar_mode))?;
        // Read here, through Godot, so that it can be inside an exported
        // package.
        let grammar = FileAccess::get_file_as_string(&self.grammar_path).to_string();
        if grammar.is_empty() {
            return Err(format!("could not read {}", self.grammar_path));
        }
        #[cfg(not(target_family = "wasm"))]
        let own = self.audio.as_ref().map(|a| (a.bind().pairs(), a.bind().rate()));
        #[cfg(target_family = "wasm")]
        let own: Option<((), u32)> = None;
        let (rate, reference, reference_rate) = match &own {
            Some((_, rate)) => (*rate, None, *rate),
            None => self.godots_microphone(),
        };
        let pipeline = pipeline::Config {
            mic_rate: rate,
            reference_rate,
            aec: self.echo_canceller.to_string(),
            early_commit: self.early_commit,
            hold_ms: self.hold_ms.max(0) as u32,
            min_word_confidence: self.min_confidence,
            ..pipeline::Config::default()
        };

        #[cfg(not(target_family = "wasm"))]
        {
            let user = godot::classes::Os::singleton().get_user_data_dir().to_string();
            let recognizer = if self.model_path.is_empty() {
                RecognizerConfig::Deaf
            } else {
                RecognizerConfig::Vosk {
                    library: (!self.vosk_library.is_empty()).then(|| global_path(&self.vosk_library)),
                    model: global_path(&self.model_path),
                    cache: PathBuf::from(user).join("vosk-cache"),
                }
            };
            let config = EngineConfig {
                grammar,
                mode,
                pipeline,
                reference,
                pairs: own.map(|o| o.0),
                recognizer,
            };
            self.runner = Some(spawn(config));
        }

        #[cfg(target_family = "wasm")]
        {
            let g = Grammar::parse(&grammar).map_err(|e| e.to_string())?;
            let phrases = g.phrases().map_err(|e| e.to_string())?;
            let list = mode.phrase_list(&g.dfa().map_err(|e| e.to_string())?, &phrases);
            let mut url = self.model_path.to_string();
            if mode == GrammarMode::Fst {
                url = url.replace(".tar.gz", "-fst.tar.gz");
            }
            let (bridge, port) = sdr_sound::asr::bridge::new(format!("vosk-browser-{}", mode.name()));
            self.web = Some(crate::web::WebVosk::start(port, &url, list.as_deref())?);
            let config = EngineConfig {
                grammar,
                mode,
                pipeline,
                reference,
                recognizer: RecognizerConfig::Bridge(bridge),
            };
            let (engine, status) = Engine::new(config)?;
            self.runner = Some(Runner::Inline(Box::new(engine)));
            self.deliver(FromEngine::Status(status));
        }
        Ok(())
    }

    /// Starts Godot's microphone; its rate, and the music's reference with its rate.
    fn godots_microphone(&self) -> (u32, Option<Reference>, u32) {
        // Read from the driver's input buffer, not through an
        // AudioStreamMicrophone on a bus: that one plays the input at the
        // output's pace, and pads it with silence when the input comes in
        // late (about 0.4 times a second on a Pixel 7, 8.7 ms each) and
        // then skips ahead when it is behind, so the delay from the
        // reference to the microphone keeps changing and the echo canceller
        // never settles.  Without the microphone (no permission yet, say)
        // the listener still starts; it hears nothing until there is one.
        let mut audio = AudioServer::singleton();
        let e = audio.set_input_device_active(true);
        if e != Error::OK {
            godot_warn!("SdrListener: no microphone yet: {e:?}");
        }
        let rate = audio.get_input_mix_rate() as u32;
        match self.music.as_ref().and_then(|m| m.bind().reference()) {
            Some((c, r)) => (rate, Some(c), r as u32),
            None => (rate, None, audio.get_mix_rate() as u32),
        }
    }

    /// The microphone audio captured since last time, mono.
    fn capture(&self) -> Option<ToEngine> {
        let audio = AudioServer::singleton();
        let n = audio.get_input_frames_available();
        if n <= 0 {
            return None;
        }
        let buf = audio.get_input_frames(n);
        let mono = buf.as_slice().iter().map(|v| 0.5 * (v.x + v.y)).collect();
        Some(ToEngine::Mic(mono, Instant::now()))
    }

    fn send(&mut self, m: ToEngine) {
        let mut out = Vec::new();
        match &mut self.runner {
            Some(Runner::Thread { tx, .. }) => {
                let _ = tx.send(m);
            }
            Some(Runner::Inline(engine)) => {
                if let Err(e) = engine.step(m, &mut out) {
                    out.push(FromEngine::Status(format!("error: {e}")));
                }
            }
            None => {}
        }
        for m in out {
            self.deliver(m);
        }
    }

    fn deliver(&mut self, m: FromEngine) {
        match m {
            FromEngine::Status(s) => {
                self.base_mut().emit_signal("status", &[GString::from(s.as_str()).to_variant()]);
            }
            FromEngine::Event(Event::Partial { text, .. }, _) => {
                self.base_mut().emit_signal("partial", &[GString::from(text.as_str()).to_variant()]);
            }
            FromEngine::Event(
                Event::Final {
                    alternatives,
                    call,
                    confidence,
                    early,
                    ..
                },
                lag,
            ) => {
                let text = alternatives.first().map_or("", |h| h.text.as_str());
                // Each word's confidence if there are any, else the whole's.
                let alts: PackedStringArray = alternatives
                    .iter()
                    .map(|h| {
                        let s = if h.word_confidence().is_some() {
                            let w: Vec<String> = h
                                .words
                                .iter()
                                .map(|w| format!("{}:{:.2}", w.text, w.conf.unwrap_or(f32::NAN)))
                                .collect();
                            w.join(" ")
                        } else {
                            format!("{} ({:.2})", h.text, h.confidence)
                        };
                        GString::from(s.as_str())
                    })
                    .collect();
                let args = [
                    GString::from(call.as_deref().unwrap_or("")).to_variant(),
                    GString::from(text).to_variant(),
                    confidence.unwrap_or(-1.0).to_variant(),
                    alts.to_variant(),
                    lag.to_variant(),
                    early.to_variant(),
                ];
                self.base_mut().emit_signal("heard", &args);
            }
            FromEngine::Recorded(wav) => {
                let path = GString::from(wav.to_string_lossy().as_ref());
                self.base_mut().emit_signal("recorded", &[path.to_variant()]);
            }
            FromEngine::Stats(s) => {
                let secs = s.frames as f64 / 100.0;
                let mut d = VarDictionary::new();
                d.set("audio_s", secs);
                d.set("aec_load", s.aec_ns as f64 / 1e9 / secs.max(1e-9));
                d.set("asr_load", s.asr_ns as f64 / 1e9 / secs.max(1e-9));
                d.set("asr_ms_max", s.asr_ns_max as f64 / 1e6);
                d.set("aec_delay_ms", s.aec_delay_ms.map_or(-1.0, |d| d as f64));
                self.stats = d;
            }
        }
    }
}
