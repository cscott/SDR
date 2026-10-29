//! The web's recognizer: vosk-browser, in a web worker, reached through
//! `JavaScriptBridge` and the page's `sdr-vosk.js` (`window.sdrVosk`).
//!
//! Audio goes out as base64 16-bit PCM (one `eval` per frame, whatever
//! the pipeline sent); results come back by polling, as JSON.

use godot::classes::Engine;
use godot::prelude::*;
use sdr_sound::asr::bridge::{Port, Request};

pub struct WebVosk {
    port: Port,
    audio: Vec<u8>,
}

/// gdext 0.5 leaves `JavaScriptBridge` out of its bindings (it tests
/// `cfg!(target_os)` in a build script, which sees the host), so call it
/// by name.
fn eval(code: &str) -> Variant {
    match Engine::singleton().get_singleton("JavaScriptBridge") {
        Some(mut js) => js.call("eval", &[GString::from(code).to_variant()]),
        None => Variant::nil(),
    }
}

fn js_string(s: &str) -> String {
    serde_json::to_string(s).unwrap()
}

impl WebVosk {
    /// `phrases`: Vosk's phrase list, or `None` for none.
    pub fn start(port: Port, model_url: &str, phrases: Option<&[String]>) -> Result<WebVosk, String> {
        if eval("typeof window.sdrVosk").to::<GString>() != "object" {
            return Err("sdr-vosk.js is not loaded in this page".into());
        }
        let grammar = match phrases {
            Some(p) => js_string(&serde_json::to_string(p).unwrap()),
            None => "null".into(),
        };
        eval(&format!("window.sdrVosk.start({}, {grammar})", js_string(model_url)));
        Ok(WebVosk {
            port,
            audio: Vec::new(),
        })
    }

    fn flush(&mut self) {
        if !self.audio.is_empty() {
            eval(&format!("window.sdrVosk.feed(\"{}\")", base64(&self.audio)));
            self.audio.clear();
        }
    }

    /// Sends what the pipeline asked for and takes the answers back.
    /// Returns status lines.
    pub fn pump(&mut self) -> Vec<String> {
        for r in self.port.take_requests() {
            match r {
                Request::Audio(a) => {
                    for x in a {
                        let s = (x.clamp(-1.0, 1.0) * 32767.0) as i16;
                        self.audio.extend_from_slice(&s.to_le_bytes());
                    }
                }
                Request::Finish => {
                    self.flush();
                    eval("window.sdrVosk.finish()");
                }
            }
        }
        self.flush();
        let json = eval("window.sdrVosk.poll()").to::<GString>().to_string();
        let events: Vec<(String, String)> = serde_json::from_str(&json).unwrap_or_default();
        let mut statuses = Vec::new();
        for (kind, text) in events {
            match kind.as_str() {
                "partial" => self.port.partial(&text),
                "result" => self.port.result(&text),  // Vosk's JSON
                _ => statuses.push(format!("vosk-browser {kind}: {text}")),
            }
        }
        statuses
    }
}

fn base64(bytes: &[u8]) -> String {
    const A: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut out = String::with_capacity(bytes.len().div_ceil(3) * 4);
    for c in bytes.chunks(3) {
        let n = (c[0] as u32) << 16 | (*c.get(1).unwrap_or(&0) as u32) << 8 | *c.get(2).unwrap_or(&0) as u32;
        for i in 0..4 {
            if i <= c.len() {
                out.push(A[(n >> (18 - 6 * i) & 63) as usize] as char);
            } else {
                out.push('=');
            }
        }
    }
    out
}
