//! SoundFont synthesizers behind one trait, so they can be swapped and
//! compared.  The sequencer ([`crate::sequencer`]) owns the timing; a synth
//! only turns channel messages into samples.
//!
//! - [`TsfSynth`]: TinySoundFont (C, single header, MIT).
//! - [`RustySynth`]: rustysynth (pure Rust port of MeltySynth, MIT); has
//!   reverb and chorus.

use crate::song::{LoadError, MidiMsg};
use std::ffi::c_void;

pub trait Synth: Send {
    fn name(&self) -> &'static str;
    fn handle(&mut self, msg: MidiMsg);
    /// Fills `out` (interleaved stereo) with the next `out.len() / 2`
    /// frames.  Must not allocate: it runs on the audio thread.
    fn render(&mut self, out: &mut [f32]);
    /// Silences everything at once (on seek or stop).
    fn all_sounds_off(&mut self);
}

/// Which synth to use.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum SynthKind {
    Tsf,
    Rusty,
}

impl SynthKind {
    pub fn from_name(name: &str) -> Option<SynthKind> {
        match name {
            "tsf" => Some(SynthKind::Tsf),
            "rustysynth" => Some(SynthKind::Rusty),
            _ => None,
        }
    }

    pub fn create(self, sf2: &[u8], sample_rate: u32) -> Result<Box<dyn Synth>, LoadError> {
        Ok(match self {
            SynthKind::Tsf => Box::new(TsfSynth::new(sf2, sample_rate)?),
            SynthKind::Rusty => Box::new(RustySynth::new(sf2, sample_rate)?),
        })
    }
}

unsafe extern "C" {
    fn tsf_load_memory(buffer: *const u8, size: i32) -> *mut c_void;
    fn tsf_close(f: *mut c_void);
    fn tsf_set_output(f: *mut c_void, mode: i32, samplerate: i32, gain_db: f32);
    fn tsf_set_max_voices(f: *mut c_void, max_voices: i32) -> i32;
    fn tsf_render_float(f: *mut c_void, buffer: *mut f32, samples: i32, mixing: i32);
    fn tsf_note_off_all(f: *mut c_void);
    fn tsf_channel_set_presetnumber(f: *mut c_void, ch: i32, preset: i32, drums: i32) -> i32;
    fn tsf_channel_set_bank(f: *mut c_void, ch: i32, bank: i32) -> i32;
    fn tsf_channel_note_on(f: *mut c_void, ch: i32, key: i32, vel: f32) -> i32;
    fn tsf_channel_note_off(f: *mut c_void, ch: i32, key: i32);
    fn tsf_channel_sounds_off_all(f: *mut c_void, ch: i32);
    fn tsf_channel_midi_control(f: *mut c_void, ch: i32, control: i32, value: i32) -> i32;
    fn tsf_channel_set_pitchwheel(f: *mut c_void, ch: i32, wheel: i32) -> i32;
}

pub struct TsfSynth {
    tsf: *mut c_void,
}

// The handle is only ever used by whoever owns the TsfSynth.
unsafe impl Send for TsfSynth {}

impl TsfSynth {
    pub fn new(sf2: &[u8], sample_rate: u32) -> Result<TsfSynth, LoadError> {
        let len = i32::try_from(sf2.len()).map_err(|_| LoadError("SoundFont too large".into()))?;
        let tsf = unsafe { tsf_load_memory(sf2.as_ptr(), len) };
        if tsf.is_null() {
            return Err(LoadError("TinySoundFont could not load the SoundFont".into()));
        }
        let synth = TsfSynth { tsf };
        unsafe {
            // TSF_STEREO_INTERLEAVED; -6 dB leaves headroom for chords.
            tsf_set_output(tsf, 0, sample_rate as i32, -6.0);
            // Allocate every voice now, so note-ons never allocate on the
            // audio thread.
            tsf_set_max_voices(tsf, 128);
            // MIDI channel 10 is drums.
            tsf_channel_set_presetnumber(tsf, 9, 0, 1);
            for ch in (0..16).filter(|&c| c != 9) {
                tsf_channel_set_presetnumber(tsf, ch, 0, 0);
            }
        }
        Ok(synth)
    }
}

impl Drop for TsfSynth {
    fn drop(&mut self) {
        unsafe { tsf_close(self.tsf) }
    }
}

impl Synth for TsfSynth {
    fn name(&self) -> &'static str {
        "tsf"
    }

    fn handle(&mut self, msg: MidiMsg) {
        let f = self.tsf;
        unsafe {
            match msg {
                MidiMsg::NoteOn {
                    channel,
                    key,
                    velocity,
                } => {
                    tsf_channel_note_on(f, channel.into(), key.into(), velocity as f32 / 127.0);
                }
                MidiMsg::NoteOff { channel, key } => {
                    tsf_channel_note_off(f, channel.into(), key.into())
                }
                MidiMsg::Control {
                    channel,
                    control,
                    value,
                } => {
                    tsf_channel_midi_control(f, channel.into(), control.into(), value.into());
                }
                MidiMsg::Program { channel, program } => {
                    tsf_channel_set_presetnumber(f, channel.into(), program.into(), (channel == 9).into());
                }
                MidiMsg::PitchBend { channel, value } => {
                    tsf_channel_set_pitchwheel(f, channel.into(), value.into());
                }
            }
        }
    }

    fn render(&mut self, out: &mut [f32]) {
        unsafe { tsf_render_float(self.tsf, out.as_mut_ptr(), (out.len() / 2) as i32, 0) }
    }

    fn all_sounds_off(&mut self) {
        unsafe {
            tsf_note_off_all(self.tsf);
            for ch in 0..16 {
                tsf_channel_sounds_off_all(self.tsf, ch);
                tsf_channel_set_bank(self.tsf, ch, 0);
            }
        }
    }
}

pub struct RustySynth {
    synth: rustysynth::Synthesizer,
    left: Vec<f32>,
    right: Vec<f32>,
}

impl RustySynth {
    /// The largest block `render` handles without allocating.
    const MAX_BLOCK: usize = 8192;

    pub fn new(sf2: &[u8], sample_rate: u32) -> Result<RustySynth, LoadError> {
        let sf = rustysynth::SoundFont::new(&mut &sf2[..]).map_err(|e| LoadError(e.to_string()))?;
        let settings = rustysynth::SynthesizerSettings::new(sample_rate as i32);
        let synth = rustysynth::Synthesizer::new(&std::sync::Arc::new(sf), &settings)
            .map_err(|e| LoadError(e.to_string()))?;
        Ok(RustySynth {
            synth,
            left: vec![0.0; Self::MAX_BLOCK],
            right: vec![0.0; Self::MAX_BLOCK],
        })
    }
}

impl Synth for RustySynth {
    fn name(&self) -> &'static str {
        "rustysynth"
    }

    fn handle(&mut self, msg: MidiMsg) {
        let (channel, command, d1, d2) = match msg {
            MidiMsg::NoteOn {
                channel,
                key,
                velocity,
            } => (channel, 0x90, key, velocity),
            MidiMsg::NoteOff { channel, key } => (channel, 0x80, key, 0),
            MidiMsg::Control {
                channel,
                control,
                value,
            } => (channel, 0xB0, control, value),
            MidiMsg::Program { channel, program } => (channel, 0xC0, program, 0),
            MidiMsg::PitchBend { channel, value } => {
                (channel, 0xE0, (value & 0x7f) as u8, (value >> 7) as u8)
            }
        };
        self.synth
            .process_midi_message(channel.into(), command, d1.into(), d2.into());
    }

    fn render(&mut self, out: &mut [f32]) {
        for chunk in out.chunks_mut(2 * Self::MAX_BLOCK) {
            let n = chunk.len() / 2;
            let (l, r) = (&mut self.left[..n], &mut self.right[..n]);
            self.synth.render(l, r);
            for (i, frame) in chunk.chunks_exact_mut(2).enumerate() {
                frame[0] = l[i];
                frame[1] = r[i];
            }
        }
    }

    fn all_sounds_off(&mut self) {
        self.synth.note_off_all(true);
    }
}
