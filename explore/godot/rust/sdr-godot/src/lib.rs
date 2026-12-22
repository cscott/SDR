//! Godot classes for the SDR proof of concept.
//!
//! - [`SdrMusic`]: an `AudioStream` that plays a MIDI file through a
//!   SoundFont synth at a tempo the game can change while it plays, and is
//!   the game's beat clock.
//! - [`audio::SdrAudio`]: a node that opens the sound device itself, plays a
//!   recording (or MIDI) on it and hears the microphone, on one clock.  Not on
//!   the web.
//! - [`listener::SdrListener`]: a node that listens to a capture bus,
//!   cancels the music's echo, and recognizes calls.

#[cfg(not(target_family = "wasm"))]
mod audio;
mod listener;
#[cfg(target_family = "wasm")]
mod web;

use godot::classes::native::AudioFrame;
use godot::classes::{
    AudioServer, AudioStream, AudioStreamPlayback, FileAccess, IAudioStream, IAudioStreamPlayback, ProjectSettings,
};
use godot::meta::conv::RawPtr;
use godot::prelude::*;
use sdr_sound::sequencer::{Sequencer, Shared};
use sdr_sound::song::Loader;
use sdr_sound::synth::SynthKind;
use std::path::PathBuf;
use std::sync::{Arc, Mutex};

struct SdrExtension;

#[gdextension]
unsafe impl ExtensionLibrary for SdrExtension {}

fn global_path(p: &GString) -> PathBuf {
    PathBuf::from(ProjectSettings::singleton().globalize_path(p).to_string())
}

/// The music as played.  Shared, not handed over, so that a listener
/// that restarts (for a new grammar, say) still has it; only one reads it
/// at a time.  The audio thread writes it without the lock.
pub(crate) type Reference = Arc<Mutex<rtrb::Consumer<f32>>>;

/// What a playing [`SdrMusic`] shares with the game.
#[derive(Default)]
struct MusicState {
    shared: Option<Arc<Shared>>,
    /// The music as played, for the echo canceller.
    reference: Option<Reference>,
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
            reference: Some(Arc::new(Mutex::new(consumer))),
            mix_rate: rate as f64,
            synth: seq.synth_name().into(),
            error: String::new(),
        };
        Ok(seq)
    }

    fn shared(&self) -> Option<Arc<Shared>> {
        self.state.lock().unwrap().shared.clone()
    }

    fn reference(&self) -> Option<(Reference, f64)> {
        let st = self.state.lock().unwrap();
        st.reference.clone().map(|c| (c, st.mix_rate))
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
            d.set("late_renders", s.late_renders.load(Relaxed) as i64);
            d.set("lag_ms", s.lag_ns.load(Relaxed) as f64 / 1e6);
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

