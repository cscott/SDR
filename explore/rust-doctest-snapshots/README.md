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

## Upstream status (checked 2026-10-28)

We already use the newest releases (insta 1.49.0, expect-test 1.5.1).

What the doctest sees (scratch test, Rust 1.96):

| | `file!()` | `line!()` / panic location |
|---|---|---|
| edition 2021 | `src/lib.rs` | wrong: line within the snippet plus rustdoc's preamble, whose length varies |
| edition 2024 (merged doctests) | temporary `doctest_bundle_2024.rs` | relative to the bundle |
| edition 2024, `` ```standalone_crate `` | `src/lib.rs` | as edition 2021 |

- **insta**: known.  [#272] (2022) and [#339] (2023): mitsuhiko would
  "love to support it", but rustc's line information in doctests is wrong;
  both closed in 2024 as waiting on rustc.  Instead insta warns
  "cannot update inline snapshots in doctests" -- but only under edition
  2021: `is_doctest()` (`insta/src/runtime.rs`) matches the function-name
  prefix `rust_out::main::_doctest`, and merged edition-2024 doctests are
  named `doctest_bundle_2024::__doctest_N::...`, so the warning is lost and
  `cargo insta test --accept` reports nothing.  *File* snapshots in merged
  doctests are worse: they are looked up in and written to rustdoc's
  temporary directory, so they never match and are lost on accept.  Not
  reported upstream; unchanged on master.  Drafted issue and fix:
  [`../upstream/`](../upstream/).
- **rustc**: [rust-lang/rust#73469] "Doctest panic line numbers are
  incorrect", open since 2020; a comment says a fix needs a `#[line]`-like
  directive, which has been rejected before.  [#79417] (coverage line
  mapping) is related.  The rustdoc team is working on doctest line
  computation right now ([#164685], fixed October 2026), but for the
  *test-name* line, not `line!()` inside the doctest.  rustc already has
  the offset for standalone doctests (`FileName::DocTest`, applied by
  `SourceMap::doctest_offset_line` to compile errors, which do point at
  the right line), but `line!()` and panic locations don't apply it.  So a
  `#[line]` attribute shouldn't be needed for standalone doctests; draft
  comment in [`../upstream/`](../upstream/).
- **expect-test**: nothing reported.  Under edition 2024 it writes nothing
  and passes.  Under edition 2021 `UPDATE_EXPECT=1` looks at the wrong line
  of `src/lib.rs` and panics ("Couldn't find closing delimiter for
  `expect!`"); if another `expect!` happened to sit on that line it could
  rewrite the wrong snapshot.

Prospects:

1. Fixing insta's doctest detection for edition 2024 (and standalone
   doctests), so the warning comes back: small, clearly a regression,
   likely accepted.
2. Real in-place updates in insta without waiting on rustc: possible under
   edition 2021 / `standalone_crate`, where the function name encodes the
   doctest's fence line (`_doctest_main_src_lib_rs_207_0`): search that
   doctest block for the assertion whose old text matches.  Heuristic, a
   larger change; maintainers were positive in principle.  Merged 2024
   doctests would also need rustdoc to expose the fence line.
3. A rustc/rustdoc fix: years away, if ever.

Few people have asked for this (two insta issues in four years), so it is
niche, but (1) is a bug anyone on edition 2024 hits.

[#272]: https://github.com/mitsuhiko/insta/issues/272
[#339]: https://github.com/mitsuhiko/insta/issues/339
[rust-lang/rust#73469]: https://github.com/rust-lang/rust/issues/73469
[#79417]: https://github.com/rust-lang/rust/issues/79417
[#164685]: https://github.com/rust-lang/rust/issues/164685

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
