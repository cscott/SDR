//! The sound side of the SDR Godot proof of concept: MIDI playback that is
//! also the game clock, echo cancellation against that music, and speech
//! recognition of calls, each behind a trait so the implementations can be
//! swapped and compared.

pub mod aec;
pub mod asr;
pub mod grammar;
pub mod io;
pub mod pipeline;
pub mod player;
pub mod recording;
pub mod resample;
pub mod sequencer;
pub mod song;
pub mod synth;
pub mod track;
