//! The sound device, opened by us rather than by the game engine: music out
//! and microphone in, together, on one clock.
//!
//! Every sample from the microphone is paired with the one that was leaving
//! the speaker at that moment, going by the device's own timestamps.  So the
//! echo canceller sees the echo at a small, constant, known delay, and
//! the game knows which beat is being *heard*, not only which was rendered.
//!
//! - [`duplex`]: all of the logic.  It knows no device, and is tested on
//!   pretend ones.
//! - `android`: AAudio.
//! - `desktop`: cpal (ALSA, Core Audio, WASAPI), with the feature `cpal`.
//!
//! ```text
//! let (handle, pairs) = io::open(&Settings::default(), |rate| music at that rate)?;
//! handle.play(true);
//! // on another thread:  [mic, reference] = pairs.pop()
//! // in the game:        handle.beat_now()
//! ```

pub mod duplex;

#[cfg(target_os = "android")]
mod android;
#[cfg(target_os = "android")]
use android as device;
#[cfg(all(feature = "cpal", not(target_os = "android")))]
mod desktop;
#[cfg(all(feature = "cpal", not(target_os = "android")))]
use desktop as device;

pub use duplex::{Handle, Pairs};

use crate::player::Player;
use crate::sequencer::{Sequencer, Shared};
use std::sync::Arc;

pub type Result<T> = std::result::Result<T, Box<dyn std::error::Error + Send + Sync>>;

/// Something to play.  `render` runs on the audio thread: no locks, no
/// allocation.
pub trait Music: Send {
    fn render(&mut self, out: &mut [f32]);
    /// Its clock and tempo.
    fn shared(&self) -> Arc<Shared>;
}

impl Music for Player {
    fn render(&mut self, out: &mut [f32]) {
        Player::render(self, out)
    }
    fn shared(&self) -> Arc<Shared> {
        Player::shared(self)
    }
}

impl Music for Sequencer {
    fn render(&mut self, out: &mut [f32]) {
        Sequencer::render(self, out)
    }
    fn shared(&self) -> Arc<Shared> {
        Sequencer::shared(self)
    }
}

/// What the system may do to the microphone's sound.  Android only.
#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub enum Preset {
    /// Meant for speech recognition: no gain control or noise reduction.
    #[default]
    Recognition,
    /// Nothing done to it at all; it may be quiet.
    Unprocessed,
    /// As for a telephone: the system's own echo canceller, and what else it likes.
    Communication,
}

impl Preset {
    pub const ALL: [Preset; 3] = [Preset::Recognition, Preset::Unprocessed, Preset::Communication];

    pub fn name(self) -> &'static str {
        match self {
            Preset::Recognition => "recognition",
            Preset::Unprocessed => "unprocessed",
            Preset::Communication => "communication",
        }
    }

    pub fn from_name(name: &str) -> Option<Preset> {
        Preset::ALL.into_iter().find(|p| p.name() == name)
    }
}

#[derive(Clone, Debug)]
pub struct Settings {
    /// Asked for; the device may have another.
    pub rate: u32,
    /// Open the microphone too.
    pub mic: bool,
    pub preset: Preset,
    /// The output buffer to start with, in the device's bursts.  It grows by
    /// one after each underrun.
    pub bursts: u32,
}

impl Default for Settings {
    fn default() -> Settings {
        Settings { rate: 48_000, mic: true, preset: Preset::default(), bursts: 2 }
    }
}

/// Opens the device and starts it, silent until [`Handle::play`].  `music`
/// makes the music, given the sample rate.  It stops when the handle is
/// dropped.
///
/// Without a microphone (none there, or no permission yet) it plays all the
/// same, and [`Handle::status`] says why; there are then no pairs.
#[cfg(any(target_os = "android", feature = "cpal"))]
pub fn open(
    settings: &Settings,
    music: impl FnOnce(u32) -> Result<Box<dyn Music>>,
) -> Result<(Handle, Pairs)> {
    device::open(settings, music)
}
