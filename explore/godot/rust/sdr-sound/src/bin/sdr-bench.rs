//! Offline measurements of the listening pipeline.
//!
//! ```text
//! sdr-bench grammar [--model DIR] GRAMMAR
//!     Sizes of the grammar's forms, and words the model lacks.
//! sdr-bench asr [options]
//!     Speaks calls with espeak-ng over the music, through a simulated
//!     room, and runs every echo canceller and grammar mode on the result.
//! sdr-bench fst-model [--model DIR] [--grammar PATH] --cache DIR
//!     Makes the `fst` mode's model (the grammar as its Gr.fst) and prints
//!     its directory, whose links a `tar -h` follows.  For the web, where
//!     vosk-browser takes a model as a .tar.gz.
//! sdr-bench replay [options] RECORDING.wav
//!     Runs a recording from the demo's record button (its .wav and .txt)
//!     through the recognizer again, and prints every result with its
//!     words' confidences, against the calls it prompted.
//! ```
//!
//! `replay` options (and `--vosk-lib`, `--model`, `--grammar`, `--cache`,
//! `--no-early`, `--hold-ms`, `--min-confidence`, `--unk-cost` and
//! `--silence-cost` as for `asr`):
//!
//! ```text
//! --mode M            grammar mode [fst]
//! --aec NAME          run this canceller on the mic and reference channels;
//!                     without it, use the recording's cleaned channel
//! --gaps N            instead, only the room tone between calls (from
//!                     each result to just after the next prompt), N times
//! --nbest N           ask for N alternatives, and give the prompt's rank
//!                     among them (word confidences are then not known, so
//!                     every call counts as sure)
//! ```
//!
//! `asr` options (defaults in brackets):
//!
//! ```text
//! --vosk-lib PATH     libvosk [$SDR_DEPS/vosk-linux-x86_64-0.3.45/libvosk.so]
//! --model DIR         [$SDR_DEPS/vosk-model-small-en-us-0.15]
//! --grammar PATH      [../calls.gram]
//! --sf2 PATH          [/usr/share/sounds/sf2/TimGM6mb.sf2]
//! --midi PATH         [the repo's miss-sawyer.midi]
//! --cache DIR         espeak output and Fst-mode models [target/sdr-bench]
//! --n N               calls to speak [40]
//! --ser DB            speech to echo ratio at the microphone [0]
//! --modes a,b         grammar modes [open,phrases,bigram-cover,fst]
//! --scenes a,b        quiet or music, then -ECHO_CANCELLER if any [quiet,music,
//!                     music-aec3,music-aec3-ns,music-aec3-linear]
//! --no-early          don't let the grammar end utterances
//! --hold-ms MS        [300]
//! --min-confidence C  lowest word confidence for a call [0.6]; see the
//!                     table at the end for others
//! --unk-cost C        the `fst` mode's `[unk]` path cost [8]
//! --silence-cost C    the `fst` mode's empty path cost, or none [0]
//! --wav DIR           write each scene's microphone and cleaned audio
//! --verbose           print every utterance
//! ```

use sdr_sound::asr::vosk::{Factory, Vosk};
use sdr_sound::asr::GrammarMode;
use sdr_sound::grammar::{Grammar, SymbolTable};
use sdr_sound::pipeline::{Config, Event, Listener};
use sdr_sound::resample::Resampler;
use sdr_sound::sequencer::Sequencer;
use sdr_sound::song::load_midly;
use sdr_sound::synth::SynthKind;
use std::collections::HashMap;
use std::path::{Path, PathBuf};
use std::process::Command;
use std::time::Instant;

const RATE: usize = 16_000;

/// Things that are not calls.  Some are made only of grammar words, in
/// orders that a bigram model allows but the grammar does not.
const NOT_CALLS: &[&str] = &[
    "what time is it",
    "can you hear the music",
    "sides star thru four",
    "heads swing your corner thru",
    "everybody pass the center",
    "boys run home",
];

struct Args {
    map: HashMap<String, String>,
    flags: Vec<String>,
    positional: Vec<String>,
}

impl Args {
    fn parse() -> Args {
        let mut a = Args {
            map: HashMap::new(),
            flags: Vec::new(),
            positional: Vec::new(),
        };
        let mut it = std::env::args().skip(1).peekable();
        while let Some(s) = it.next() {
            if let Some(k) = s.strip_prefix("--") {
                match it.peek() {
                    Some(v) if !v.starts_with("--") && !["no-early", "verbose"].contains(&k) => {
                        a.map.insert(k.to_owned(), it.next().unwrap());
                    }
                    _ => a.flags.push(k.to_owned()),
                }
            } else {
                a.positional.push(s);
            }
        }
        a
    }

    fn get(&self, k: &str, default: impl Into<String>) -> String {
        self.map.get(k).cloned().unwrap_or_else(|| default.into())
    }

    fn flag(&self, k: &str) -> bool {
        self.flags.iter().any(|f| f == k)
    }
}

fn deps() -> PathBuf {
    std::env::var_os("SDR_DEPS")
        .map(PathBuf::from)
        .unwrap_or_else(|| Path::new(env!("CARGO_MANIFEST_DIR")).join("../../deps"))
}

fn main() {
    let args = Args::parse();
    let result = match args.positional.first().map(String::as_str) {
        Some("grammar") => grammar_stats(&args),
        Some("asr") => asr(&args),
        Some("fst-model") => fst_model(&args),
        Some("replay") => replay(&args),
        _ => Err("usage: sdr-bench (grammar|asr|fst-model|replay) [options]; see the source".into()),
    };
    if let Err(e) = result {
        eprintln!("sdr-bench: {e}");
        std::process::exit(1);
    }
}

type R<T> = Result<T, Box<dyn std::error::Error>>;

fn default_grammar() -> String {
    Path::new(env!("CARGO_MANIFEST_DIR"))
        .join("../../calls.gram")
        .to_string_lossy()
        .into_owned()
}

fn default_model() -> String {
    deps().join("vosk-model-small-en-us-0.15").to_string_lossy().into_owned()
}

fn grammar_stats(args: &Args) -> R<()> {
    let path = args.positional.get(1).cloned().unwrap_or_else(default_grammar);
    let g = Grammar::load(Path::new(&path))?;
    let t = Instant::now();
    let phrases = g.phrases()?;
    let dfa = g.dfa()?;
    let cover = dfa.bigram_cover();
    let ms = t.elapsed().as_secs_f64() * 1000.0;
    let words = |v: &[Vec<String>]| v.iter().map(Vec::len).sum::<usize>();
    println!("grammar          {path}");
    println!("vocabulary       {} words", g.words().len());
    println!("phrases          {} ({} words)", phrases.len(), words(&phrases));
    println!("automaton        {} states, {} arcs", dfa.states.len(), dfa.num_arcs());
    println!("bigrams          {}", dfa.bigrams().len());
    println!("bigram cover     {} phrases ({} words)", cover.len(), words(&cover));
    println!("compile time     {ms:.1} ms");
    let model = PathBuf::from(args.get("model", default_model()));
    let gr = model.join("graph/Gr.fst");
    if gr.exists() {
        let syms = SymbolTable::from_openfst(&gr)?;
        let missing: Vec<String> = g.words().into_iter().filter(|w| syms.find(w).is_none()).collect();
        println!("model            {} ({} words)", model.display(), syms.by_word.len());
        println!("not in model     {}", if missing.is_empty() { "none".into() } else { missing.join(", ") });
    }
    if args.flag("verbose") {
        println!("\nbigram cover:");
        for p in &cover {
            println!("  {}", p.join(" "));
        }
    }
    Ok(())
}

fn fst_model(args: &Args) -> R<()> {
    let g = Grammar::load(Path::new(&args.get("grammar", default_grammar())))?;
    let model = PathBuf::from(args.get("model", default_model()));
    let cache = PathBuf::from(args.map.get("cache").ok_or("--cache DIR is needed")?);
    std::fs::create_dir_all(&cache)?;
    use sdr_sound::asr::vosk::{fst_model, SILENCE_COST, UNK_COST};
    let dir = fst_model(&model, &g.dfa()?, UNK_COST, Some(SILENCE_COST), &cache)?;
    println!("{}", dir.display());
    Ok(())
}

/// A recognizer factory with the options' settings.
fn factory(args: &Args, vosk: std::sync::Arc<Vosk>, cache: &Path) -> R<Factory> {
    let mut f = Factory::new(vosk, Path::new(&args.get("model", default_model())), cache);
    if let Some(c) = args.map.get("unk-cost") {
        f.unk_cost = c.parse()?;
    }
    if let Some(c) = args.map.get("silence-cost") {
        f.silence_cost = if c == "none" { None } else { Some(c.parse()?) };
    }
    Ok(f)
}

/// The pipeline's settings from the options.
fn config(args: &Args) -> R<Config> {
    let d = Config::default();
    Ok(Config {
        early_commit: !args.flag("no-early"),
        hold_ms: args.get("hold-ms", d.hold_ms.to_string()).parse()?,
        min_word_confidence: args.get("min-confidence", d.min_word_confidence.to_string()).parse()?,
        ..d
    })
}

/// Spoken utterance, placed in the test recording.
struct Utterance {
    /// The call, or `None` for something that is not a call.
    expected: Option<String>,
    spoken: String,
    start: usize,
    /// Where the speech stops (last loud sample).
    end: usize,
}

/// Deterministic choice without a `rand` dependency.
struct Lcg(u64);

impl Lcg {
    fn next(&mut self) -> u64 {
        self.0 = self.0.wrapping_mul(6364136223846793005).wrapping_add(1442695040888963407);
        self.0 >> 33
    }
    fn below(&mut self, n: usize) -> usize {
        (self.next() % n as u64) as usize
    }
    fn unit(&mut self) -> f32 {
        self.next() as f32 / (1u64 << 31) as f32
    }
}

/// How espeak-ng should say a recognizer spelling.
fn for_tts(text: &str) -> String {
    text.split(' ')
        .map(|w| match w {
            "aleman" => "allemande",
            "thru" => "through",
            w => w,
        })
        .collect::<Vec<_>>()
        .join(" ")
}

fn speak(text: &str, voice: &str, speed: u32, cache: &Path) -> R<Vec<f32>> {
    let file = cache.join(format!("{}-{voice}-{speed}.wav", text.replace(' ', "_").replace('\'', "")));
    if !file.exists() {
        let ok = Command::new("espeak-ng")
            .args(["-v", voice, "-s", &speed.to_string(), "-w"])
            .arg(&file)
            .arg(for_tts(text))
            .status()?
            .success();
        if !ok {
            return Err(format!("espeak-ng failed on {text:?}").into());
        }
    }
    let mut r = hound::WavReader::open(&file)?;
    let rate = r.spec().sample_rate;
    let x: Vec<f32> = r.samples::<i16>().map(|s| s.unwrap() as f32 / 32768.0).collect();
    let mut out = Vec::new();
    Resampler::new(rate, RATE as u32).process(&x, &mut out);
    out.extend(std::iter::repeat_n(0.0, 32));
    Ok(out)
}

fn rms(x: &[f32]) -> f32 {
    (x.iter().map(|v| v * v).sum::<f32>() / x.len().max(1) as f32).sqrt()
}

/// Music as the speakers play it (mono, 16 kHz).
fn render_music(sf2: &Path, midi: &Path, seconds: usize) -> R<Vec<f32>> {
    let song = load_midly(&std::fs::read(midi)?)?;
    let synth = SynthKind::Tsf.create(&std::fs::read(sf2)?, 48_000)?;
    let mut seq = Sequencer::new(song, synth, 48_000);
    let mut buf = vec![0.0; 2 * 480];
    let mut rs = Resampler::new(48_000, RATE as u32);
    let mut out = Vec::new();
    let mut mono = vec![0.0; 480];
    while out.len() < seconds * RATE {
        seq.render(&mut buf);
        for (m, f) in mono.iter_mut().zip(buf.chunks_exact(2)) {
            *m = 0.5 * (f[0] + f[1]);
        }
        rs.process(&mono, &mut out);
    }
    out.truncate(seconds * RATE);
    Ok(out)
}

/// The music as the microphone hears it: 40 ms late (about 14 m of air
/// and the output buffer), and smeared by a room's reflections.
fn room(music: &[f32], rng: &mut Lcg) -> Vec<f32> {
    let mut taps = vec![(RATE * 40 / 1000, 1.0f32)];
    for _ in 0..80 {
        let ms = 5.0 + 245.0 * rng.unit();
        let gain = 0.6 * (-ms / 60.0).exp() * if rng.unit() < 0.5 { -1.0 } else { 1.0 };
        taps.push((RATE * 40 / 1000 + (ms * RATE as f32 / 1000.0) as usize, gain));
    }
    let mut out = vec![0.0; music.len()];
    for &(d, g) in &taps {
        for i in d..music.len() {
            out[i] += g * music[i - d];
        }
    }
    out
}

struct Score {
    scene: String,
    mode: String,
    correct: usize,
    in_grammar: usize,
    rejected: usize,
    out_of_grammar: usize,
    latencies: Vec<f64>,
    early: usize,
    rtf: f64,
    asr_ms_max: f64,
    erle_db: Option<f64>,
    aec_delay_ms: Option<f32>,
    /// Each call heard: its confidence, and whether it was the one said
    /// (`Some(false)`: another call; `None`: something not a call).
    heard: Vec<(f32, Option<bool>)>,
}

fn percentile(v: &mut [f64], p: f64) -> f64 {
    if v.is_empty() {
        return f64::NAN;
    }
    v.sort_by(f64::total_cmp);
    v[((v.len() - 1) as f64 * p).round() as usize]
}

fn asr(args: &Args) -> R<()> {
    let manifest = Path::new(env!("CARGO_MANIFEST_DIR"));
    let grammar = Grammar::load(Path::new(&args.get("grammar", default_grammar())))?;
    let phrases = grammar.phrases()?;
    let dfa = grammar.dfa()?;
    let cache = PathBuf::from(args.get("cache", manifest.join("../target/sdr-bench").to_string_lossy()));
    std::fs::create_dir_all(&cache)?;
    let n: usize = args.get("n", "40").parse()?;
    let ser: f32 = args.get("ser", "0").parse()?;

    // The script: calls and non-calls, in several voices, with gaps.
    let mut rng = Lcg(20261029);
    let voices = ["en-us", "en-us+m3", "en-us+f2", "en-us+f4"];
    let mut script: Vec<(Option<String>, String)> = (0..n)
        .map(|_| {
            let p = phrases[rng.below(phrases.len())].join(" ");
            (Some(p.clone()), p)
        })
        .collect();
    for (i, s) in NOT_CALLS.iter().enumerate() {
        let at = (i * 7 + 3) % (script.len() + 1);
        script.insert(at, (None, s.to_string()));
    }
    let mut speech = vec![0.0f32; RATE];
    let mut utterances = Vec::new();
    for (expected, text) in script {
        let voice = voices[rng.below(voices.len())];
        let speed = 150 + 10 * rng.below(5) as u32;
        let audio = speak(&text, voice, speed, &cache)?;
        let start = speech.len();
        let loud = audio.iter().rposition(|x| x.abs() > 0.02).unwrap_or(0);
        speech.extend(&audio);
        utterances.push(Utterance {
            expected,
            spoken: format!("{text} ({voice}, {speed} wpm)"),
            start,
            end: start + loud,
        });
        speech.extend(std::iter::repeat_n(0.0, RATE * 3 / 2));
    }
    let seconds = speech.len().div_ceil(RATE);
    speech.resize(seconds * RATE, 0.0);
    let speech_rms = {
        let loud: Vec<f32> = utterances.iter().flat_map(|u| speech[u.start..u.end].to_vec()).collect();
        rms(&loud)
    };

    let sf2 = args.get("sf2", "/usr/share/sounds/sf2/TimGM6mb.sf2");
    let midi = args.get(
        "midi",
        manifest.join("../../../../resources/net/cscott/sdr/sound/miss-sawyer.midi").to_string_lossy(),
    );
    let music = render_music(Path::new(&sf2), Path::new(&midi), seconds)?;
    let mut echo = room(&music, &mut rng);
    let gain = speech_rms / rms(&echo) / 10f32.powf(ser / 20.0);
    echo.iter_mut().for_each(|x| *x *= gain);
    let reference: Vec<f32> = music.iter().map(|x| x * gain).collect();
    let noise: Vec<f32> = (0..speech.len()).map(|_| 0.003 * (rng.unit() - 0.5)).collect();
    eprintln!(
        "{} utterances, {seconds} s of audio; speech/echo {ser} dB",
        utterances.len()
    );

    let vosk = Vosk::load(Some(Path::new(&args.get(
        "vosk-lib",
        deps().join("vosk-linux-x86_64-0.3.45/libvosk.so").to_string_lossy(),
    ))))?;
    let factory = factory(args, vosk, &cache)?;
    let modes: Vec<GrammarMode> = args
        .get("modes", "open,phrases,bigram-cover,fst")
        .split(',')
        .map(|m| GrammarMode::from_name(m).ok_or(format!("no mode {m}")))
        .collect::<Result<_, _>>()?;
    let scenes: Vec<String> = args
        .get("scenes", "quiet,music,music-aec3,music-aec3-ns,music-aec3-linear")
        .split(',')
        .map(String::from)
        .collect();
    let config = config(args)?;

    let mut scores = Vec::new();
    for scene in &scenes {
        // quiet or music, then optionally -<echo canceller>.
        let (with_music, aec) = match scene.split_once('-') {
            Some((m, aec)) => (m == "music", aec),
            None => (scene == "music", "none"),
        };
        let mic: Vec<f32> = (0..speech.len())
            .map(|i| speech[i] + noise[i] + if with_music { echo[i] } else { 0.0 })
            .collect();
        for &mode in &modes {
            let rec = factory.create(mode, &dfa, &phrases)?;
            let mut l = Listener::new(
                Config {
                    aec: aec.into(),
                    ..config.clone()
                },
                Box::new(rec),
                Some(dfa.clone()),
            )?;
            l.record = Some(Vec::with_capacity(mic.len()));
            let t = Instant::now();
            let mut events = Vec::new();
            for (m, r) in mic.chunks(160).zip(reference.chunks(160)) {
                if with_music {
                    l.push_reference(r);
                } else {
                    l.push_reference(&[0.0; 160][..r.len()]);
                }
                events.extend(l.push_mic(m));
            }
            events.extend(l.finish());
            let elapsed = t.elapsed().as_secs_f64();
            let cleaned = l.record.take().unwrap();

            if let Some(dir) = args.map.get("wav") {
                std::fs::create_dir_all(dir)?;
                let spec = hound::WavSpec {
                    channels: 1,
                    sample_rate: RATE as u32,
                    bits_per_sample: 16,
                    sample_format: hound::SampleFormat::Int,
                };
                for (name, x) in [("mic", &mic), ("cleaned", &cleaned)] {
                    let mut w = hound::WavWriter::create(Path::new(dir).join(format!("{scene}-{name}.wav")), spec)?;
                    for &s in x.iter() {
                        w.write_sample((s.clamp(-1.0, 1.0) * 32767.0) as i16)?;
                    }
                    w.finalize()?;
                }
            }

            let mut sc = Score {
                scene: scene.clone(),
                mode: mode.name().into(),
                correct: 0,
                in_grammar: 0,
                rejected: 0,
                out_of_grammar: 0,
                latencies: Vec::new(),
                early: 0,
                rtf: elapsed / seconds as f64,
                asr_ms_max: l.stats.asr_ns_max as f64 / 1e6,
                erle_db: None,
                aec_delay_ms: l.stats.aec_delay_ms,
                heard: Vec::new(),
            };
            // Echo removed in the gaps between calls, after 5 s to settle.
            if with_music && aec != "none" {
                let mut gap = vec![true; mic.len()];
                for u in &utterances {
                    gap[u.start..(u.end + RATE / 2).min(mic.len())].fill(false);
                }
                gap[..5 * RATE].fill(false);
                let pick = |x: &[f32]| -> Vec<f32> {
                    x.iter().zip(&gap).filter(|(_, g)| **g).map(|(v, _)| *v).collect()
                };
                let before = rms(&pick(&mic[..cleaned.len()]));
                let after = rms(&pick(&cleaned));
                sc.erle_db = Some(20.0 * ((before / after.max(1e-9)) as f64).log10());
            }
            for (i, u) in utterances.iter().enumerate() {
                let from = u.start as f64 / RATE as f64;
                let to = utterances.get(i + 1).map_or(f64::INFINITY, |n| n.start as f64 / RATE as f64);
                let finals: Vec<(&Option<String>, f64, bool, String, f32)> = events
                    .iter()
                    .filter_map(|e| match e {
                        Event::Final {
                            call,
                            at,
                            early,
                            alternatives,
                            ..
                        } if *at >= from && *at < to => Some((
                            call,
                            *at,
                            *early,
                            alternatives[0].text.clone(),
                            min_conf(&alternatives[0]),
                        )),
                        _ => None,
                    })
                    .collect();
                let heard = finals.iter().find(|f| f.0.is_some()).or(finals.first());
                let got = heard.and_then(|f| f.0.clone());
                let ok = got == u.expected;
                // For the table: the first call heard, sure or not.
                if let Some(f) = finals.iter().find(|f| dfa.accepts(&f.3.split(' ').collect::<Vec<_>>())) {
                    sc.heard.push((f.4, u.expected.as_ref().map(|e| *e == f.3)));
                }
                match &u.expected {
                    Some(_) => {
                        sc.in_grammar += 1;
                        if ok {
                            sc.correct += 1;
                            let f = heard.unwrap();
                            sc.latencies.push(f.1 - u.end as f64 / RATE as f64);
                            sc.early += f.2 as usize;
                        }
                    }
                    None => {
                        sc.out_of_grammar += 1;
                        sc.rejected += ok as usize;
                    }
                }
                if args.flag("verbose") && !ok {
                    let all: Vec<String> = finals.iter().map(|f| format!("{} ({:.2})", f.3, f.4)).collect();
                    println!(
                        "  {scene}/{}: said {:?}, got {:?} (heard {:?})",
                        mode.name(),
                        u.spoken,
                        got,
                        all
                    );
                }
            }
            eprintln!(
                "{scene:14} {:13} {}/{} calls, {}/{} non-calls rejected",
                mode.name(),
                sc.correct,
                sc.in_grammar,
                sc.rejected,
                sc.out_of_grammar
            );
            scores.push(sc);
        }
    }

    // How a word confidence threshold would do.
    let thresholds = [0.0, 0.5, 0.6, 0.7, 0.8, 0.9, 0.95];
    println!();
    println!(
        "Calls heard, sure or not, kept at each lowest word confidence (right / another call / not a call): {}",
        thresholds.map(|t| t.to_string()).join(", ")
    );
    println!();
    for s in &scores {
        if s.heard.iter().all(|h| h.0 == 1.0) {
            continue;
        }
        let cells: Vec<String> = thresholds
            .iter()
            .map(|&t| {
                let n = |k: Option<bool>| s.heard.iter().filter(|h| h.1 == k && h.0 >= t).count();
                format!("{}/{}/{}", n(Some(true)), n(Some(false)), n(None))
            })
            .collect();
        println!("  {:18} {:13} {}", s.scene, s.mode, cells.join("  "));
    }

    println!();
    println!("| scene | grammar | calls right | non-calls rejected | latency p50 / p90 (ms) | ended by grammar | RTF | worst ASR call (ms) | ERLE (dB) | AEC delay (ms) |");
    println!("|---|---|---|---|---|---|---|---|---|---|");
    for mut s in scores {
        let p50 = percentile(&mut s.latencies, 0.5) * 1000.0;
        let p90 = percentile(&mut s.latencies, 0.9) * 1000.0;
        println!(
            "| {} | {} | {}/{} | {}/{} | {:.0} / {:.0} | {}/{} | {:.3} | {:.1} | {} | {} |",
            s.scene,
            s.mode,
            s.correct,
            s.in_grammar,
            s.rejected,
            s.out_of_grammar,
            p50,
            p90,
            s.early,
            s.correct,
            s.rtf,
            s.asr_ms_max,
            s.erle_db.map_or("".into(), |e| format!("{e:.1}")),
            s.aec_delay_ms.map_or("".into(), |d| format!("{d:.0}")),
        );
    }
    Ok(())
}

/// A recording's labels: `(seconds, text)`, from its Audacity label track.
fn read_labels(txt: &Path) -> R<Vec<(f64, String)>> {
    let mut out = Vec::new();
    for line in std::fs::read_to_string(txt)?.lines() {
        let mut f = line.splitn(3, '\t');
        if let (Some(t), Some(_), Some(text)) = (f.next(), f.next(), f.next()) {
            out.push((t.parse()?, text.to_owned()));
        }
    }
    Ok(out)
}

/// The lowest word confidence of the best hypothesis (1 if it has none).
fn min_conf(h: &sdr_sound::asr::Hypothesis) -> f32 {
    h.word_confidence().unwrap_or(1.0)
}

fn replay(args: &Args) -> R<()> {
    let manifest = Path::new(env!("CARGO_MANIFEST_DIR"));
    let wav = PathBuf::from(args.positional.get(1).ok_or("replay needs a RECORDING.wav")?);
    let labels = read_labels(&wav.with_extension("txt"))?;
    let mut r = hound::WavReader::open(&wav)?;
    let spec = r.spec();
    if spec.channels != 3 || spec.sample_rate != RATE as u32 {
        return Err(format!("{}: want 3 channels at {RATE} Hz", wav.display()).into());
    }
    let all: Vec<f32> = r.samples::<i16>().map(|s| s.unwrap() as f32 / 32768.0).collect();
    let channel = |c: usize| -> Vec<f32> { all.iter().skip(c).step_by(3).copied().collect() };
    let aec = args.map.get("aec").cloned();
    // What we run: the cleaned channel, or the mic channel and reference.
    let (mut mic, mut reference) = match &aec {
        Some(_) => (channel(1), channel(2)),
        None => (channel(0), vec![0.0; all.len() / 3]),
    };
    let prompts: Vec<(f64, String)> = labels
        .iter()
        .filter_map(|(t, l)| l.strip_prefix("prompt: ").map(|p| (*t, p.to_owned())))
        .collect();

    // Room tone only: from each result to 0.3 s after the next prompt
    // (before anyone could answer it), joined with 10 ms crossfades.
    let gaps: usize = args.get("gaps", "0").parse()?;
    if gaps > 0 {
        let mut spans = Vec::new();
        for w in labels.windows(2) {
            if w[0].1.starts_with("heard: ") && w[1].1.starts_with("prompt: ") {
                spans.push((w[0].0 + 0.05, w[1].0 + 0.3));
            }
        }
        let fade = RATE / 100;
        let join = |x: &[f32]| -> Vec<f32> {
            let mut out: Vec<f32> = Vec::new();
            for _ in 0..gaps {
                for &(a, b) in &spans {
                    let seg = &x[(a * RATE as f64) as usize..((b * RATE as f64) as usize).min(x.len())];
                    let n = fade.min(out.len()).min(seg.len());
                    let at = out.len() - n;
                    for i in 0..n {
                        let g = i as f32 / n as f32;
                        out[at + i] = out[at + i] * (1.0 - g) + seg[i] * g;
                    }
                    out.extend_from_slice(&seg[n..]);
                }
            }
            out
        };
        mic = join(&mic);
        reference = join(&reference);
        eprintln!(
            "{} gaps, {:.1} s of room tone ({gaps} times)",
            spans.len(),
            mic.len() as f64 / RATE as f64
        );
    }

    let grammar = Grammar::load(Path::new(&args.get("grammar", default_grammar())))?;
    let phrases = grammar.phrases()?;
    let dfa = grammar.dfa()?;
    let cache = PathBuf::from(args.get("cache", manifest.join("../target/sdr-bench").to_string_lossy()));
    std::fs::create_dir_all(&cache)?;
    let vosk = Vosk::load(Some(Path::new(&args.get(
        "vosk-lib",
        deps().join("vosk-linux-x86_64-0.3.45/libvosk.so").to_string_lossy(),
    ))))?;
    let mut factory = factory(args, vosk, &cache)?;
    let nbest: i32 = args.get("nbest", "0").parse()?;
    factory.alternatives = nbest;
    factory.fst_alternatives = nbest;
    factory.words = true;
    let mode = args.get("mode", "fst");
    let mode = GrammarMode::from_name(&mode).ok_or(format!("no mode {mode}"))?;
    let mut l = Listener::new(
        Config {
            aec: aec.clone().unwrap_or("none".into()),
            ..config(args)?
        },
        Box::new(factory.create(mode, &dfa, &phrases)?),
        Some(dfa.clone()),
    )?;
    let mut events = Vec::new();
    for (m, r) in mic.chunks(160).zip(reference.chunks(160)) {
        l.push_reference(r);
        events.extend(l.push_mic(m));
    }
    events.extend(l.finish());

    // Each result against the prompt before it.
    let (mut right, mut wrong, mut unsure_right, mut unsure_wrong) = (0, 0, 0, 0);
    // How many utterances had the prompt at each rank (from 1), or not in
    // the alternatives at all (the last).
    let mut ranks = vec![0; nbest.max(1) as usize + 1];
    for e in &events {
        let Event::Final {
            alternatives,
            call,
            at,
            early,
            confidence,
        } = e
        else {
            continue;
        };
        let best = &alternatives[0];
        let prompt = if gaps > 0 {
            None
        } else {
            prompts.iter().rev().find(|p| p.0 < *at).map(|p| p.1.as_str())
        };
        // A call, sure or not.
        let heard = call.as_deref().or(dfa
            .accepts(&best.text.split(' ').collect::<Vec<_>>())
            .then_some(best.text.as_str()));
        let ok = heard.is_some() && heard == prompt;
        // The distinct alternatives, best first.
        let mut texts: Vec<String> = Vec::new();
        for h in alternatives {
            let t = h.text.split_whitespace().collect::<Vec<_>>().join(" ");
            if !texts.contains(&t) {
                texts.push(t);
            }
        }
        let rank = prompt.map(|p| texts.iter().position(|t| t == p).map_or(ranks.len(), |i| i + 1));
        if nbest > 0
            && let Some(r) = rank
        {
            let n = ranks.len();
            ranks[r.min(n) - 1] += 1;
        }
        match (heard.is_some(), call.is_some(), ok) {
            (false, ..) => {}
            (_, true, true) => right += 1,
            (_, true, false) => wrong += 1,
            (_, false, true) => unsure_right += 1,
            (_, false, false) => unsure_wrong += 1,
        }
        let words: Vec<String> = best
            .words
            .iter()
            .map(|w| format!("{}:{:.2}", w.text, w.conf.unwrap_or(f32::NAN)))
            .collect();
        let span = match (best.words.first(), best.words.last()) {
            (Some(a), Some(b)) => format!("{:.2}-{:.2}", a.start, b.end),
            _ => "".into(),
        };
        println!(
            "{at:7.2} {} {:5} {:28} min {:.2}  [{span}] {}{}",
            if heard.is_none() { " " } else if call.is_none() { "?" } else if ok { "+" } else { "!" },
            if *early { "early" } else { "" },
            call.as_deref().unwrap_or(&format!("({})", best.text)),
            confidence.unwrap_or(f32::NAN),
            words.join(" "),
            match prompt {
                Some(p) if !ok => format!("   (prompt: {p})"),
                _ => "".into(),
            },
        );
        if nbest > 0 && !ok {
            let r = match rank {
                Some(r) if r <= texts.len() => format!("prompt at {r}"),
                Some(_) => "prompt not among them".into(),
                None => "no prompt".into(),
            };
            println!("          {} alternatives, {r}: {}", texts.len(), texts.join(" | "));
        }
    }
    eprintln!(
        "calls taken: {right} right, {wrong} wrong; unsure (not taken): {unsure_right} right, {unsure_wrong} wrong"
    );
    if nbest > 0 {
        let (shown, missing) = ranks.split_at(ranks.len() - 1);
        let mut at = 0;
        let cum: Vec<String> = shown
            .iter()
            .enumerate()
            .map(|(i, n)| {
                at += n;
                format!("top {}: {at}", i + 1)
            })
            .collect();
        eprintln!(
            "utterances with a prompt: {}; prompt in {}; not among them: {}",
            at + missing[0],
            cum.join(", "),
            missing[0]
        );
    }
    Ok(())
}
