# Personal-use patches: doctest snapshots that update in place

**Personal use only.  These patches were written by an LLM (Claude), so they
must not be contributed to rust-lang/rust or to insta.**  rust-lang/rust's
`AGENTS.md` bans LLM-written compiler changes and LLM-written issue and PR
text (see [`../upstream/README.md`](../upstream/README.md)).  The
personal-use exemption covers building and using them locally.  If a fix
should go upstream, a person has to write it and submit it under the
project's rules.

They let `cargo insta test --accept` and expect-test's `UPDATE_EXPECT=1`
rewrite snapshots inside doctests, which stock Rust can't do
([`../rust-doctest-snapshots/`](../rust-doctest-snapshots/)).

| Patch | Against | What it does |
|---|---|---|
| `rustc-doctest-line-offset.patch` | rust-lang/rust master `92ffebecea` | `line!()` and panic / `#[track_caller]` locations apply `SourceMap::doctest_offset_line`, as compile errors already do, so in a standalone doctest they give the line in `src/lib.rs`. |
| `rustdoc-extern-crate-line-offset.patch` | the above | rustdoc counted the `extern crate` it injects as 1 line, but it is 2 (`#[allow(unused_extern_crates)]` plus the item), so every doctest that names its own crate was one line off, compile errors included (stock Rust too).  Without it, expect-test looks for its `expect!` one line too far down. |
| `insta-trust-doctest-lines.patch` | insta [#957] (branch `doctest-edition-2024`, `7f2e02b`) | With `INSTA_TRUST_DOCTEST_LINES=1`, inline snapshots in standalone doctests are written as pending snapshots instead of being refused. |

[#957]: https://github.com/mitsuhiko/insta/pull/957

## Building

rustc (about 10 minutes on 4 cores; needs `g++`, `cmake`, `ninja-build`,
`pkg-config` and `libssl-dev`):

```sh
git clone https://github.com/rust-lang/rust && cd rust
git checkout 92ffebecea
git am .../explore/personal/rustc-doctest-line-offset.patch \
       .../explore/personal/rustdoc-extern-crate-line-offset.patch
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
git am .../explore/personal/insta-trust-doctest-lines.patch
```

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

`poc-patched.sh` does all of this for the PoC crate:

```sh
RUST_SRC=~/src/rust INSTA_SRC=~/src/insta ./poc-patched.sh
```

## Results

RESULTS

## Limitations

- Standalone doctests only: edition 2021, or 2024 with
  `--merge-doctests=no` (an unstable flag, hence the nightly-style build) or
  `` ```standalone_crate ``.  Merged doctests have no per-doctest offset.
- rustdoc moves some lines out of the doctest body: `#![...]` crate
  attributes, `extern crate` and module-level attributes.  Lines after one
  of these, if it was not at the top of the doctest, may still be off.
- The insta patch builds on #957; if that changes before it merges, rebase.
