//! Speech recognizers behind one trait, so they can be swapped and compared.
//!
//! Every recognizer takes 16 kHz mono audio in -1..1, in pieces of any
//! size, and reports partial results as it goes and a final result at the
//! end of each utterance.
//!
//! - [`vosk`]: Vosk (Kaldi), loaded at run time.  Four ways to give it the
//!   grammar; see [`GrammarMode`].
//! - [`bridge`]: a recognizer that runs somewhere else, such as
//!   vosk-browser in a web page, reached through two queues.

use std::fmt;

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Hypothesis {
    pub text: String,
    /// Recognizer-specific; higher is better.
    pub confidence: f32,
    /// Each word's timing, and confidence if the recognizer gives one;
    /// empty if it gives neither.
    pub words: Vec<Word>,
}

impl Hypothesis {
    /// The lowest of the words' confidences, if the recognizer gave them.
    pub fn word_confidence(&self) -> Option<f32> {
        self.words.iter().filter_map(|w| w.conf).reduce(f32::min)
    }
}

#[derive(Clone, Debug, Default, PartialEq)]
pub struct Word {
    pub text: String,
    /// Seconds from the start of the recognizer's audio.
    pub start: f32,
    pub end: f32,
    /// 0..1 (Vosk: the word's posterior in the lattice).
    pub conf: Option<f32>,
}

#[derive(Clone, Debug, PartialEq)]
pub enum Update {
    /// Nothing new.
    None,
    /// The best guess so far for the utterance in progress.
    Partial(String),
    /// The utterance is over: best first.  Empty when it was silence.
    Final(Vec<Hypothesis>),
}

pub trait Recognizer {
    fn name(&self) -> String;
    fn accept(&mut self, audio: &[f32]) -> Update;
    /// Ends the utterance now, without waiting for silence.
    fn finish(&mut self) -> Update;
}

/// Hears nothing: for recording, and trying the sound, without a model.
pub struct Deaf;

impl Recognizer for Deaf {
    fn name(&self) -> String {
        "no recognizer".into()
    }
    fn accept(&mut self, _audio: &[f32]) -> Update {
        Update::None
    }
    fn finish(&mut self) -> Update {
        Update::None
    }
}

/// Vosk's JSON: `{"text": .., "result": [words]}`, or with
/// alternatives, `{"alternatives": [{"text": .., "confidence": ..,
/// "result": [words]}, ..]}`.  A word is `{"word", "start", "end"}`,
/// and `"conf"` without alternatives; `result` is there only with
/// `set_words`.
pub fn parse_vosk(json: &str) -> Vec<Hypothesis> {
    let v: serde_json::Value = serde_json::from_str(json).unwrap_or_default();
    let words = |r: &serde_json::Value| -> Vec<Word> {
        r.as_array()
            .into_iter()
            .flatten()
            .map(|w| Word {
                text: w["word"].as_str().unwrap_or("").to_owned(),
                start: w["start"].as_f64().unwrap_or(0.0) as f32,
                end: w["end"].as_f64().unwrap_or(0.0) as f32,
                conf: w["conf"].as_f64().map(|c| c as f32),
            })
            .collect()
    };
    let mut out = Vec::new();
    if let Some(alts) = v["alternatives"].as_array() {
        for a in alts {
            out.push(Hypothesis {
                text: a["text"].as_str().unwrap_or("").to_owned(),
                confidence: a["confidence"].as_f64().unwrap_or(0.0) as f32,
                words: words(&a["result"]),
            });
        }
    } else if let Some(t) = v["text"].as_str() {
        out.push(Hypothesis {
            text: t.to_owned(),
            confidence: 1.0,
            words: words(&v["result"]),
        });
    }
    out.retain(|h| !h.text.is_empty());
    out
}

#[derive(Debug)]
pub struct AsrError(pub String);

impl fmt::Display for AsrError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for AsrError {}

/// How the grammar reaches the recognizer.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum GrammarMode {
    /// No grammar: the model's own large vocabulary language model.
    Open,
    /// Every phrase of the grammar, as Vosk's phrase list.  Vosk turns the
    /// list into a bigram model that backs off to unigrams, so it will also
    /// hear word sequences the grammar does not have.
    Phrases,
    /// A small set of phrases with the same bigrams as `Phrases`.
    BigramCover,
    /// The grammar compiled into the model's `Gr.fst`: hears nothing but
    /// grammar phrases (and `[unk]`).
    Fst,
}

impl GrammarMode {
    pub const ALL: [GrammarMode; 4] = [
        GrammarMode::Open,
        GrammarMode::Phrases,
        GrammarMode::BigramCover,
        GrammarMode::Fst,
    ];

    pub fn name(self) -> &'static str {
        match self {
            GrammarMode::Open => "open",
            GrammarMode::Phrases => "phrases",
            GrammarMode::BigramCover => "bigram-cover",
            GrammarMode::Fst => "fst",
        }
    }

    pub fn from_name(name: &str) -> Option<GrammarMode> {
        GrammarMode::ALL.into_iter().find(|m| m.name() == name)
    }
}

pub mod bridge {
    //! A recognizer that runs elsewhere and answers asynchronously, such as
    //! vosk-browser in a web worker.  The [`Bridge`] goes into the
    //! pipeline; its [`Port`] goes to whoever talks to the real recognizer,
    //! who takes the audio out and puts the results in.
    //!
    //! `finish` can't wait for its answer, so it returns `Update::None` and
    //! the final result arrives with a later `accept`.  The pipeline is
    //! ready for that.

    use super::*;
    use std::collections::VecDeque;
    use std::sync::{Arc, Mutex};

    pub enum Request {
        Audio(Vec<f32>),
        Finish,
    }

    #[derive(Default)]
    struct Queues {
        out: Vec<Request>,
        back: VecDeque<Update>,
    }

    pub struct Bridge {
        name: String,
        q: Arc<Mutex<Queues>>,
        last_partial: String,
    }

    #[derive(Clone)]
    pub struct Port(Arc<Mutex<Queues>>);

    pub fn new(name: String) -> (Bridge, Port) {
        let q = Arc::new(Mutex::new(Queues::default()));
        (
            Bridge {
                name,
                q: q.clone(),
                last_partial: String::new(),
            },
            Port(q),
        )
    }

    impl Port {
        /// What the pipeline has sent since last time.
        pub fn take_requests(&self) -> Vec<Request> {
            std::mem::take(&mut self.0.lock().unwrap().out)
        }

        pub fn partial(&self, text: &str) {
            self.0.lock().unwrap().back.push_back(Update::Partial(text.to_owned()));
        }

        /// A final result, as Vosk's JSON (see [`parse_vosk`]).
        pub fn result(&self, json: &str) {
            self.0.lock().unwrap().back.push_back(Update::Final(parse_vosk(json)));
        }
    }

    impl Recognizer for Bridge {
        fn name(&self) -> String {
            self.name.clone()
        }

        fn accept(&mut self, audio: &[f32]) -> Update {
            let mut q = self.q.lock().unwrap();
            q.out.push(Request::Audio(audio.to_vec()));
            // One update per call, so none is lost; the rest wait.
            while let Some(u) = q.back.pop_front() {
                match u {
                    Update::Partial(t) if t == self.last_partial => continue,
                    Update::Partial(t) => {
                        self.last_partial = t.clone();
                        return Update::Partial(t);
                    }
                    other => {
                        self.last_partial.clear();
                        return other;
                    }
                }
            }
            Update::None
        }

        fn finish(&mut self) -> Update {
            self.q.lock().unwrap().out.push(Request::Finish);
            Update::None
        }
    }
}

impl GrammarMode {
    /// The phrase list (with `[unk]`) to give a Vosk recognizer in this
    /// mode, or `None` for no list (`Open`, and `Fst`, whose grammar is in
    /// the model).
    pub fn phrase_list(self, dfa: &crate::grammar::Dfa, phrases: &[Vec<String>]) -> Option<Vec<String>> {
        let list = match self {
            GrammarMode::Open | GrammarMode::Fst => return None,
            GrammarMode::Phrases => phrases.iter().map(|w| w.join(" ")).collect::<Vec<_>>(),
            GrammarMode::BigramCover => dfa.bigram_cover().iter().map(|w| w.join(" ")).collect(),
        };
        Some(list.into_iter().chain(["[unk]".to_owned()]).collect())
    }
}

#[cfg(feature = "vosk")]
pub mod vosk {
    //! Vosk through its C API, loaded with `libloading` so that nothing
    //! needs it at link time.

    use super::*;
    use crate::grammar::{Dfa, SymbolTable};
    use libloading::Library;
    use std::ffi::{c_char, c_float, c_int, c_void, CStr, CString};
    use std::path::{Path, PathBuf};
    use std::sync::{Arc, Mutex};

    type ModelNew = unsafe extern "C" fn(*const c_char) -> *mut c_void;
    type ModelFree = unsafe extern "C" fn(*mut c_void);
    type RecNewGrm = unsafe extern "C" fn(*mut c_void, c_float, *const c_char) -> *mut c_void;
    type RecNew = unsafe extern "C" fn(*mut c_void, c_float) -> *mut c_void;
    type RecFree = unsafe extern "C" fn(*mut c_void);
    type RecSetInt = unsafe extern "C" fn(*mut c_void, c_int);
    type RecAccept = unsafe extern "C" fn(*mut c_void, *const c_float, c_int) -> c_int;
    type RecResult = unsafe extern "C" fn(*mut c_void) -> *const c_char;
    type SetLogLevel = unsafe extern "C" fn(c_int);

    /// The loaded library.
    pub struct Vosk {
        _lib: Library,
        model_new: ModelNew,
        model_free: ModelFree,
        rec_new: RecNew,
        rec_new_grm: RecNewGrm,
        rec_free: RecFree,
        set_max_alternatives: RecSetInt,
        set_words: RecSetInt,
        accept_f: RecAccept,
        result: RecResult,
        partial: RecResult,
        final_result: RecResult,
    }

    impl Vosk {
        /// Loads `libvosk` from `path`, or the platform's library search
        /// path if `None`.
        pub fn load(path: Option<&Path>) -> Result<Arc<Vosk>, AsrError> {
            let name = libloading::library_filename("vosk");
            let lib = unsafe {
                match path {
                    Some(p) => Library::new(p),
                    None => Library::new(&name),
                }
            }
            .map_err(|e| AsrError(format!("loading libvosk: {e}")))?;
            unsafe {
                macro_rules! sym {
                    ($name:literal) => {
                        *lib.get($name)
                            .map_err(|e| AsrError(format!("libvosk: {e}")))?
                    };
                }
                let set_log_level: SetLogLevel = sym!(b"vosk_set_log_level\0");
                set_log_level(-1);
                Ok(Arc::new(Vosk {
                    model_new: sym!(b"vosk_model_new\0"),
                    model_free: sym!(b"vosk_model_free\0"),
                    rec_new: sym!(b"vosk_recognizer_new\0"),
                    rec_new_grm: sym!(b"vosk_recognizer_new_grm\0"),
                    rec_free: sym!(b"vosk_recognizer_free\0"),
                    set_max_alternatives: sym!(b"vosk_recognizer_set_max_alternatives\0"),
                    set_words: sym!(b"vosk_recognizer_set_words\0"),
                    accept_f: sym!(b"vosk_recognizer_accept_waveform_f\0"),
                    result: sym!(b"vosk_recognizer_result\0"),
                    partial: sym!(b"vosk_recognizer_partial_result\0"),
                    final_result: sym!(b"vosk_recognizer_final_result\0"),
                    _lib: lib,
                }))
            }
        }

        pub fn model(self: &Arc<Self>, dir: &Path) -> Result<Arc<Model>, AsrError> {
            let c = CString::new(dir.to_string_lossy().as_bytes()).unwrap();
            let ptr = unsafe { (self.model_new)(c.as_ptr()) };
            if ptr.is_null() {
                return Err(AsrError(format!("Vosk could not load {}", dir.display())));
            }
            Ok(Arc::new(Model {
                vosk: self.clone(),
                ptr,
            }))
        }
    }

    /// A loaded model; Vosk lets recognizers on any thread share it.
    pub struct Model {
        vosk: Arc<Vosk>,
        ptr: *mut c_void,
    }

    unsafe impl Send for Model {}
    unsafe impl Sync for Model {}

    impl Drop for Model {
        fn drop(&mut self) {
            unsafe { (self.vosk.model_free)(self.ptr) }
        }
    }

    pub struct VoskRecognizer {
        model: Arc<Model>,
        ptr: *mut c_void,
        name: String,
        scratch: Vec<f32>,
        last_partial: String,
    }

    // One thread at a time, which `&mut self` ensures.
    unsafe impl Send for VoskRecognizer {}

    impl VoskRecognizer {
        /// `phrases`: `None` for the model's own language model, or the
        /// phrase list.  Alternatives: N-best size (0 for just the best).
        /// `words`: each word's timing (and, with no alternatives, its
        /// confidence) in the results.
        pub fn new(
            model: Arc<Model>,
            phrases: Option<&[Vec<String>]>,
            alternatives: i32,
            words: bool,
            name: String,
        ) -> Result<VoskRecognizer, AsrError> {
            let v = &model.vosk;
            let ptr = unsafe {
                match phrases {
                    None => (v.rec_new)(model.ptr, 16000.0),
                    Some(p) => {
                        let mut list: Vec<String> = p.iter().map(|w| w.join(" ")).collect();
                        list.push("[unk]".into());
                        let json = CString::new(serde_json::to_string(&list).unwrap()).unwrap();
                        (v.rec_new_grm)(model.ptr, 16000.0, json.as_ptr())
                    }
                }
            };
            if ptr.is_null() {
                return Err(AsrError("Vosk could not create a recognizer".into()));
            }
            unsafe {
                (v.set_max_alternatives)(ptr, alternatives);
                (v.set_words)(ptr, words as c_int);
            }
            Ok(VoskRecognizer {
                model,
                ptr,
                name,
                scratch: Vec::new(),
                last_partial: String::new(),
            })
        }

        fn take(&mut self, f: RecResult) -> Update {
            let json = unsafe { CStr::from_ptr(f(self.ptr)) }.to_string_lossy().into_owned();
            self.last_partial.clear();
            Update::Final(parse_vosk(&json))
        }
    }

    impl Drop for VoskRecognizer {
        fn drop(&mut self) {
            unsafe { (self.model.vosk.rec_free)(self.ptr) }
        }
    }

    impl Recognizer for VoskRecognizer {
        fn name(&self) -> String {
            self.name.clone()
        }

        fn accept(&mut self, audio: &[f32]) -> Update {
            // Vosk wants 16-bit sample values, as floats.
            self.scratch.clear();
            self.scratch.extend(audio.iter().map(|x| x * 32767.0));
            let v = self.model.vosk.clone();
            let done = unsafe { (v.accept_f)(self.ptr, self.scratch.as_ptr(), audio.len() as c_int) };
            if done == 1 {
                return self.take(v.result);
            }
            let json = unsafe { CStr::from_ptr((v.partial)(self.ptr)) }.to_string_lossy().into_owned();
            let p: serde_json::Value = serde_json::from_str(&json).unwrap_or_default();
            let text = p["partial"].as_str().unwrap_or("");
            if text == self.last_partial {
                return Update::None;
            }
            self.last_partial = text.to_owned();
            Update::Partial(self.last_partial.clone())
        }

        fn finish(&mut self) -> Update {
            let f = self.model.vosk.final_result;
            self.take(f)
        }
    }

    /// [`Factory::unk_cost`]'s default.
    pub const UNK_COST: f32 = 8.0;
    /// [`Factory::silence_cost`]'s default.
    pub const SILENCE_COST: f32 = 0.0;

    /// Recognizers for each [`GrammarMode`], sharing models.
    pub struct Factory {
        vosk: Arc<Vosk>,
        model_dir: PathBuf,
        cache_dir: PathBuf,
        models: Mutex<Vec<(PathBuf, Arc<Model>)>>,
        /// N-best size, except in `Fst` mode, where every hypothesis is in
        /// the grammar anyway, and which gives word confidences instead.
        pub alternatives: i32,
        /// N-best size in `Fst` mode [0]: with one, Vosk gives no word
        /// confidences.  For studying how far down the right call is.
        pub fst_alternatives: i32,
        /// Word timings (and confidences) in results; always in `Fst` mode.
        pub words: bool,
        /// Cost of the `[unk]` path in `Fst` mode.
        pub unk_cost: f32,
        /// Cost of the empty path in `Fst` mode.  Without one, the decoder
        /// has to find a call (or `[unk]`) in every stretch of silence it
        /// ends, which in room tone is a call every 5 s or so.
        pub silence_cost: Option<f32>,
    }

    impl Factory {
        /// `cache_dir` holds the models made for `Fst` mode.
        pub fn new(vosk: Arc<Vosk>, model_dir: &Path, cache_dir: &Path) -> Factory {
            Factory {
                vosk,
                model_dir: model_dir.to_owned(),
                cache_dir: cache_dir.to_owned(),
                models: Mutex::new(Vec::new()),
                alternatives: 3,
                fst_alternatives: 0,
                words: false,
                unk_cost: UNK_COST,
                silence_cost: Some(SILENCE_COST),
            }
        }

        fn model(&self, dir: &Path) -> Result<Arc<Model>, AsrError> {
            let mut models = self.models.lock().unwrap();
            if let Some((_, m)) = models.iter().find(|(d, _)| d == dir) {
                return Ok(m.clone());
            }
            let m = self.vosk.model(dir)?;
            models.push((dir.to_owned(), m.clone()));
            Ok(m)
        }

        /// The `Fst` mode's model; see [`fst_model`].
        pub fn fst_model(&self, dfa: &Dfa) -> Result<PathBuf, AsrError> {
            fst_model(&self.model_dir, dfa, self.unk_cost, self.silence_cost, &self.cache_dir)
        }

        pub fn create(&self, mode: GrammarMode, dfa: &Dfa, phrases: &[Vec<String>]) -> Result<VoskRecognizer, AsrError> {
            let name = format!("vosk-{}", mode.name());
            match mode {
                GrammarMode::Open => VoskRecognizer::new(self.model(&self.model_dir)?, None, self.alternatives, self.words, name),
                GrammarMode::Phrases => {
                    VoskRecognizer::new(self.model(&self.model_dir)?, Some(phrases), self.alternatives, self.words, name)
                }
                GrammarMode::BigramCover => {
                    let cover = dfa.bigram_cover();
                    VoskRecognizer::new(self.model(&self.model_dir)?, Some(&cover), self.alternatives, self.words, name)
                }
                GrammarMode::Fst => {
                    VoskRecognizer::new(self.model(&self.fst_model(dfa)?)?, None, self.fst_alternatives, true, name)
                }
            }
        }
    }

    /// Makes (once) a copy of the lookahead model at `model_dir` whose
    /// `graph/Gr.fst` is the grammar, and returns its directory.  The big
    /// files are linked, not copied.
    pub fn fst_model(
        model_dir: &Path,
        dfa: &Dfa,
        unk_cost: f32,
        silence_cost: Option<f32>,
        cache_dir: &Path,
    ) -> Result<PathBuf, AsrError> {
        let io = |e: std::io::Error| AsrError(e.to_string());
        let gr = model_dir.join("graph/Gr.fst");
        if !model_dir.join("graph/HCLr.fst").exists() || !gr.exists() {
            return Err(AsrError(format!(
                "{} is not a lookahead model (graph/HCLr.fst and graph/Gr.fst)",
                model_dir.display()
            )));
        }
        // Name the copy after what goes into it.
        use std::hash::{Hash, Hasher};
        let mut h = std::collections::hash_map::DefaultHasher::new();
        model_dir.hash(&mut h);
        format!("{dfa:?}").hash(&mut h);
        unk_cost.to_bits().hash(&mut h);
        silence_cost.map(f32::to_bits).hash(&mut h);
        let dir = cache_dir.join(format!("vosk-fst-{:016x}", h.finish()));
        if dir.join("graph/Gr.fst").exists() {
            return Ok(dir);
        }
        let tmp = cache_dir.join(format!("vosk-fst-tmp-{}", std::process::id()));
        let _ = std::fs::remove_dir_all(&tmp);
        std::fs::create_dir_all(tmp.join("graph")).map_err(io)?;
        for entry in std::fs::read_dir(model_dir).map_err(io)? {
            let entry = entry.map_err(io)?;
            if entry.file_name() != "graph" {
                link(&entry.path(), &tmp.join(entry.file_name())).map_err(io)?;
            }
        }
        for entry in std::fs::read_dir(model_dir.join("graph")).map_err(io)? {
            let entry = entry.map_err(io)?;
            if entry.file_name() != "Gr.fst" {
                link(&entry.path(), &tmp.join("graph").join(entry.file_name())).map_err(io)?;
            }
        }
        let symbols = SymbolTable::from_openfst(&gr).map_err(|e| AsrError(e.0))?;
        // Our Gr.fst carries no symbol table, so Vosk reads words.txt.
        std::fs::write(tmp.join("graph/words.txt"), symbols.to_text()).map_err(io)?;
        let missing = dfa
            .to_openfst(&symbols, Some(("[unk]", unk_cost)), silence_cost, &tmp.join("graph/Gr.fst"))
            .map_err(|e| AsrError(e.0))?;
        if !missing.is_empty() {
            return Err(AsrError(format!("words not in the model: {}", missing.join(", "))));
        }
        std::fs::rename(&tmp, &dir).map_err(io)?;
        Ok(dir)
    }

    fn link(from: &Path, to: &Path) -> std::io::Result<()> {
        #[cfg(unix)]
        {
            std::os::unix::fs::symlink(std::fs::canonicalize(from)?, to)
        }
        #[cfg(not(unix))]
        {
            if from.is_dir() {
                std::fs::create_dir_all(to)?;
                for e in std::fs::read_dir(from)? {
                    let e = e?;
                    link(&e.path(), &to.join(e.file_name()))?;
                }
                Ok(())
            } else {
                std::fs::copy(from, to).map(|_| ())
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_vosks_results() {
        let words = parse_vosk(
            r#"{"result": [{"conf": 0.5, "end": 1.2, "start": 0.9, "word": "heads"},
                           {"conf": 1.0, "end": 1.5, "start": 1.2, "word": "zoom"}],
                "text": "heads zoom"}"#,
        );
        assert_eq!(words.len(), 1);
        assert_eq!(words[0].text, "heads zoom");
        assert_eq!(words[0].words[0].start, 0.9);
        assert_eq!(words[0].word_confidence(), Some(0.5));

        let alts = parse_vosk(
            r#"{"alternatives": [{"confidence": 61.4, "text": "heads zoom"},
                                 {"confidence": 58.0, "text": "sides zoom"}]}"#,
        );
        let got: Vec<(&str, f32, Option<f32>)> =
            alts.iter().map(|h| (h.text.as_str(), h.confidence, h.word_confidence())).collect();
        assert_eq!(got, [("heads zoom", 61.4, None), ("sides zoom", 58.0, None)]);

        assert_eq!(parse_vosk(r#"{"text": ""}"#), []);
    }
}
