//! [`SdrAudio`]: the sound device, opened by us (see `sdr_sound::io`), with
//! the music, the microphone and the beat.

use godot::classes::FileAccess;
use godot::prelude::*;
use sdr_sound::io::{self, Handle, Music, Pairs, Preset, Settings};
use sdr_sound::player::{Keep, Player};
use sdr_sound::sequencer::Sequencer;
use sdr_sound::song::Loader;
use sdr_sound::synth::SynthKind;
use sdr_sound::track::{BeatMap, Track};
use std::sync::atomic::Ordering::Relaxed;
use std::sync::{Arc, Mutex};

/// The microphone with its reference, for a listener.  `None` while there is no
/// microphone.  It changes when the device is opened again.
pub(crate) type SharedPairs = Arc<Mutex<Option<Pairs>>>;

/// Plays a recording (or, without one, a MIDI file) and opens the
/// microphone, without Godot's audio.  Other than that it has the methods of
/// `SdrMusic`.
#[derive(GodotClass)]
#[class(base=Node, init)]
pub struct SdrAudio {
    /// Ogg, MP3, FLAC or WAV; and its beats, from beatmap.py.
    #[export]
    recording_path: GString,
    #[export]
    beat_map_path: GString,
    /// Exactly the tempo asked for on every beat, rather than the band's own
    /// small changes.
    #[export]
    steady: bool,
    /// Go round this many figures for ever; 0 plays to the end.
    #[export]
    repeat_figures: i32,
    /// Used when there is no `recording_path`.
    #[export]
    midi_path: GString,
    #[export]
    soundfont_path: GString,
    #[export]
    #[init(val = true)]
    microphone: bool,
    /// On Android: recognition, unprocessed or communication (which has the
    /// system's own echo canceller).
    #[export]
    #[init(val = "recognition".into())]
    preset: GString,
    /// The output buffer to start with, in the device's bursts.
    #[export]
    #[init(val = 2)]
    bursts: i32,
    handle: Option<Handle>,
    pairs: SharedPairs,
    track: Option<(GString, Arc<Track>, BeatMap)>,
    #[init(val = f64::NAN)]
    beat_when_stopped: f64,
    tempo: f64,
    playing: bool,
    reopened: i64,
    base: Base<Node>,
}

const RATE: u32 = 48_000;

fn read(p: &GString) -> io::Result<Vec<u8>> {
    // Through Godot, so that it can be inside an exported package.
    let bytes = FileAccess::get_file_as_bytes(p);
    if bytes.is_empty() {
        return Err(format!("could not read {p}").into());
    }
    Ok(bytes.to_vec())
}

#[godot_api]
impl INode for SdrAudio {
    fn process(&mut self, _delta: f64) {
        let lost = self.handle.as_ref().and_then(Handle::lost);
        if let Some(why) = lost {
            self.say(&format!("sound device lost: {why}; opening again"));
            self.reopened += 1;
            self.start();
        }
    }

    fn exit_tree(&mut self) {
        self.stop();
    }
}

impl SdrAudio {
    pub(crate) fn pairs(&self) -> SharedPairs {
        self.pairs.clone()
    }

    pub(crate) fn rate(&self) -> u32 {
        self.handle.as_ref().map_or(RATE, Handle::rate)
    }

    fn say(&mut self, text: &str) {
        self.base_mut().emit_signal("status", &[GString::from(text).to_variant()]);
    }

    fn music(&mut self, rate: u32) -> io::Result<Box<dyn Music>> {
        if self.recording_path.is_empty() {
            let song = Loader::Midly.load(&read(&self.midi_path)?).map_err(|e| e.to_string())?;
            let synth = SynthKind::from_name("tsf").unwrap();
            let synth = synth.create(&read(&self.soundfont_path)?, rate).map_err(|e| e.to_string())?;
            return Ok(Box::new(Sequencer::new(song, synth, rate)));
        }
        // Decoding takes a while: once is enough.
        if self.track.as_ref().is_none_or(|t| t.0 != self.recording_path || t.1.rate != rate) {
            let name = self.recording_path.to_string();
            let track = Track::decode(read(&self.recording_path)?, name.rsplit('.').next(), rate).map_err(|e| e.to_string())?;
            let map = String::from_utf8(read(&self.beat_map_path)?)?;
            let map = BeatMap::parse(&map).map_err(|e| e.to_string())?;
            self.track = Some((self.recording_path.clone(), Arc::new(track), map));
        }
        let (_, track, map) = self.track.as_ref().unwrap();
        let mut p = Player::new(track.clone(), map.clone(), if self.steady { Keep::Steady } else { Keep::Band });
        if self.repeat_figures > 0 {
            p.set_repeat(0.0, (self.repeat_figures as u32 * map.form) as f64);
        }
        if self.tempo > 0.0 {
            p.shared().set_bpm(self.tempo);
        }
        // From where it was, or the very beginning.
        if !self.beat_when_stopped.is_nan() {
            p.start_at_beat(self.beat_when_stopped);
        }
        Ok(Box::new(p))
    }

    fn try_start(&mut self) -> io::Result<String> {
        let settings = Settings {
            rate: RATE,
            mic: self.microphone,
            preset: Preset::from_name(&self.preset.to_string()).ok_or_else(|| format!("no preset {}", self.preset))?,
            bursts: self.bursts.max(1) as u32,
        };
        let (handle, pairs) = io::open(&settings, |rate| self.music(rate))?;
        if self.tempo > 0.0 {
            handle.shared().set_bpm(self.tempo);
        }
        handle.play(self.playing);
        let status = handle.status();
        self.handle = Some(handle);
        *self.pairs.lock().unwrap() = Some(pairs);
        Ok(status)
    }
}

#[godot_api]
impl SdrAudio {
    #[signal]
    fn status(text: GString);

    #[func]
    fn presets() -> PackedStringArray {
        Preset::ALL.iter().map(|p| GString::from(p.name())).collect()
    }

    /// Opens the device, or opens it again: with other settings, or a
    /// microphone that is allowed now.  A recording goes on where it was; MIDI
    /// starts again.
    #[func]
    fn start(&mut self) -> bool {
        self.stop();
        match self.try_start() {
            Ok(s) => {
                self.say(&format!("sound: {s}"));
                true
            }
            Err(e) => {
                godot_error!("SdrAudio: {e}");
                self.say(&format!("sound: error: {e}"));
                false
            }
        }
    }

    #[func]
    fn stop(&mut self) {
        if let Some(h) = self.handle.take() {
            self.beat_when_stopped = h.beat_now();
            self.tempo = h.shared().bpm();
        }
        *self.pairs.lock().unwrap() = None;
    }

    #[func]
    fn play(&mut self) {
        self.set_playing(true);
    }

    #[func]
    fn set_playing(&mut self, on: bool) {
        self.playing = on;
        if let Some(h) = &self.handle {
            h.play(on);
        }
    }

    #[func]
    fn is_playing(&self) -> bool {
        self.playing
    }

    #[func]
    fn set_tempo(&mut self, bpm: f64) {
        self.tempo = bpm;
        if let Some(h) = &self.handle {
            h.shared().set_bpm(bpm);
        }
    }

    #[func]
    fn get_tempo(&self) -> f64 {
        self.handle.as_ref().map_or(self.tempo, |h| h.shared().bpm())
    }

    /// Another song: from its start, at its own tempo.  An empty recording is
    /// the MIDI file.
    #[func]
    fn change_song(&mut self, recording: GString, beat_map: GString) {
        self.stop();
        self.recording_path = recording;
        self.beat_map_path = beat_map;
        self.beat_when_stopped = f64::NAN;
        self.tempo = 0.0;
        self.start();
    }

    /// Back to the start of the music.
    #[func]
    fn restart(&mut self) {
        if let Some(h) = &self.handle {
            h.shared().restart();
        }
    }

    /// The beat leaving the speaker now.  In a recording, 0 is the first beat of the
    /// first figure, and beats before that are negative.
    #[func]
    fn beat_now(&self) -> f64 {
        self.handle.as_ref().map_or(0.0, Handle::beat_now)
    }

    /// The beat rendered last, not heard yet.
    #[func]
    fn beat_mixed(&self) -> f64 {
        self.handle.as_ref().map_or(0.0, |h| h.shared().snapshot().beat)
    }

    /// Beats in a figure (64 for a singing call); 0 for MIDI.
    #[func]
    fn figure_beats(&self) -> i32 {
        self.track.as_ref().map_or(0, |t| t.2.form as i32)
    }

    #[func]
    fn stats(&self) -> VarDictionary {
        let mut d = VarDictionary::new();
        let Some(h) = &self.handle else { return d };
        let (s, music) = (h.stats(), h.shared());
        d.set("render_us_last", music.render_ns_last.load(Relaxed) as f64 / 1000.0);
        d.set("render_us_max", music.render_ns_max.load(Relaxed) as f64 / 1000.0);
        d.set("block_frames", music.last_block_frames.load(Relaxed) as i64);
        d.set("mix_rate", s.rate as f64);
        d.set("synth", if self.recording_path.is_empty() { "tsf" } else { "recording" });
        d.set("device", h.status().as_str());
        d.set("output_ms", s.output_ms);
        d.set("mic_ms", s.mic_ms);
        d.set("underruns", s.underruns as i64);
        d.set("slips", s.slips as i64);
        d.set("pairs_lost", s.pairs_lost as i64);
        d.set("buffer_frames", s.buffer_frames as i64);
        d.set("callback_ms_max", s.callback_ms_max);
        d.set("reopened", self.reopened);
        d
    }
}
