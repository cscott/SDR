//! A small JSGF-like grammar of calls, and the forms a recognizer can take
//! it in.
//!
//! ```text
//! # A comment.
//! <call> = [<who>] <move> ;
//! <who>  = heads | sides ;
//! <move> = square thru [<n>] | do sa do ;
//! <n>    = two | three | four ;
//! ```
//!
//! `|` separates alternatives, `[ ]` is optional, `( )` groups, `<name>`
//! refers to a rule.  Rules may not refer to themselves, even indirectly,
//! so the language is finite.  The top rule is `<call>`.
//!
//! From one grammar this module builds:
//!
//! - [`Grammar::phrases`]: every sentence.  This is what Vosk's "grammar"
//!   argument takes.
//! - [`Dfa::bigram_cover`]: a few sentences that between them contain every
//!   word pair (and every first and last word) the grammar allows.  Vosk
//!   turns its phrase list into a bigram model anyway, so these give it the
//!   same set of bigrams from far fewer sentences.
//! - [`Dfa::to_openfst`]: the grammar as a word acceptor in OpenFst's
//!   binary format, to replace a model's `Gr.fst`.  Unlike the two above,
//!   it accepts *only* the grammar's sentences.
//! - [`Dfa::status`]: whether some words are a whole call, a call that may
//!   still go on, or not a call: for ending an utterance as soon as it can
//!   only be one thing.

use std::collections::{BTreeMap, BTreeSet, HashMap, VecDeque};
use std::fmt;
use std::path::Path;

#[derive(Debug)]
pub struct GrammarError(pub String);

impl fmt::Display for GrammarError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.write_str(&self.0)
    }
}

impl std::error::Error for GrammarError {}

fn err<T>(msg: impl Into<String>) -> Result<T, GrammarError> {
    Err(GrammarError(msg.into()))
}

#[derive(Clone, Debug)]
enum Expr {
    Word(String),
    Ref(String),
    Optional(Box<Expr>),
    Seq(Vec<Expr>),
    Alt(Vec<Expr>),
}

#[derive(Clone, Debug)]
pub struct Grammar {
    rules: BTreeMap<String, Expr>,
}

/// Refuse grammars with more sentences than this.
const MAX_PHRASES: usize = 200_000;

#[derive(Clone, Debug, PartialEq)]
enum Tok {
    Word(String),
    Ref(String),
    Sym(char),
}

fn tokenize(src: &str) -> Result<Vec<Tok>, GrammarError> {
    let mut toks = Vec::new();
    for line in src.lines() {
        let line = line.split('#').next().unwrap();
        let line = line.split("//").next().unwrap();
        let mut chars = line.chars().peekable();
        while let Some(&c) = chars.peek() {
            if c.is_whitespace() {
                chars.next();
            } else if c == '<' {
                chars.next();
                let name: String = chars.by_ref().take_while(|&c| c != '>').collect();
                toks.push(Tok::Ref(name));
            } else if "=|[]();".contains(c) {
                chars.next();
                toks.push(Tok::Sym(c));
            } else {
                let mut w = String::new();
                while let Some(&c) = chars.peek() {
                    if c.is_whitespace() || "<=|[]();".contains(c) {
                        break;
                    }
                    w.push(c);
                    chars.next();
                }
                toks.push(Tok::Word(w));
            }
        }
    }
    Ok(toks)
}

struct Parser {
    toks: Vec<Tok>,
    pos: usize,
}

impl Parser {
    fn peek(&self) -> Option<&Tok> {
        self.toks.get(self.pos)
    }

    fn expect(&mut self, c: char) -> Result<(), GrammarError> {
        match self.toks.get(self.pos) {
            Some(Tok::Sym(s)) if *s == c => {
                self.pos += 1;
                Ok(())
            }
            other => err(format!("expected '{c}', found {other:?}")),
        }
    }

    fn alt(&mut self) -> Result<Expr, GrammarError> {
        let mut alts = vec![self.seq()?];
        while self.peek() == Some(&Tok::Sym('|')) {
            self.pos += 1;
            alts.push(self.seq()?);
        }
        Ok(if alts.len() == 1 { alts.pop().unwrap() } else { Expr::Alt(alts) })
    }

    fn seq(&mut self) -> Result<Expr, GrammarError> {
        let mut items = Vec::new();
        loop {
            match self.peek().cloned() {
                Some(Tok::Word(w)) => {
                    self.pos += 1;
                    items.push(Expr::Word(w));
                }
                Some(Tok::Ref(r)) => {
                    self.pos += 1;
                    items.push(Expr::Ref(r));
                }
                Some(Tok::Sym('[')) => {
                    self.pos += 1;
                    let e = self.alt()?;
                    self.expect(']')?;
                    items.push(Expr::Optional(Box::new(e)));
                }
                Some(Tok::Sym('(')) => {
                    self.pos += 1;
                    let e = self.alt()?;
                    self.expect(')')?;
                    items.push(e);
                }
                _ => break,
            }
        }
        if items.is_empty() {
            return err(format!("empty expansion at token {}", self.pos));
        }
        Ok(if items.len() == 1 { items.pop().unwrap() } else { Expr::Seq(items) })
    }
}

impl Grammar {
    pub const TOP: &'static str = "call";

    pub fn parse(src: &str) -> Result<Grammar, GrammarError> {
        let mut p = Parser {
            toks: tokenize(src)?,
            pos: 0,
        };
        let mut rules = BTreeMap::new();
        while let Some(t) = p.peek().cloned() {
            let Tok::Ref(name) = t else {
                return err(format!("expected a rule name, found {t:?}"));
            };
            p.pos += 1;
            p.expect('=')?;
            let e = p.alt()?;
            p.expect(';')?;
            if rules.insert(name.clone(), e).is_some() {
                return err(format!("<{name}> is defined twice"));
            }
        }
        let g = Grammar { rules };
        if !g.rules.contains_key(Self::TOP) {
            return err("no <call> rule");
        }
        g.check_refs(Self::TOP, &mut Vec::new())?;
        Ok(g)
    }

    pub fn load(path: &Path) -> Result<Grammar, GrammarError> {
        let src = std::fs::read_to_string(path)
            .map_err(|e| GrammarError(format!("{}: {e}", path.display())))?;
        Grammar::parse(&src)
    }

    fn check_refs(&self, name: &str, stack: &mut Vec<String>) -> Result<(), GrammarError> {
        if stack.iter().any(|s| s == name) {
            return err(format!("<{name}> refers to itself ({})", stack.join(" > ")));
        }
        let Some(e) = self.rules.get(name) else {
            return err(format!("<{name}> is not defined"));
        };
        stack.push(name.to_owned());
        let mut refs = Vec::new();
        collect_refs(e, &mut refs);
        for r in refs {
            self.check_refs(&r, stack)?;
        }
        stack.pop();
        Ok(())
    }

    /// Every sentence of the grammar, as words, sorted and without
    /// duplicates.
    pub fn phrases(&self) -> Result<Vec<Vec<String>>, GrammarError> {
        let mut memo = HashMap::new();
        let mut v = self.expand(&self.rules[Self::TOP], &mut memo)?;
        v.sort();
        v.dedup();
        Ok(v)
    }

    fn expand(
        &self,
        e: &Expr,
        memo: &mut HashMap<String, Vec<Vec<String>>>,
    ) -> Result<Vec<Vec<String>>, GrammarError> {
        Ok(match e {
            Expr::Word(w) => vec![vec![w.clone()]],
            Expr::Ref(r) => {
                if let Some(v) = memo.get(r) {
                    return Ok(v.clone());
                }
                let v = self.expand(&self.rules[r], memo)?;
                memo.insert(r.clone(), v.clone());
                v
            }
            Expr::Optional(e) => {
                let mut v = vec![vec![]];
                v.extend(self.expand(e, memo)?);
                v
            }
            Expr::Alt(alts) => {
                let mut v = Vec::new();
                for a in alts {
                    v.extend(self.expand(a, memo)?);
                }
                v
            }
            Expr::Seq(items) => {
                let mut acc: Vec<Vec<String>> = vec![vec![]];
                for item in items {
                    let tails = self.expand(item, memo)?;
                    if acc.len() * tails.len() > MAX_PHRASES {
                        return err(format!("more than {MAX_PHRASES} phrases"));
                    }
                    acc = acc
                        .iter()
                        .flat_map(|head| {
                            tails.iter().map(move |tail| {
                                let mut p = head.clone();
                                p.extend(tail.iter().cloned());
                                p
                            })
                        })
                        .collect();
                }
                acc
            }
        })
    }

    /// Every word the grammar uses.
    pub fn words(&self) -> BTreeSet<String> {
        fn walk(e: &Expr, out: &mut BTreeSet<String>) {
            match e {
                Expr::Word(w) => {
                    out.insert(w.clone());
                }
                Expr::Ref(_) => {}
                Expr::Optional(e) => walk(e, out),
                Expr::Seq(v) | Expr::Alt(v) => v.iter().for_each(|e| walk(e, out)),
            }
        }
        let mut out = BTreeSet::new();
        self.rules.values().for_each(|e| walk(e, &mut out));
        out
    }

    pub fn dfa(&self) -> Result<Dfa, GrammarError> {
        Ok(Dfa::from_phrases(&self.phrases()?))
    }
}

fn collect_refs(e: &Expr, out: &mut Vec<String>) {
    match e {
        Expr::Word(_) => {}
        Expr::Ref(r) => out.push(r.clone()),
        Expr::Optional(e) => collect_refs(e, out),
        Expr::Seq(v) | Expr::Alt(v) => v.iter().for_each(|e| collect_refs(e, out)),
    }
}

/// The grammar as a minimal deterministic automaton over words.
#[derive(Clone, Debug)]
pub struct Dfa {
    /// Word labels, 0-based (index into `words`).
    pub words: Vec<String>,
    pub states: Vec<DfaState>,
    pub start: usize,
}

#[derive(Clone, Debug, Default, PartialEq, Eq, Hash)]
pub struct DfaState {
    pub is_final: bool,
    /// (word, next state), sorted by word.
    pub arcs: Vec<(usize, usize)>,
}

/// Where a sequence of words stands, for ending an utterance early.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Status {
    /// Not the start of any call.
    NoMatch,
    /// The start of a call, but not a call yet.
    Prefix,
    /// A call that could also go on into a longer call ("square thru" of
    /// "square thru four").
    Extendable,
    /// A call, and the start of no other: nothing more can follow.
    Complete,
}

impl Dfa {
    /// Builds the trie of `phrases`, then merges equivalent states
    /// bottom-up (the language is finite, so the trie is acyclic and this
    /// gives the minimal automaton).
    pub fn from_phrases(phrases: &[Vec<String>]) -> Dfa {
        let words: Vec<String> = phrases
            .iter()
            .flatten()
            .cloned()
            .collect::<BTreeSet<_>>()
            .into_iter()
            .collect();
        let index: HashMap<&str, usize> =
            words.iter().enumerate().map(|(i, w)| (w.as_str(), i)).collect();

        let mut trie = vec![DfaState::default()];
        for p in phrases {
            let mut s = 0;
            for w in p {
                let label = index[w.as_str()];
                s = match trie[s].arcs.iter().find(|a| a.0 == label) {
                    Some(&(_, t)) => t,
                    None => {
                        trie.push(DfaState::default());
                        let t = trie.len() - 1;
                        trie[s].arcs.push((label, t));
                        t
                    }
                };
            }
            trie[s].is_final = true;
        }

        // Children have higher numbers than parents in the trie, so
        // walking backwards visits every child first.
        let mut canon: HashMap<DfaState, usize> = HashMap::new();
        let mut states: Vec<DfaState> = Vec::new();
        let mut map = vec![0; trie.len()];
        for s in (0..trie.len()).rev() {
            let mut st = DfaState {
                is_final: trie[s].is_final,
                arcs: trie[s].arcs.iter().map(|&(l, t)| (l, map[t])).collect(),
            };
            st.arcs.sort();
            map[s] = *canon.entry(st.clone()).or_insert_with(|| {
                states.push(st);
                states.len() - 1
            });
        }
        Dfa {
            words,
            start: map[0],
            states,
        }
    }

    pub fn num_arcs(&self) -> usize {
        self.states.iter().map(|s| s.arcs.len()).sum()
    }

    pub fn word_index(&self, w: &str) -> Option<usize> {
        self.words.binary_search_by(|x| x.as_str().cmp(w)).ok()
    }

    fn step(&self, s: usize, label: usize) -> Option<usize> {
        let arcs = &self.states[s].arcs;
        arcs.binary_search_by_key(&label, |a| a.0).ok().map(|i| arcs[i].1)
    }

    pub fn status<S: AsRef<str>>(&self, words: &[S]) -> Status {
        let mut s = self.start;
        for w in words {
            match self.word_index(w.as_ref()).and_then(|l| self.step(s, l)) {
                Some(t) => s = t,
                None => return Status::NoMatch,
            }
        }
        let st = &self.states[s];
        match (st.is_final, st.arcs.is_empty()) {
            (false, _) => Status::Prefix,
            (true, false) => Status::Extendable,
            (true, true) => Status::Complete,
        }
    }

    pub fn accepts<S: AsRef<str>>(&self, words: &[S]) -> bool {
        matches!(self.status(words), Status::Extendable | Status::Complete)
    }

    /// Shortest word sequence from the start to each state.
    fn shortest_prefixes(&self) -> Vec<Option<Vec<usize>>> {
        let mut best: Vec<Option<Vec<usize>>> = vec![None; self.states.len()];
        best[self.start] = Some(vec![]);
        let mut queue = VecDeque::from([self.start]);
        while let Some(s) = queue.pop_front() {
            for &(l, t) in &self.states[s].arcs {
                if best[t].is_none() {
                    let mut p = best[s].clone().unwrap();
                    p.push(l);
                    best[t] = Some(p);
                    queue.push_back(t);
                }
            }
        }
        best
    }

    /// Shortest word sequence from each state to a final state.
    fn shortest_suffixes(&self) -> Vec<Option<Vec<usize>>> {
        let mut preds: Vec<Vec<(usize, usize)>> = vec![vec![]; self.states.len()];
        for (s, st) in self.states.iter().enumerate() {
            for &(l, t) in &st.arcs {
                preds[t].push((l, s));
            }
        }
        let mut best: Vec<Option<Vec<usize>>> = vec![None; self.states.len()];
        let mut queue = VecDeque::new();
        for (s, st) in self.states.iter().enumerate() {
            if st.is_final {
                best[s] = Some(vec![]);
                queue.push_back(s);
            }
        }
        while let Some(t) = queue.pop_front() {
            for &(l, s) in &preds[t] {
                if best[s].is_none() {
                    let mut p = vec![l];
                    p.extend(best[t].as_ref().unwrap());
                    best[s] = Some(p);
                    queue.push_back(s);
                }
            }
        }
        best
    }

    /// Every pair of words that can be adjacent in a call, with `None`
    /// standing for the start or end of the call (`<s>` and `</s>`).
    pub fn bigrams(&self) -> BTreeSet<(Option<usize>, Option<usize>)> {
        let mut into: Vec<BTreeSet<Option<usize>>> = vec![BTreeSet::new(); self.states.len()];
        into[self.start].insert(None);
        for st in &self.states {
            for &(l, t) in &st.arcs {
                into[t].insert(Some(l));
            }
        }
        let mut out = BTreeSet::new();
        for (s, st) in self.states.iter().enumerate() {
            let mut next: Vec<Option<usize>> = st.arcs.iter().map(|a| Some(a.0)).collect();
            if st.is_final {
                next.push(None);
            }
            for &a in &into[s] {
                for &b in &next {
                    out.insert((a, b));
                }
            }
        }
        out
    }

    /// A set of calls that contains every bigram of [`Self::bigrams`]: for
    /// each bigram not yet covered, the shortest call through it.
    ///
    /// Vosk counts `<s>` and `</s>` once per phrase, so these must be whole
    /// calls; a bare word pair would teach it that calls start and end
    /// anywhere.
    pub fn bigram_cover(&self) -> Vec<Vec<String>> {
        let pre = self.shortest_prefixes();
        let suf = self.shortest_suffixes();
        let mut covered = BTreeSet::new();
        let mut out = Vec::new();
        let mut add = |sentence: Vec<usize>, covered: &mut BTreeSet<_>| {
            let mut prev = None;
            for w in sentence.iter().map(|&w| Some(w)).chain([None]) {
                covered.insert((prev, w));
                prev = w;
            }
            out.push(sentence);
        };
        // A shortest route into each state through each of its incoming
        // words, then each way on.
        let mut ins: Vec<Vec<(usize, usize)>> = vec![vec![]; self.states.len()];
        for (s, st) in self.states.iter().enumerate() {
            for &(l, t) in &st.arcs {
                ins[t].push((l, s));
            }
        }
        for (s, st) in self.states.iter().enumerate() {
            let mut routes_in: Vec<Vec<usize>> = Vec::new();
            if s == self.start {
                routes_in.push(vec![]);
            }
            let mut by_label: BTreeMap<usize, Vec<usize>> = BTreeMap::new();
            for &(l, p) in &ins[s] {
                let mut r = pre[p].clone().unwrap();
                r.push(l);
                let e = by_label.entry(l).or_insert_with(|| r.clone());
                if r.len() < e.len() {
                    *e = r;
                }
            }
            routes_in.extend(by_label.into_values());
            for r in &routes_in {
                let a = r.last().copied();
                if st.is_final && !covered.contains(&(a, None)) {
                    add(r.clone(), &mut covered);
                }
                for &(l, t) in &st.arcs {
                    if !covered.contains(&(a, Some(l))) {
                        let mut sentence = r.clone();
                        sentence.push(l);
                        sentence.extend(suf[t].as_ref().unwrap());
                        add(sentence, &mut covered);
                    }
                }
            }
        }
        out.into_iter()
            .map(|s| s.into_iter().map(|l| self.words[l].clone()).collect())
            .collect()
    }

    /// The grammar as a weighted acceptor over `symbols` (the model's word
    /// ids), each state's choices equally likely, plus a one-word path
    /// through `garbage` (normally `[unk]`) if given, with cost
    /// `garbage_cost`, to soak up speech that is not a call, and if
    /// `empty` is given, the empty sentence with that cost, for silence.
    ///
    /// Returns the words `symbols` lacks; they are left out.
    pub fn to_openfst(
        &self,
        symbols: &SymbolTable,
        garbage: Option<(&str, f32)>,
        empty: Option<f32>,
        path: &Path,
    ) -> Result<Vec<String>, GrammarError> {
        use rustfst::prelude::*;
        let mut missing = Vec::new();
        let ids: Vec<Option<u32>> = self
            .words
            .iter()
            .map(|w| {
                let id = symbols.find(w);
                if id.is_none() {
                    missing.push(w.clone());
                }
                id
            })
            .collect();
        let mut fst: VectorFst<TropicalWeight> = VectorFst::new();
        for _ in &self.states {
            fst.add_state();
        }
        fn e(e: impl fmt::Display) -> GrammarError {
            GrammarError(e.to_string())
        }
        fst.set_start(self.start as u32).map_err(e)?;
        for (s, st) in self.states.iter().enumerate() {
            let mut choices = st.arcs.iter().filter(|a| ids[a.0].is_some()).count();
            if st.is_final {
                choices += 1;
            }
            let extra = s == self.start && garbage.is_some();
            let cost = if choices == 0 { 0.0 } else { (choices as f32).ln() };
            if st.is_final {
                fst.set_final(s as u32, cost).map_err(e)?;
            } else if s == self.start
                && let Some(c) = empty
            {
                fst.set_final(s as u32, c).map_err(e)?;
            }
            for &(l, t) in &st.arcs {
                if let Some(id) = ids[l] {
                    fst.add_tr(s as u32, Tr::new(id, id, cost, t as u32)).map_err(e)?;
                }
            }
            if extra {
                let (word, g_cost) = garbage.unwrap();
                let id = symbols
                    .find(word)
                    .ok_or_else(|| GrammarError(format!("no '{word}' in the model")))?;
                let f = fst.add_state();
                fst.set_final(f, 0.0).map_err(e)?;
                fst.add_tr(s as u32, Tr::new(id, id, g_cost, f)).map_err(e)?;
            }
        }
        tr_sort(&mut fst, ILabelCompare {});
        fst.write(path).map_err(e)?;
        Ok(missing)
    }
}

/// A Kaldi/OpenFst word symbol table.
#[derive(Clone, Debug, Default)]
pub struct SymbolTable {
    pub by_word: HashMap<String, u32>,
}

impl SymbolTable {
    pub fn find(&self, w: &str) -> Option<u32> {
        self.by_word.get(w).copied()
    }

    /// Reads the output symbol table embedded in an OpenFst binary file
    /// (Vosk's lookahead models keep their words in `graph/Gr.fst`, with no
    /// `words.txt`).  Only the header is read.
    pub fn from_openfst(path: &Path) -> Result<SymbolTable, GrammarError> {
        use std::io::Read;
        let io = |e: std::io::Error| GrammarError(format!("{}: {e}", path.display()));
        let mut f = std::io::BufReader::new(std::fs::File::open(path).map_err(io)?);
        let mut buf = [0u8; 8];
        let mut i32_ = |f: &mut dyn Read| -> Result<i32, GrammarError> {
            f.read_exact(&mut buf[..4]).map_err(io)?;
            Ok(i32::from_le_bytes(buf[..4].try_into().unwrap()))
        };
        let i64_ = |f: &mut dyn Read| -> Result<i64, GrammarError> {
            let mut b = [0u8; 8];
            f.read_exact(&mut b).map_err(io)?;
            Ok(i64::from_le_bytes(b))
        };
        let string = |f: &mut dyn Read, n: i32| -> Result<String, GrammarError> {
            let mut b = vec![0u8; n as usize];
            f.read_exact(&mut b).map_err(io)?;
            Ok(String::from_utf8_lossy(&b).into_owned())
        };
        if i32_(&mut f)? != 2125659606 {
            return err(format!("{}: not an OpenFst file", path.display()));
        }
        let n = i32_(&mut f)?;
        let _fst_type = string(&mut f, n)?;
        let n = i32_(&mut f)?;
        let _arc_type = string(&mut f, n)?;
        let _version = i32_(&mut f)?;
        let flags = i32_(&mut f)?;
        let _props = i64_(&mut f)?;
        let _start = i64_(&mut f)?;
        let _nstates = i64_(&mut f)?;
        let _narcs = i64_(&mut f)?;
        const HAS_ISYMBOLS: i32 = 1;
        const HAS_OSYMBOLS: i32 = 2;
        let mut read_table = |f: &mut dyn Read| -> Result<SymbolTable, GrammarError> {
            if i32_(f)? != 2125658996 {
                return err("bad symbol table");
            }
            let n = i32_(f)?;
            let _name = string(f, n)?;
            let _available = i64_(f)?;
            let size = i64_(f)?;
            let mut by_word = HashMap::with_capacity(size as usize);
            for _ in 0..size {
                let n = i32_(f)?;
                let w = string(f, n)?;
                let id = i64_(f)?;
                by_word.insert(w, id as u32);
            }
            Ok(SymbolTable { by_word })
        };
        let mut table = None;
        if flags & HAS_ISYMBOLS != 0 {
            table = Some(read_table(&mut f)?);
        }
        if flags & HAS_OSYMBOLS != 0 {
            table = Some(read_table(&mut f)?);
        }
        table.ok_or_else(|| GrammarError(format!("{}: no symbol table", path.display())))
    }

    /// In Kaldi's `words.txt` format.
    pub fn to_text(&self) -> String {
        let mut v: Vec<(&String, &u32)> = self.by_word.iter().collect();
        v.sort_by_key(|e| *e.1);
        v.iter().map(|(w, id)| format!("{w} {id}\n")).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const G: &str = "
        # who does it
        <call> = [<who>] <move> ;
        <who> = heads | sides ;
        <move> = square thru [<n>] | do sa do | swing thru ;   // the moves
        <n> = two | three | four ;
    ";

    fn words(s: &str) -> Vec<String> {
        s.split(' ').map(String::from).collect()
    }

    #[test]
    fn expands_every_phrase() {
        let g = Grammar::parse(G).unwrap();
        let p = g.phrases().unwrap();
        // (1 + 2 who) * (4 square thru + do sa do + swing thru)
        assert_eq!(p.len(), 3 * 6);
        assert!(p.contains(&words("heads square thru four")));
        assert!(p.contains(&words("do sa do")));
        assert_eq!(g.words().len(), 10);
    }

    #[test]
    fn rejects_recursion_and_undefined_rules() {
        assert!(Grammar::parse("<call> = a <call> ;").is_err());
        assert!(Grammar::parse("<call> = <x> ; <x> = <call> ;").is_err());
        assert!(Grammar::parse("<call> = <x> ;").is_err());
        assert!(Grammar::parse("<x> = a ;").is_err());
    }

    #[test]
    fn dfa_is_minimal_and_knows_complete_calls() {
        let g = Grammar::parse(G).unwrap();
        let d = g.dfa().unwrap();
        // start, after who, after square, after square thru (final),
        // after do, after do sa, after swing, and the shared final state.
        assert_eq!(d.states.len(), 8, "{d:?}");
        for p in g.phrases().unwrap() {
            assert!(d.accepts(&p));
        }
        assert_eq!(d.status(&words("heads square")), Status::Prefix);
        assert_eq!(d.status(&words("heads square thru")), Status::Extendable);
        assert_eq!(d.status(&words("heads square thru two")), Status::Complete);
        assert_eq!(d.status(&words("do sa do")), Status::Complete);
        assert_eq!(d.status(&words("heads heads")), Status::NoMatch);
        assert_eq!(d.status(&words("allemande")), Status::NoMatch);
    }

    #[test]
    fn bigram_cover_has_every_bigram_and_only_real_calls() {
        let g = Grammar::parse(G).unwrap();
        let d = g.dfa().unwrap();
        let cover = d.bigram_cover();
        let mut seen = BTreeSet::new();
        for s in &cover {
            assert!(d.accepts(s), "{s:?}");
            let ids: Vec<usize> = s.iter().map(|w| d.word_index(w).unwrap()).collect();
            let mut prev = None;
            for w in ids.iter().map(|&i| Some(i)).chain([None]) {
                seen.insert((prev, w));
                prev = w;
            }
        }
        assert_eq!(seen, d.bigrams());
        assert!(cover.len() < g.phrases().unwrap().len(), "{cover:?}");
    }

    #[test]
    fn writes_an_openfst_acceptor() {
        let g = Grammar::parse(G).unwrap();
        let d = g.dfa().unwrap();
        let mut syms = super::SymbolTable::default();
        for (i, w) in ["<eps>", "heads", "sides", "square", "thru", "two", "three", "four", "do", "sa", "swing", "[unk]"]
            .iter()
            .enumerate()
        {
            syms.by_word.insert(w.to_string(), i as u32);
        }
        let dir = std::env::temp_dir().join(format!("sdr-grammar-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let path = dir.join("G.fst");
        let missing = d.to_openfst(&syms, Some(("[unk]", 5.0)), None, &path).unwrap();
        assert!(missing.is_empty(), "{missing:?}");

        use rustfst::prelude::{ExpandedFst, SerializableFst, TropicalWeight, VectorFst};
        let fst = VectorFst::<TropicalWeight>::read(&path).unwrap();
        assert_eq!(fst.num_states(), d.states.len() + 1);
        let bytes = std::fs::read(&path).unwrap();
        // OpenFst's magic number, then the "vector" type name.
        assert_eq!(&bytes[..4], &2125659606i32.to_le_bytes());
        assert_eq!(&bytes[8..14], b"vector");

        // With a path for silence: the start state is final.
        use rustfst::prelude::{CoreFst, Semiring};
        assert!(!fst.is_final(d.start as u32).unwrap());
        d.to_openfst(&syms, Some(("[unk]", 5.0)), Some(1.5), &path).unwrap();
        let fst = VectorFst::<TropicalWeight>::read(&path).unwrap();
        assert_eq!(fst.final_weight(d.start as u32).unwrap(), Some(TropicalWeight::new(1.5)));
        std::fs::remove_dir_all(dir).unwrap();
    }
}
