//! The demo's call sequences (../sequences.txt) are all in its grammar.

use sdr_sound::grammar::Grammar;
use std::path::Path;

#[test]
fn every_call_in_a_sequence_is_in_the_grammar() {
    let top = Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
    let grammar = Grammar::parse(&std::fs::read_to_string(top.join("calls.gram")).unwrap()).unwrap();
    let dfa = grammar.dfa().unwrap();
    let text = std::fs::read_to_string(top.join("sequences.txt")).unwrap();
    let (mut sequences, mut calls, mut missing) = (0, 0, Vec::new());
    for line in text.lines() {
        let line = line.split('#').next().unwrap().trim();
        if line.starts_with('=') {
            sequences += 1;
        } else if !line.is_empty() {
            calls += 1;
            if !dfa.accepts(&line.split_whitespace().collect::<Vec<_>>()) {
                missing.push(line);
            }
        }
    }
    assert_eq!(missing, Vec::<&str>::new());
    assert_eq!((sequences, calls), (2, 48));
}
