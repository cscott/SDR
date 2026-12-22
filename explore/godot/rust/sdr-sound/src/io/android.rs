//! Android's sound, through AAudio (Android 9 or later, for the presets).
//!
//! Only the output has a callback, and it reads the microphone from in there, so
//! the two go at one pace.  The output's buffer starts small and grows by
//! a burst whenever it has run dry.

use super::duplex::{duplex, Mark, Pairs};
use super::{Handle, Music, Preset, Result, Settings};
use ndk::audio::{
    AudioCallbackResult, AudioContentType, AudioDirection, AudioFormat, AudioInputPreset, AudioPerformanceMode,
    AudioSharingMode, AudioStream, AudioStreamBuilder, AudioUsage, Clockid,
};

fn now() -> i64 {
    // The clock of AAudio's timestamps.
    let mut t = libc::timespec { tv_sec: 0, tv_nsec: 0 };
    unsafe { libc::clock_gettime(libc::CLOCK_MONOTONIC, &mut t) };
    t.tv_sec as i64 * 1_000_000_000 + t.tv_nsec as i64
}

/// AAudio's streams may be used from any thread; closing one waits for
/// its callback.
struct Stream(AudioStream);
unsafe impl Send for Stream {}
unsafe impl Sync for Stream {}

impl Drop for Stream {
    fn drop(&mut self) {
        let _ = self.0.request_stop();
    }
}

fn open_mic(rate: u32, preset: Preset) -> Result<Stream> {
    let preset = match preset {
        Preset::Recognition => AudioInputPreset::VoiceRecognition,
        Preset::Unprocessed => AudioInputPreset::Unprocessed,
        Preset::Communication => AudioInputPreset::VoiceCommunication,
    };
    let s = AudioStreamBuilder::new()?
        .direction(AudioDirection::Input)
        .sharing_mode(AudioSharingMode::Exclusive)
        .performance_mode(AudioPerformanceMode::LowLatency)
        .format(AudioFormat::PCM_Float)
        .channel_count(1)
        .sample_rate(rate as i32)
        .input_preset(preset)
        // Room for the output to be late.
        .buffer_capacity_in_frames(rate as i32 / 2)
        .open_stream()?;
    if s.channel_count() != 1 || s.sample_rate() != rate as i32 || s.format() != AudioFormat::PCM_Float {
        return Err(format!("the microphone opened as {:?}, {} Hz, {} channels", s.format(), s.sample_rate(), s.channel_count()).into());
    }
    // As big a buffer as there is: it is emptied every time anyway.
    let _ = s.set_buffer_size_in_frames(s.buffer_capacity_in_frames());
    Ok(Stream(s))
}

pub fn open(settings: &Settings, music: impl FnOnce(u32) -> Result<Box<dyn Music>>) -> Result<(Handle, Pairs)> {
    let rate = settings.rate;
    let (mic, mic_status) = if !settings.mic {
        (None, "no microphone wanted".to_owned())
    } else {
        match open_mic(rate, settings.preset) {
            Ok(s) => {
                let about = format!(
                    "microphone {:?}, {:?}, bursts of {}",
                    s.0.performance_mode(),
                    s.0.sharing_mode(),
                    s.0.frames_per_burst()
                );
                (Some(std::sync::Arc::new(s)), about)
            }
            Err(e) => (None, format!("no microphone: {e}")),
        }
    };

    let (mut d, mut handle, pairs) = duplex(rate, music(rate)?, now);
    let (alarm, bursts) = (d.alarm(), settings.bursts.max(1) as i32);
    let mut xruns = 0;
    let mut since_mark = i32::MAX / 2;
    let starting = mic.clone();
    let output = AudioStreamBuilder::new()?
        .direction(AudioDirection::Output)
        .sharing_mode(AudioSharingMode::Exclusive)
        .performance_mode(AudioPerformanceMode::LowLatency)
        .usage(AudioUsage::Game)
        .content_type(AudioContentType::Music)
        .format(AudioFormat::PCM_Float)
        .channel_count(2)
        .sample_rate(rate as i32)
        .data_callback(Box::new(move |s: &AudioStream, data, frames| {
            let start = now();
            let out = unsafe { std::slice::from_raw_parts_mut(data as *mut f32, 2 * frames as usize) };
            let mic = mic.as_ref().map(|m| &m.0);
            since_mark += frames;
            if since_mark >= rate as i32 / 100 {
                since_mark = 0;
                // Counted back from what has gone each way so far, since
                // AAudio's counts and ours could start differently.
                if let Ok(t) = s.timestamp(Clockid::Monotonic) {
                    let frame = d.output_frames() - (s.frames_written() - t.frame_position);
                    d.speaker_mark(Mark { frame, ns: t.time_nanoseconds });
                }
                if let Some(m) = mic
                    && let Ok(t) = m.timestamp(Clockid::Monotonic)
                {
                    let frame = d.mic_frames() - (m.frames_read() - t.frame_position);
                    d.mic_mark(Mark { frame, ns: t.time_nanoseconds });
                }
            }
            let x = s.x_run_count();
            if x > xruns {
                (xruns..x).for_each(|_| d.underrun());
                xruns = x;
                let _ = s.set_buffer_size_in_frames(s.buffer_size_in_frames() + s.frames_per_burst());
            }
            d.buffer_frames(s.buffer_size_in_frames() as u32);
            let mut read = |b: &mut [f32]| match mic {
                // 0: don't wait.
                Some(m) => unsafe { m.read(b.as_mut_ptr().cast(), b.len() as i32, 0) }.map_or(0, |n| n as usize),
                None => 0,
            };
            d.callback(out, &mut read, start);
            d.took((now() - start) as u64);
            AudioCallbackResult::Continue
        }))
        .error_callback(Box::new(move |_, e| alarm.lost(&e.to_string())))
        .open_stream()?;
    if output.channel_count() != 2 || output.sample_rate() != rate as i32 || output.format() != AudioFormat::PCM_Float {
        return Err(format!("the output opened as {:?}, {} Hz, {} channels", output.format(), output.sample_rate(), output.channel_count()).into());
    }
    let _ = output.set_buffer_size_in_frames(bursts * output.frames_per_burst());
    // The microphone first.
    if let Some(m) = starting {
        m.0.request_start()?;
    }
    output.request_start()?;
    handle.say(format!(
        "AAudio: output {:?}, {:?}, bursts of {}, room for {}; {mic_status}",
        output.performance_mode(),
        output.sharing_mode(),
        output.frames_per_burst(),
        output.buffer_capacity_in_frames()
    ));
    handle.keep(Box::new(Stream(output)));
    Ok((handle, pairs))
}
