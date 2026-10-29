//! A MIDI song as a list of channel events, timed in beats.
//!
//! Timing in beats (quarter notes) rather than seconds lets the sequencer
//! play at whatever tempo the game asks for: the file's own tempo is only
//! the default.  Two loaders, so they can be compared:
//!
//! - [`load_midly`]: the `midly` crate.  Exact: event times come straight
//!   from the file's ticks.
//! - [`load_tml`]: TinyMidiLoader.  TML reports times in whole
//!   milliseconds, so beats are recovered from those and the tempo events,
//!   to within about a millisecond.

use std::fmt;

/// A channel message, in the form the synths take.
#[derive(Clone, Copy, Debug, PartialEq)]
pub enum MidiMsg {
    NoteOn { channel: u8, key: u8, velocity: u8 },
    NoteOff { channel: u8, key: u8 },
    Control { channel: u8, control: u8, value: u8 },
    Program { channel: u8, program: u8 },
    /// 0..16383, centre 8192.
    PitchBend { channel: u8, value: u16 },
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct Event {
    pub beat: f64,
    pub msg: MidiMsg,
}

#[derive(Clone, Debug, Default)]
pub struct Song {
    /// Sorted by beat.
    pub events: Vec<Event>,
    /// Beats per minute from the file's first tempo event (120 if none).
    pub file_bpm: f64,
    /// Where the song ends: the last event, rounded up to a whole bar of 4.
    pub length_beats: f64,
}

#[derive(Debug)]
pub struct LoadError(pub String);

impl fmt::Display for LoadError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for LoadError {}

impl Song {
    fn finish(mut events: Vec<Event>, file_bpm: f64) -> Song {
        // Stable, so a note off and a note on at the same beat keep order.
        events.sort_by(|a, b| a.beat.total_cmp(&b.beat));
        let last = events.last().map_or(0.0, |e| e.beat);
        let length_beats = ((last / 4.0).ceil() * 4.0).max(4.0);
        Song {
            events,
            file_bpm,
            length_beats,
        }
    }
}

/// Which loader to use; see the module docs.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Loader {
    Midly,
    Tml,
}

impl Loader {
    pub fn from_name(name: &str) -> Option<Loader> {
        match name {
            "midly" => Some(Loader::Midly),
            "tml" => Some(Loader::Tml),
            _ => None,
        }
    }

    pub fn load(self, bytes: &[u8]) -> Result<Song, LoadError> {
        match self {
            Loader::Midly => load_midly(bytes),
            Loader::Tml => load_tml(bytes),
        }
    }
}

pub fn load_midly(bytes: &[u8]) -> Result<Song, LoadError> {
    use midly::{MetaMessage, MidiMessage, Timing, TrackEventKind};
    let smf = midly::Smf::parse(bytes).map_err(|e| LoadError(e.to_string()))?;
    let ppq = match smf.header.timing {
        Timing::Metrical(t) => t.as_int() as f64,
        Timing::Timecode(..) => return Err(LoadError("SMPTE timing is not supported".into())),
    };
    let mut events = Vec::new();
    let mut tempo_us: Option<u32> = None;
    for track in &smf.tracks {
        let mut tick: u64 = 0;
        for ev in track {
            tick += ev.delta.as_int() as u64;
            let beat = tick as f64 / ppq;
            let (channel, message) = match ev.kind {
                TrackEventKind::Midi { channel, message } => (channel.as_int(), message),
                TrackEventKind::Meta(MetaMessage::Tempo(t)) => {
                    tempo_us.get_or_insert(t.as_int());
                    continue;
                }
                _ => continue,
            };
            let msg = match message {
                MidiMessage::NoteOn { key, vel } if vel.as_int() > 0 => MidiMsg::NoteOn {
                    channel,
                    key: key.as_int(),
                    velocity: vel.as_int(),
                },
                MidiMessage::NoteOn { key, .. } | MidiMessage::NoteOff { key, .. } => {
                    MidiMsg::NoteOff {
                        channel,
                        key: key.as_int(),
                    }
                }
                MidiMessage::Controller { controller, value } => MidiMsg::Control {
                    channel,
                    control: controller.as_int(),
                    value: value.as_int(),
                },
                MidiMessage::ProgramChange { program } => MidiMsg::Program {
                    channel,
                    program: program.as_int(),
                },
                MidiMessage::PitchBend { bend } => MidiMsg::PitchBend {
                    channel,
                    value: bend.0.as_int(),
                },
                _ => continue,
            };
            events.push(Event { beat, msg });
        }
    }
    let bpm = 60_000_000.0 / tempo_us.unwrap_or(500_000) as f64;
    Ok(Song::finish(events, bpm))
}

#[repr(C)]
#[derive(Clone, Copy, Default)]
struct TmlEvent {
    time_ms: u32,
    kind: u8,
    channel: u8,
    a: u8,
    b: u8,
    pitch_bend: u16,
    tempo_us: i32,
}

unsafe extern "C" {
    fn tml_load_memory(buffer: *const u8, size: i32) -> *mut std::ffi::c_void;
    fn tml_free(f: *mut std::ffi::c_void);
    fn sdr_tml_flatten(first: *mut std::ffi::c_void, out: *mut TmlEvent, cap: i32) -> i32;
}

pub fn load_tml(bytes: &[u8]) -> Result<Song, LoadError> {
    let len = i32::try_from(bytes.len()).map_err(|_| LoadError("file too large".into()))?;
    let raw = unsafe {
        let first = tml_load_memory(bytes.as_ptr(), len);
        if first.is_null() {
            return Err(LoadError("TinyMidiLoader could not parse the file".into()));
        }
        let n = sdr_tml_flatten(first, std::ptr::null_mut(), 0);
        let mut raw = vec![TmlEvent::default(); n as usize];
        sdr_tml_flatten(first, raw.as_mut_ptr(), n);
        tml_free(first);
        raw
    };
    // TML has already turned ticks into milliseconds using the tempo
    // events; undo that, segment by segment.
    let mut events = Vec::new();
    let (mut seg_ms, mut seg_beat, mut ms_per_beat) = (0.0, 0.0, 500.0);
    let mut file_bpm = None;
    for e in raw {
        let ms = e.time_ms as f64;
        let beat = seg_beat + (ms - seg_ms) / ms_per_beat;
        let channel = e.channel;
        let msg = match e.kind {
            0x51 => {
                file_bpm.get_or_insert(60_000_000.0 / e.tempo_us as f64);
                (seg_ms, seg_beat, ms_per_beat) = (ms, beat, e.tempo_us as f64 / 1000.0);
                continue;
            }
            0x90 if e.b > 0 => MidiMsg::NoteOn {
                channel,
                key: e.a,
                velocity: e.b,
            },
            0x80 | 0x90 => MidiMsg::NoteOff { channel, key: e.a },
            0xB0 => MidiMsg::Control {
                channel,
                control: e.a,
                value: e.b,
            },
            0xC0 => MidiMsg::Program {
                channel,
                program: e.a,
            },
            0xE0 => MidiMsg::PitchBend {
                channel,
                value: e.pitch_bend,
            },
            _ => continue,
        };
        events.push(Event { beat, msg });
    }
    Ok(Song::finish(events, file_bpm.unwrap_or(120.0)))
}

#[cfg(test)]
mod tests {
    use super::*;

    const MISS_SAWYER: &[u8] =
        include_bytes!("../../../../../resources/net/cscott/sdr/sound/miss-sawyer.midi");

    #[test]
    fn loaders_agree() {
        let a = load_midly(MISS_SAWYER).unwrap();
        let b = load_tml(MISS_SAWYER).unwrap();
        assert_eq!(a.events.len(), b.events.len());
        assert_eq!(a.file_bpm, b.file_bpm);
        assert_eq!(a.length_beats, b.length_beats);
        // TML's whole milliseconds cost at most a millisecond.
        let ms_per_beat = 60_000.0 / a.file_bpm;
        let worst = a
            .events
            .iter()
            .zip(&b.events)
            .map(|(x, y)| (x.beat - y.beat).abs() * ms_per_beat)
            .fold(0.0, f64::max);
        assert!(worst <= 1.0 + 1e-9, "worst difference {worst} ms");
    }
}
