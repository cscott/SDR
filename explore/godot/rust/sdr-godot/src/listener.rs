//! [`SdrListener`]: microphone in, calls out.
//!
//! The work is done by an [`Engine`]: echo cancelling, the recognizer and
//! the grammar.  Natively it runs on a thread of its own with Vosk; on the
//! web, where the build has no threads, it runs inside `_process`, and its
//! recognizer is a bridge to vosk-browser (see `web.rs`).

use crate::{global_path, SdrMusic};
use godot::classes::{AudioEffectCapture, AudioServer, FileAccess, INode, Node};
use godot::prelude::*;
use sdr_sound::asr::{GrammarMode, Recognizer};
use sdr_sound::grammar::Grammar;
use sdr_sound::pipeline::{self, Event, Listener};
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, Sender};
use std::time::{Duration, Instant};

enum ToEngine {
    Mic(Vec<f32>, Instant),
    /// Recognize a 16-bit WAV file, as fast as possible, with no echo.
    Wav(PathBuf),
}

enum FromEngine {
    Status(String),
    Event(Event, f64),
    Stats(pipeline::Stats),
}

/// What it takes to make an engine.
struct EngineConfig {
    grammar: String,
    #[cfg_attr(target_family = "wasm", allow(dead_code))]
    mode: GrammarMode,
    pipeline: pipeline::Config,
    reference: Option<rtrb::Consumer<f32>>,
    recognizer: RecognizerConfig,
}

enum RecognizerConfig {
    #[cfg(not(target_family = "wasm"))]
    Vosk {
        library: Option<PathBuf>,
        model: PathBuf,
        cache: PathBuf,
    },
    #[cfg_attr(not(target_family = "wasm"), allow(dead_code))]
    Bridge(sdr_sound::asr::bridge::Bridge),
}

type MakeRecognizer = Box<dyn FnMut() -> Result<Box<dyn Recognizer>, String>>;

struct Engine {
    listener: Listener,
    reference: Option<rtrb::Consumer<f32>>,
    scratch: Vec<f32>,
    /// For files; `None` where a second recognizer can't be made.
    make: Option<MakeRecognizer>,
    mic_config: pipeline::Config,
    dfa: sdr_sound::grammar::Dfa,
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
        let engine = Engine {
            listener,
            reference: c.reference,
            scratch: Vec::new(),
            make,
            mic_config: c.pipeline,
            dfa,
            last_stats: Instant::now(),
        };
        Ok((engine, status))
    }

    fn step(&mut self, msg: ToEngine, out: &mut Vec<FromEngine>) -> Result<(), String> {
        match msg {
            ToEngine::Mic(audio, captured) => {
                if let Some(r) = &mut self.reference {
                    self.scratch.clear();
                    if let Ok(chunk) = r.read_chunk(r.slots()) {
                        let (a, b) = chunk.as_slices();
                        self.scratch.extend_from_slice(a);
                        self.scratch.extend_from_slice(b);
                        chunk.commit_all();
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
        }
        if self.last_stats.elapsed() > Duration::from_millis(500) {
            self.last_stats = Instant::now();
            out.push(FromEngine::Stats(self.listener.stats.clone()));
        }
        Ok(())
    }
}

/// Where the engine runs.
enum Runner {
    #[cfg_attr(target_family = "wasm", allow(dead_code))]
    Thread {
        tx: Sender<ToEngine>,
        rx: Receiver<FromEngine>,
    },
    #[cfg_attr(not(target_family = "wasm"), allow(dead_code))]
    Inline(Box<Engine>),
}

#[cfg_attr(target_family = "wasm", allow(dead_code))]
fn spawn(config: EngineConfig) -> Runner {
    let (to_tx, to_rx) = mpsc::channel();
    let (tx, rx) = mpsc::channel();
    std::thread::Builder::new()
        .name("sdr-listener".into())
        .spawn(move || {
            let run = || -> Result<(), String> {
                let _ = tx.send(FromEngine::Status("loading".into()));
                let (mut engine, status) = Engine::new(config)?;
                let _ = tx.send(FromEngine::Status(status));
                let mut out = Vec::new();
                loop {
                    match to_rx.recv_timeout(Duration::from_millis(100)) {
                        Ok(m) => engine.step(m, &mut out)?,
                        Err(mpsc::RecvTimeoutError::Timeout) => continue,
                        Err(mpsc::RecvTimeoutError::Disconnected) => return Ok(()),
                    }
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
    Runner::Thread { tx: to_tx, rx }
}

#[derive(GodotClass)]
#[class(base=Node, init)]
pub struct SdrListener {
    /// Music to cancel from the microphone, if any.
    #[export]
    music: Option<Gd<SdrMusic>>,
    /// The bus whose first effect is an AudioEffectCapture.
    #[export]
    #[init(val = "Mic".into())]
    capture_bus: GString,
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
    runner: Option<Runner>,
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
        let mic = self.capture();
        let mut out = Vec::new();
        match self.runner.as_mut().unwrap() {
            Runner::Thread { tx, rx } => {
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

    /// An utterance is over.  `call` is empty if it was not a call;
    /// `text` is the recognizer's best guess either way.  `lag_ms` is how
    /// long after its last audio was captured the result came; `early` is
    /// true when the grammar ended the utterance.
    #[signal]
    fn heard(call: GString, text: GString, alternatives: PackedStringArray, lag_ms: f64, early: bool);

    #[signal]
    fn status(text: GString);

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

    /// Stops listening.  The music's echo reference goes with the engine,
    /// so after this the music must be restarted for echo cancellation.
    #[func]
    fn stop(&mut self) {
        self.runner = None;
        #[cfg(target_family = "wasm")]
        {
            self.web = None;
        }
    }

    /// Recognizes a WAV file (16-bit), without echo cancellation; results
    /// arrive as `heard` signals like the microphone's.  Not on the web.
    #[func]
    fn recognize_file(&mut self, path: GString) {
        let path = global_path(&path);
        let mut out = Vec::new();
        match &mut self.runner {
            Some(Runner::Thread { tx, .. }) => {
                let _ = tx.send(ToEngine::Wav(path));
            }
            Some(Runner::Inline(engine)) => {
                if let Err(e) = engine.step(ToEngine::Wav(path), &mut out) {
                    out.push(FromEngine::Status(format!("error: {e}")));
                }
            }
            None => {}
        }
        for m in out {
            self.deliver(m);
        }
    }

    #[func]
    fn stats(&self) -> VarDictionary {
        self.stats.clone()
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
        let rate = AudioServer::singleton().get_mix_rate() as u32;
        let (reference, reference_rate) = match self.music.as_ref().and_then(|m| m.bind().take_reference()) {
            Some((c, r)) => (Some(c), r as u32),
            None => (None, rate),
        };
        let pipeline = pipeline::Config {
            mic_rate: rate,
            reference_rate,
            aec: self.echo_canceller.to_string(),
            early_commit: self.early_commit,
            hold_ms: self.hold_ms.max(0) as u32,
            ..pipeline::Config::default()
        };

        #[cfg(not(target_family = "wasm"))]
        {
            let user = godot::classes::Os::singleton().get_user_data_dir().to_string();
            let recognizer = RecognizerConfig::Vosk {
                library: (!self.vosk_library.is_empty()).then(|| global_path(&self.vosk_library)),
                model: global_path(&self.model_path),
                cache: PathBuf::from(user).join("vosk-cache"),
            };
            let config = EngineConfig {
                grammar,
                mode,
                pipeline,
                reference,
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

    /// The microphone audio captured since last time, mono.
    fn capture(&self) -> Option<ToEngine> {
        let audio = AudioServer::singleton();
        let bus = audio.get_bus_index(&StringName::from(&self.capture_bus));
        let capture = (bus >= 0)
            .then(|| audio.get_bus_effect(bus, 0))
            .flatten()
            .and_then(|e| e.try_cast::<AudioEffectCapture>().ok())?;
        let n = capture.get_frames_available();
        if n == 0 {
            return None;
        }
        let buf = capture.get_buffer(n);
        let mono = buf.as_slice().iter().map(|v| 0.5 * (v.x + v.y)).collect();
        Some(ToEngine::Mic(mono, Instant::now()))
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
                    early,
                    ..
                },
                lag,
            ) => {
                let text = alternatives.first().map_or("", |h| h.text.as_str());
                let alts: PackedStringArray = alternatives
                    .iter()
                    .map(|h| GString::from(format!("{} ({:.2})", h.text, h.confidence).as_str()))
                    .collect();
                let args = [
                    GString::from(call.as_deref().unwrap_or("")).to_variant(),
                    GString::from(text).to_variant(),
                    alts.to_variant(),
                    lag.to_variant(),
                    early.to_variant(),
                ];
                self.base_mut().emit_signal("heard", &args);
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
