//! Godot classes for the SDR proof of concept.
//!
//! - [`SdrMusic`]: an `AudioStream` that plays a MIDI file through a
//!   SoundFont synth at a tempo the game can change while it plays, and is
//!   the game's beat clock.
//! - [`SdrListener`]: a node that listens to a capture bus, cancels the
//!   music's echo, and recognizes calls, on a thread of its own.

use godot::classes::{
    AudioEffectCapture, AudioServer, AudioStream, AudioStreamPlayback, FileAccess, IAudioStream,
    IAudioStreamPlayback, INode, Node, Os, ProjectSettings,
};
use godot::classes::native::AudioFrame;
use godot::meta::conv::RawPtr;
use godot::prelude::*;
use sdr_sound::asr::GrammarMode;
use sdr_sound::grammar::Grammar;
use sdr_sound::pipeline::{self, Event, Listener};
use sdr_sound::sequencer::{Sequencer, Shared};
use sdr_sound::song::Loader;
use sdr_sound::synth::SynthKind;
use std::path::PathBuf;
use std::sync::mpsc::{self, Receiver, Sender};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

struct SdrExtension;

#[gdextension]
unsafe impl ExtensionLibrary for SdrExtension {}

fn global_path(p: &GString) -> PathBuf {
    PathBuf::from(ProjectSettings::singleton().globalize_path(p).to_string())
}

/// What a playing [`SdrMusic`] shares with the game.
#[derive(Default)]
struct MusicState {
    shared: Option<Arc<Shared>>,
    /// The music as played, for the echo canceller; taken by a listener.
    reference: Option<rtrb::Consumer<f32>>,
    mix_rate: f64,
    synth: String,
    error: String,
}

#[derive(GodotClass)]
#[class(base=AudioStream, init)]
pub struct SdrMusic {
    #[export]
    midi_path: GString,
    #[export]
    soundfont_path: GString,
    /// "tsf" or "rustysynth".
    #[export]
    #[init(val = "tsf".into())]
    synth: GString,
    /// "midly" or "tml".
    #[export]
    #[init(val = "midly".into())]
    loader: GString,
    /// The tempo to start at; 0 for the file's own.
    #[export]
    bpm: f64,
    state: Arc<Mutex<MusicState>>,
    base: Base<AudioStream>,
}

#[godot_api]
impl IAudioStream for SdrMusic {
    fn instantiate_playback(&self) -> Option<Gd<AudioStreamPlayback>> {
        match self.make_sequencer() {
            Ok(seq) => Some(
                Gd::from_init_fn(|base| SdrMusicPlayback {
                    seq,
                    playing: false,
                    base,
                })
                .upcast(),
            ),
            Err(e) => {
                godot_error!("SdrMusic: {e}");
                self.state.lock().unwrap().error = e;
                None
            }
        }
    }

    fn get_stream_name(&self) -> GString {
        self.midi_path.clone()
    }

    fn get_length(&self) -> f64 {
        0.0
    }
}

impl SdrMusic {
    fn make_sequencer(&self) -> Result<Sequencer, String> {
        let read = |p: &GString| -> Result<Vec<u8>, String> {
            let bytes = FileAccess::get_file_as_bytes(p);
            if bytes.is_empty() {
                return Err(format!("could not read {p}"));
            }
            Ok(bytes.to_vec())
        };
        let loader = Loader::from_name(&self.loader.to_string()).ok_or("loader is not midly or tml")?;
        let kind = SynthKind::from_name(&self.synth.to_string()).ok_or("synth is not tsf or rustysynth")?;
        let song = loader.load(&read(&self.midi_path)?).map_err(|e| e.to_string())?;
        let rate = AudioServer::singleton().get_mix_rate();
        let synth = kind.create(&read(&self.soundfont_path)?, rate as u32).map_err(|e| e.to_string())?;
        let mut seq = Sequencer::new(song, synth, rate as u32);
        if self.bpm > 0.0 {
            seq.shared().set_bpm(self.bpm);
        }
        let (producer, consumer) = rtrb::RingBuffer::new(rate as usize);
        seq.set_reference(producer);
        let mut st = self.state.lock().unwrap();
        *st = MusicState {
            shared: Some(seq.shared()),
            reference: Some(consumer),
            mix_rate: rate as f64,
            synth: seq.synth_name().into(),
            error: String::new(),
        };
        Ok(seq)
    }

    fn shared(&self) -> Option<Arc<Shared>> {
        self.state.lock().unwrap().shared.clone()
    }

    fn take_reference(&self) -> Option<(rtrb::Consumer<f32>, f64)> {
        let mut st = self.state.lock().unwrap();
        let rate = st.mix_rate;
        st.reference.take().map(|c| (c, rate))
    }
}

#[godot_api]
impl SdrMusic {
    #[func]
    fn set_tempo(&mut self, bpm: f64) {
        if let Some(s) = self.shared() {
            s.set_bpm(bpm);
        }
    }

    #[func]
    fn get_tempo(&self) -> f64 {
        self.shared().map_or(self.bpm, |s| s.bpm())
    }

    /// Back to the start of the song; the beat count goes on.
    #[func]
    fn restart(&mut self) {
        if let Some(s) = self.shared() {
            s.restart();
        }
    }

    /// The beat being heard now: the beat of the last block mixed,
    /// moved on by the time since that mix, less the output latency.
    #[func]
    fn beat_now(&self) -> f64 {
        let Some(s) = self.shared() else { return 0.0 };
        let snap = s.snapshot();
        let audio = AudioServer::singleton();
        let rate = self.state.lock().unwrap().mix_rate;
        let dt = audio.get_time_since_last_mix() - audio.get_output_latency();
        snap.beat_at(snap.frame as f64 + dt * rate)
    }

    /// The beat of the block mixed last, unadjusted.
    #[func]
    fn beat_mixed(&self) -> f64 {
        self.shared().map_or(0.0, |s| s.snapshot().beat)
    }

    #[func]
    fn stats(&self) -> VarDictionary {
        let mut d = VarDictionary::new();
        let st = self.state.lock().unwrap();
        if let Some(s) = &st.shared {
            use std::sync::atomic::Ordering::Relaxed;
            d.set("render_us_last", s.render_ns_last.load(Relaxed) as f64 / 1000.0);
            d.set("render_us_max", s.render_ns_max.load(Relaxed) as f64 / 1000.0);
            d.set("renders", s.renders.load(Relaxed) as i64);
            d.set("block_frames", s.last_block_frames.load(Relaxed) as i64);
        }
        d.set("mix_rate", st.mix_rate);
        d.set("synth", st.synth.as_str());
        d.set("error", st.error.as_str());
        d
    }
}

#[derive(GodotClass)]
#[class(base=AudioStreamPlayback, no_init)]
pub struct SdrMusicPlayback {
    seq: Sequencer,
    playing: bool,
    base: Base<AudioStreamPlayback>,
}

#[godot_api]
impl IAudioStreamPlayback for SdrMusicPlayback {
    fn start(&mut self, _from_pos: f64) {
        self.playing = true;
    }

    fn stop(&mut self) {
        self.playing = false;
    }

    fn is_playing(&self) -> bool {
        self.playing
    }

    fn get_playback_position(&self) -> f64 {
        0.0
    }

    /// On the audio thread.
    unsafe fn mix_rawptr(&mut self, buffer: RawPtr<*mut AudioFrame>, _rate_scale: f32, frames: i32) -> i32 {
        // AudioFrame is two f32s, so the buffer is interleaved stereo.
        let out = unsafe { std::slice::from_raw_parts_mut(buffer.ptr() as *mut f32, 2 * frames as usize) };
        self.seq.render(out);
        frames
    }
}

enum ToWorker {
    Mic(Vec<f32>, Instant),
    /// Recognize a 16-bit WAV file, as fast as possible, with no echo.
    Wav(PathBuf),
}

enum FromWorker {
    Status(String),
    Event(Event, f64),
    Stats(pipeline::Stats, f64),
}

struct Worker {
    tx: Sender<ToWorker>,
    rx: Receiver<FromWorker>,
}

struct WorkerConfig {
    vosk_library: Option<PathBuf>,
    model: PathBuf,
    grammar: PathBuf,
    cache: PathBuf,
    mode: GrammarMode,
    pipeline: pipeline::Config,
    reference: Option<rtrb::Consumer<f32>>,
}

fn run_worker(mut c: WorkerConfig, rx: Receiver<ToWorker>, tx: Sender<FromWorker>) -> Result<(), String> {
    use sdr_sound::asr::vosk::{Factory, Vosk};
    let status = |s: String| {
        let _ = tx.send(FromWorker::Status(s));
    };
    status("loading".into());
    let t = Instant::now();
    let grammar = Grammar::load(&c.grammar).map_err(|e| e.to_string())?;
    let phrases = grammar.phrases().map_err(|e| e.to_string())?;
    let dfa = grammar.dfa().map_err(|e| e.to_string())?;
    let vosk = Vosk::load(c.vosk_library.as_deref()).map_err(|e| e.to_string())?;
    let factory = Factory::new(vosk, &c.model, &c.cache);
    let rec = factory.create(c.mode, &dfa, &phrases).map_err(|e| e.to_string())?;
    let mut listener = Listener::new(c.pipeline.clone(), Box::new(rec), Some(dfa))?;
    status(format!(
        "listening: {} + {} ({} phrases, ready in {:.1} s)",
        listener.recognizer_name(),
        listener.aec_name(),
        phrases.len(),
        t.elapsed().as_secs_f64()
    ));
    let mut last_stats = Instant::now();
    let mut reference = Vec::new();
    loop {
        let msg = match rx.recv_timeout(Duration::from_millis(100)) {
            Ok(m) => m,
            Err(mpsc::RecvTimeoutError::Timeout) => continue,
            Err(mpsc::RecvTimeoutError::Disconnected) => return Ok(()),
        };
        match msg {
            ToWorker::Mic(audio, captured) => {
                if let Some(r) = &mut c.reference {
                    reference.clear();
                    if let Ok(chunk) = r.read_chunk(r.slots()) {
                        let (a, b) = chunk.as_slices();
                        reference.extend_from_slice(a);
                        reference.extend_from_slice(b);
                        chunk.commit_all();
                    }
                    listener.push_reference(&reference);
                }
                for e in listener.push_mic(&audio) {
                    let lag = captured.elapsed().as_secs_f64() * 1000.0;
                    let _ = tx.send(FromWorker::Event(e, lag));
                }
            }
            ToWorker::Wav(path) => {
                let mut r = hound::WavReader::open(&path).map_err(|e| e.to_string())?;
                let spec = r.spec();
                let x: Vec<f32> = r
                    .samples::<i16>()
                    .step_by(spec.channels as usize)
                    .map(|s| s.unwrap_or(0) as f32 / 32768.0)
                    .collect();
                let mut l = Listener::new(
                    pipeline::Config {
                        mic_rate: spec.sample_rate,
                        aec: "none".into(),
                        ..c.pipeline.clone()
                    },
                    Box::new(factory.create(c.mode, &grammar.dfa().unwrap(), &phrases).map_err(|e| e.to_string())?),
                    Some(grammar.dfa().unwrap()),
                )?;
                let t = Instant::now();
                let mut events = l.push_mic(&x);
                events.extend(l.finish());
                let ms = t.elapsed().as_secs_f64() * 1000.0;
                for e in events {
                    let _ = tx.send(FromWorker::Event(e, ms));
                }
            }
        }
        if last_stats.elapsed() > Duration::from_millis(500) {
            last_stats = Instant::now();
            let _ = tx.send(FromWorker::Stats(listener.stats.clone(), reference.len() as f64));
        }
    }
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
    worker: Option<Worker>,
    stats: VarDictionary,
    base: Base<Node>,
}

#[godot_api]
impl INode for SdrListener {
    fn process(&mut self, _delta: f64) {
        let Some(w) = &self.worker else { return };
        let audio = AudioServer::singleton();
        let bus = audio.get_bus_index(&StringName::from(&self.capture_bus));
        if let Some(capture) = (bus >= 0)
            .then(|| audio.get_bus_effect(bus, 0))
            .flatten()
            .and_then(|e| e.try_cast::<AudioEffectCapture>().ok())
        {
            let n = capture.get_frames_available();
            if n > 0 {
                let buf = capture.get_buffer(n);
                let mono: Vec<f32> = buf.as_slice().iter().map(|v| 0.5 * (v.x + v.y)).collect();
                let _ = w.tx.send(ToWorker::Mic(mono, Instant::now()));
            }
        }
        let msgs: Vec<FromWorker> = w.rx.try_iter().collect();
        for m in msgs {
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

    /// Starts (or restarts) listening with the current settings.  Loading
    /// happens on the worker; watch the `status` signal.
    #[func]
    fn start(&mut self) {
        self.stop();
        let Some(mode) = GrammarMode::from_name(&self.grammar_mode.to_string()) else {
            self.deliver(FromWorker::Status(format!("error: no grammar mode {}", self.grammar_mode)));
            return;
        };
        let rate = AudioServer::singleton().get_mix_rate() as u32;
        let (reference, reference_rate) = match self.music.as_ref().and_then(|m| m.bind().take_reference()) {
            Some((c, r)) => (Some(c), r as u32),
            None => (None, rate),
        };
        let user = Os::singleton().get_user_data_dir().to_string();
        let config = WorkerConfig {
            vosk_library: (!self.vosk_library.is_empty()).then(|| global_path(&self.vosk_library)),
            model: global_path(&self.model_path),
            grammar: global_path(&self.grammar_path),
            cache: PathBuf::from(user).join("vosk-cache"),
            mode,
            pipeline: pipeline::Config {
                mic_rate: rate,
                reference_rate,
                aec: self.echo_canceller.to_string(),
                early_commit: self.early_commit,
                hold_ms: self.hold_ms.max(0) as u32,
                ..pipeline::Config::default()
            },
            reference,
        };
        let (to_tx, to_rx) = mpsc::channel();
        let (from_tx, from_rx) = mpsc::channel();
        std::thread::Builder::new()
            .name("sdr-listener".into())
            .spawn(move || {
                let tx = from_tx.clone();
                if let Err(e) = run_worker(config, to_rx, from_tx) {
                    let _ = tx.send(FromWorker::Status(format!("error: {e}")));
                }
            })
            .expect("spawn listener thread");
        self.worker = Some(Worker {
            tx: to_tx,
            rx: from_rx,
        });
    }

    /// Stops listening.  The music's echo reference goes with the worker,
    /// so after this the music must be restarted for echo cancellation.
    #[func]
    fn stop(&mut self) {
        self.worker = None;
    }

    /// Recognizes a WAV file (16-bit), without echo cancellation; results
    /// arrive as `heard` signals like the microphone's.
    #[func]
    fn recognize_file(&mut self, path: GString) {
        if let Some(w) = &self.worker {
            let _ = w.tx.send(ToWorker::Wav(global_path(&path)));
        }
    }

    #[func]
    fn stats(&self) -> VarDictionary {
        self.stats.clone()
    }

    fn deliver(&mut self, m: FromWorker) {
        match m {
            FromWorker::Status(s) => {
                self.base_mut().emit_signal("status", &[GString::from(s.as_str()).to_variant()]);
            }
            FromWorker::Event(Event::Partial { text, .. }, _) => {
                self.base_mut().emit_signal("partial", &[GString::from(text.as_str()).to_variant()]);
            }
            FromWorker::Event(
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
            FromWorker::Stats(s, reference) => {
                let secs = s.frames as f64 / 100.0;
                let mut d = VarDictionary::new();
                d.set("audio_s", secs);
                d.set("aec_load", s.aec_ns as f64 / 1e9 / secs.max(1e-9));
                d.set("asr_load", s.asr_ns as f64 / 1e9 / secs.max(1e-9));
                d.set("asr_ms_max", s.asr_ns_max as f64 / 1e6);
                d.set("aec_delay_ms", s.aec_delay_ms.map_or(-1.0, |d| d as f64));
                d.set("reference_samples", reference);
                self.stats = d;
            }
        }
    }
}
