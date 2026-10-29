# Personal-use patches: doctest snapshots that update in place

**Personal use only.  These patches were written by an LLM (Claude).**
The two rust patches must not be contributed to rust-lang/rust: its
`AGENTS.md` bans LLM-written compiler changes and LLM-written issue and PR
text (see [`../upstream/README.md`](../upstream/README.md)).  The
personal-use exemption covers building and using them locally.  For the
insta patches, see [Upstreaming](#upstreaming).

They let `cargo insta test --accept` and expect-test's `UPDATE_EXPECT=1`
rewrite snapshots inside doctests, which stock Rust can't do
([`../rust-doctest-snapshots/`](../rust-doctest-snapshots/)).

| Patch | Against | What it does |
|---|---|---|
| `rustc-doctest-line-offset.patch` | rust-lang/rust master `92ffebecea` | `line!()` and panic / `#[track_caller]` locations apply `SourceMap::doctest_offset_line`, as compile errors already do, so in a standalone doctest they give the line in `src/lib.rs`. |
| `rustdoc-doctest-line-offset.patch` | the above | rustdoc's own line offset was wrong for any doctest that names its crate (the injected `extern crate` is 2 lines, counted as 1), starts with `#![...]` or `//!`, or starts with a blank line.  Each puts compile errors, and `line!()` with the first patch, one or more lines too far down; stock Rust too.  Without it, expect-test looks for its `expect!` on the wrong line.  Updates rustdoc's tests to match. |
| `insta-trust-doctest-lines.patch` | insta [#957] (branch `doctest-edition-2024`, `7f2e02b`) | With `INSTA_TRUST_DOCTEST_LINES=1`, inline snapshots in standalone doctests are written as pending snapshots instead of being refused. |
| `cargo-insta-doc-comment-snapshots.patch` | the above | cargo-insta finds an `assert_*_snapshot!` inside a `///` or `//!` fenced code block (it used to see only a doc string there and delete the pending snapshot as stale), and writes the new snapshot back with the comment prefix on every line. |
| `insta-shared-run-id.patch` | the above | `cargo insta test` sets `INSTA_RUN_ID` for the whole run, and insta uses it.  insta's run id was per process, each doctest is its own process, and cargo-insta keeps only the last run's pending snapshots, so only the last doctest's snapshots survived. |

[#957]: https://github.com/mitsuhiko/insta/pull/957

## Building

rustc (about 10 minutes on 4 cores; needs `g++`, `cmake`, `ninja-build`,
`pkg-config` and `libssl-dev`):

```sh
git clone https://github.com/rust-lang/rust && cd rust
git checkout 92ffebecea
git am .../explore/personal/rustc-doctest-line-offset.patch \
       .../explore/personal/rustdoc-doctest-line-offset.patch
cat > bootstrap.toml <<'EOF'
profile = "compiler"
change-id = "ignore"
[llvm]
download-ci-llvm = true
[build]
jobs = 3
EOF
./x build --stage 1 library src/tools/rustdoc
```

The compiler is in `build/host/stage1/bin/`.  Use it through `RUSTC` and
`RUSTDOC`, or `rustup toolchain link patched build/host/stage1`.

insta:

```sh
git clone https://github.com/mitsuhiko/insta && cd insta
git am .../explore/upstream/insta-0001-recognize-edition-2024-merged-doctests.patch
git am .../explore/personal/insta-trust-doctest-lines.patch \
       .../explore/personal/cargo-insta-doc-comment-snapshots.patch \
       .../explore/personal/insta-shared-run-id.patch
cargo build -p cargo-insta
```

Put `target/debug` ahead of `~/.cargo/bin` in `PATH`, so `cargo insta`
runs this cargo-insta.  Name `~/.cargo/bin` explicitly after it: when it is
missing from `PATH`, cargo searches it first.

## Using

In the crate under test:

```sh
export RUSTC=$RUST/build/host/stage1/bin/rustc RUSTDOC=$RUST/build/host/stage1/bin/rustdoc
# Edition 2024 merges doctests into one file; line!() then points into it.
export RUSTDOCFLAGS="-Z unstable-options --merge-doctests=no"
export INSTA_TRUST_DOCTEST_LINES=1
```

and point insta at the patched checkout in `Cargo.toml`:

```toml
[patch.crates-io]
insta = { path = "/path/to/insta/insta" }
```

`poc-patched.sh` does all of this for the PoC crate, and builds
cargo-insta:

```sh
RUST_SRC=~/src/rust INSTA_SRC=~/src/insta ./poc-patched.sh
```

## Results

`poc-patched.sh` (all five patches; log of 2026-10-29):

| Experiment | Result |
|---|---|
| insta, `#[test]` (control) | Restored. |
| insta, doctest, `cargo test --doc` | Fails as it should, reporting the right line (`failed in line 212` for an assertion on line 212 of `src/lib.rs`), and writes `src/.lib.rs.pending-snap`. |
| insta, doctest, `cargo insta test --accept` | **Restored.**  All four doctest snapshots are rewritten in place, with their `/// ` prefixes. |
| expect-test, doctest, `UPDATE_EXPECT=1` | Rewrites the right snapshot, but without the `/// ` prefixes, so the doc comment is broken.  expect-test doesn't know about doc comments. |

So insta works end to end.  expect-test would need the same doc-comment
handling as cargo-insta.  Before the two cargo-insta patches, cargo-insta
said "no snapshots to review": it found no macro inside `///` and deleted
the pending file as stale, and only the last doctest's entries had
survived to that point anyway.

## Limitations

- Standalone doctests only: edition 2021, or 2024 with
  `--merge-doctests=no` (an unstable flag, hence the nightly-style build) or
  `` ```standalone_crate ``.  Merged doctests have no per-doctest offset.
- rustdoc moves `#![...]` attributes, `//!` comments and `extern crate`s
  out of `main`.  Errors on those moved lines are still reported at the
  wrong line: one offset per doctest cannot fit both them and the code.
  An `extern crate` in the middle of a doctest also shifts every line after
  it by one.
- The insta patch builds on #957; if that changes before it merges, rebase.
- cargo-insta's doc-comment support handles fenced code blocks (```` ``` ````
  or `~~~`) in `///` and `//!` comments.  Not `/** */` blocks, nor
  `#[doc = "..."]`.

## Upstreaming

`insta` is the library: its macros run inside the tests, compare, and
write `.snap.new` or `.pending-snap` files.  `cargo-insta` is the CLI:
`cargo insta test` runs the tests with environment variables that tell
insta to record instead of fail, then accepts or reviews the pending
snapshots and, for inline ones, edits the Rust source.  Both live in
[mitsuhiko/insta](https://github.com/mitsuhiko/insta).

insta has no `AGENTS.md` or LLM policy (checked 2026-10-29).
`CONTRIBUTING.md` asks for integration tests in `cargo-insta/tests/main.rs`
for non-trivial cargo-insta changes.  Its maintainers use LLMs themselves
and say so: commits saying "written by Claude Code/Codex on behalf of
max-sixty", and about 70 commits with a `Co-authored-by: Claude` trailer.  So LLM-assisted patches
are acceptable there, with disclosure, reviewed and owned by the person
submitting them.

| Patch | Upstream? |
|---|---|
| rust patches | No: rust-lang/rust's policy.  A person can report the rustdoc offset bug (a doctest that names its crate reports errors a line too low, on stock Rust) in their own words, or write the fix themselves. |
| #957 (edition 2024 merged doctests) | Already open. |
| `insta-shared-run-id.patch` | Plausible on its own: small, and it fixes a real loss (several doctests with inline snapshots, only the last survives).  Needs an integration test. |
| `cargo-insta-doc-comment-snapshots.patch` | Plausible, but only useful upstream once doctest line numbers are right, which needs the rust fixes.  Until then it is a feature for patched toolchains.  Needs integration tests. |
| `insta-trust-doctest-lines.patch` | No: an opt-in to trust line numbers that stock Rust gets wrong. |
