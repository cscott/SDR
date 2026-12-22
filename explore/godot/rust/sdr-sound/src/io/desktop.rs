//! Desktop sound, through cpal.  Input and output are separate streams there,
//! with a thread each: the input's callback queues what it gets for the
//! output's.

use super::duplex::{duplex, Mark, Pairs};
use super::{Handle, Music, Result, Settings};
use cpal::traits::{DeviceTrait, HostTrait, StreamTrait};
use cpal::{BufferSize, ErrorKind, StreamConfig};
use std::sync::atomic::{AtomicU32, Ordering::Relaxed};
use std::sync::{Arc, OnceLock};
use std::time::Instant;

fn now() -> i64 {
    static START: OnceLock<Instant> = OnceLock::new();
    START.get_or_init(Instant::now).elapsed().as_nanos() as i64
}

pub fn open(settings: &Settings, music: impl FnOnce(u32) -> Result<Box<dyn Music>>) -> Result<(Handle, Pairs)> {
    let host = cpal::default_host();
    let speaker = host.default_output_device().ok_or("no sound output")?;
    let rate = settings.rate;
    let (mut d, mut handle, pairs) = duplex(rate, music(rate)?, now);

    let (mut to_output, mut from_mic) = rtrb::RingBuffer::<f32>::new(rate as usize);
    let (mut marks_in, mut marks) = rtrb::RingBuffer::<Mark>::new(64);
    let mut open_mic = || -> Result<cpal::Stream> {
        let mic = host.default_input_device().ok_or("no microphone")?;
        let channels = mic.default_input_config()?.channels();
        let config = StreamConfig { channels, sample_rate: rate, buffer_size: BufferSize::Fixed(rate / 200) };
        let mut frames = 0i64;
        let mut to_output = std::mem::replace(&mut to_output, rtrb::RingBuffer::new(0).0);
        let mut marks_in = std::mem::replace(&mut marks_in, rtrb::RingBuffer::new(0).0);
        let stream = mic.build_input_stream(
            config,
            move |data: &[f32], info: &cpal::InputCallbackInfo| {
                let t = info.timestamp();
                let ago = t.callback.saturating_duration_since(t.capture).as_nanos() as i64;
                let _ = marks_in.push(Mark { frame: frames, ns: now() - ago });
                for f in data.chunks_exact(channels as usize) {
                    // If the output has stopped, so does this.
                    if to_output.push(f.iter().sum::<f32>() / channels as f32).is_ok() {
                        frames += 1;
                    }
                }
            },
            |e| eprintln!("microphone: {e}"),
            None,
        )?;
        stream.play()?;
        Ok(stream)
    };
    let (mic, mic_status) = if !settings.mic {
        (None, "no microphone wanted".to_owned())
    } else {
        match open_mic() {
            Ok(s) => (Some(s), "microphone open".to_owned()),
            Err(e) => (None, format!("no microphone: {e}")),
        }
    };

    let burst = rate / 200;
    let config = StreamConfig { channels: 2, sample_rate: rate, buffer_size: BufferSize::Fixed(burst * settings.bursts) };
    let xruns = Arc::new(AtomicU32::new(0));
    let seen = xruns.clone();
    let mut counted = 0;
    let alarm = d.alarm();
    let output = speaker.build_output_stream(
        config,
        move |out: &mut [f32], info: &cpal::OutputCallbackInfo| {
            let start = now();
            let t = info.timestamp();
            let ahead = t.playback.saturating_duration_since(t.callback).as_nanos() as i64;
            let first = d.output_frames();
            d.speaker_mark(Mark { frame: first, ns: start + ahead });
            while let Ok(m) = marks.pop() {
                d.mic_mark(m);
            }
            let x = seen.load(Relaxed);
            while counted < x {
                d.underrun();
                counted += 1;
            }
            d.buffer_frames(out.len() as u32 / 2);
            let mut read = |b: &mut [f32]| {
                let n = b.len().min(from_mic.slots());
                if let Ok(chunk) = from_mic.read_chunk(n) {
                    let (x, y) = chunk.as_slices();
                    b[..x.len()].copy_from_slice(x);
                    b[x.len()..n].copy_from_slice(y);
                    chunk.commit_all();
                }
                n
            };
            d.callback(out, &mut read, start);
            d.took((now() - start) as u64);
        },
        move |e| {
            if e.kind() == ErrorKind::Xrun {
                xruns.fetch_add(1, Relaxed);
            } else {
                if e.kind() == ErrorKind::DeviceNotAvailable {
                    alarm.lost(&e.to_string());
                }
                eprintln!("sound output: {e}");
            }
        },
        None,
    )?;
    output.play()?;
    handle.say(format!("cpal, {:?}; {mic_status}", host.id()));
    handle.keep(Box::new((output, mic)));
    Ok((handle, pairs))
}
