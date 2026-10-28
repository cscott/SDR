<!-- Draft for https://github.com/mitsuhiko/insta/issues/new -- not yet filed. -->

# Snapshots in edition 2024 doctests are lost: `cargo insta test --accept` passes with "no snapshots to review"

## What happens

Since edition 2024, rustdoc compiles doctests together into one crate,
`doctest_bundle_2024`, with a module per doctest, and `file!()` names a
temporary file (`$TMPDIR/rustdoctestXXXXXX/doctest_bundle_2024.rs`).
insta's `is_doctest()` only matches the older `rust_out::main::_doctest`
prefix, so it doesn't see these as doctests, and:

- **Inline snapshots**: the pending snapshot goes into rustdoc's temporary
  directory. `cargo insta test --accept` reports the doctest as passing,
  prints "done: no snapshots to review", exits 0, and leaves the source as
  it was. Edition 2021 warns "cannot update inline snapshots in doctests"
  instead. That warning is now never printed.
- **File snapshots** are looked up in, and written to, that temporary
  directory. `cargo test` always fails with "new results", and `--accept`
  stores the `.snap` there, where it is deleted. A crate that moves to edition
  2024 with snapshots already committed under `src/snapshots/` fails every
  such doctest.
- **Unnamed snapshots** no longer get the "Cannot determine reliable names
  for snapshot in doctests" panic. They are named `main` instead.

## Repro

`Cargo.toml`:

```toml
[package]
name = "doc2024"
version = "0.1.0"
edition = "2024"

[dependencies]
insta = "1.49.0"
```

`src/lib.rs`:

```rust
//! ```
//! insta::assert_snapshot!("new value", @"old value");
//! ```
//!
//! ```
//! insta::assert_snapshot!("named", "file value");
//! ```
```

```
$ cargo insta test --accept
...
test src/lib.rs - (line 1) ... ok
test src/lib.rs - (line 5) ... ok
...
stored new snapshot /tmp/rustdoctestEQZPCB/snapshots/doctest_bundle_2024____doctest_1__named.snap.new
done: no snapshots to review
$ echo $?
0
$ git status --short
?? Cargo.lock
```

With `edition = "2021"` the same crate gives
`warning: cannot update inline snapshots in doctests`, and the file snapshot
is stored as `src/snapshots/doctest_lib_rs__named.snap`. A doctest marked
` ```standalone_crate ` under edition 2024 also behaves as under 2021, because
it is compiled as `rust_out` again.

What `_function_name!()` and `file!()` see (rustc 1.96.1):

| doctest | function name | `file!()` |
|---|---|---|
| edition 2021 | `rust_out::main::_doctest_main_src_lib_rs_3_0` | `src/lib.rs` |
| edition 2024 | `doctest_bundle_2024::__doctest_0::main` | `$TMPDIR/rustdoctestXXXXXX/doctest_bundle_2024.rs` |
| edition 2024, `standalone_crate` | `rust_out::main::_doctest_main_src_lib_rs_9_0` | `src/lib.rs` |

rustdoc gives a merged doctest no other way to find its source file:
`UNSTABLE_RUSTDOC_TEST_PATH` / `_LINE` are only set for standalone doctests,
and nothing is set at run time.

## Suggested fix

Recognize `doctest_bundle_*::__doctest_*` in `is_doctest()`, which brings back
the existing warning and panic. For file snapshots in merged doctests, panic
with a message that points at inline snapshots or `standalone_crate`, rather
than writing to a temporary directory. I have a PR ready.

Related: #272, #339 (in-place updates in doctests, blocked on rustc's
line numbers, rust-lang/rust#73469).

Versions: insta / cargo-insta 1.49.0 (also master at 0e17c7a), rustc 1.96.1,
Linux.
