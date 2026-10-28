# Rust doctests with inline snapshots (PoC)

Question: if SDR's jdoctests become Rust doctests, can the expected output
(formation diagrams especially) stay readable, and can a tool rewrite it in
place when the engine's output changes, the way `cargo insta review`
rewrites snapshots in ordinary tests?

`src/lib.rs` ports just enough of `Formation` to translate a few real
jdoctests, in three styles:

| Doctest | Style |
|---|---|
| `Formation::only_selected` | `insta` inline snapshots, line-by-line translation of the Java doctest (shown alongside) |
| `Formation::to_string_diagram_with_prefix` | `insta`, `\|`-prefixed diagram |
| `Formation::squared_set` | `expect-test` |
| `Formation::to_string_diagram` | plain `assert_eq!` + `indoc!` |
| `tests::heads_diagram` (`#[test]`, not a doctest) | `insta`: control |

`poc.sh` copies the crate, blanks one kind of snapshot, runs that tool's
update mode, and diffs against the committed source.

```
cargo install --locked cargo-insta
cargo test
./poc.sh
```

## Results (Rust 1.96, edition 2024, insta 1.49, expect-test 1.5)

| Experiment | Result |
|---|---|
| `insta` in `#[test]`, `cargo insta test --accept` | Rewritten in place, source restored exactly. |
| `insta` in a doctest, `cargo test --doc` | Fails with a readable line diff of the new output. |
| `insta` in a doctest, `cargo insta test --accept` | **Not rewritten.**  The doctest *passes*, and cargo-insta reports "no snapshots to review". |
| `expect-test` in a doctest, `UPDATE_EXPECT=1 cargo test --doc` | **Not rewritten**, and the doctest *passes*. |

So inline snapshots work as *assertions* in doctests (readable expected
text, good diffs) but not as *auto-updating* ones.  Worse, both tools'
update modes silently pass a doctest whose expected text is wrong.

Why: rustdoc compiles each doctest as its own snippet, so `line!()` is
relative to the snippet (insta reports "failed in line 10" for a doctest
at line 207 of `lib.rs`).  The tools can't find the text to rewrite.

## Indentation

Both `insta` and `expect-test` strip indentation that every line shares.
A diagram whose rows all shift by the same amount still passes (checked by
hand: moving the heads-only diagram 5 columns still passed).  SDR already
avoids this: `Formation.toStringDiagram(prefix)` (2009, `acf0e25c`) and the
transcript output (`PMSD.java`) put `|` at the start of each line, which
also keeps empty rows free of trailing whitespace.  The port should keep
doing that.

## What this means for a Rust port

- Doctests with inline snapshots read well, very close to jdoctest; but
  updating expected output is copy-from-the-diff by hand.
- Tests that need bulk updates belong in `#[test]` functions (same file,
  `mod tests`) or in data-driven transcript files with our own `--bless`
  mode, which the transcript tests are already shaped for.
- Never run the update modes over doctests and trust a green result.
