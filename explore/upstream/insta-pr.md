<!--
Draft PR for mitsuhiko/insta -- not yet opened.
Branch: doctest-edition-2024 (one commit; the patch is
insta-0001-recognize-edition-2024-merged-doctests.patch beside this file),
based on master 0e17c7a.  File the issue (insta-issue.md) first and fill in
its number below.
-->

# Recognize edition 2024 merged doctests

Fixes #NNN.

Since edition 2024, rustdoc merges doctests into one crate,
`doctest_bundle_2024`, with a module per doctest
(`doctest_bundle_2024::__doctest_0::main`). `file!()` then names a temporary
file. `is_doctest()` only matched `rust_out::main::_doctest`, so in merged
doctests:

- inline snapshots were written to a pending file in rustdoc's temporary
  directory, so `cargo insta test --accept` passed and reported "no snapshots
  to review", without the "cannot update inline snapshots in doctests" warning;
- file snapshots were looked up in, and written to, that temporary directory,
  so they were never found, and lost on accept;
- unnamed snapshots didn't hit the "use explicit names" panic.

This PR:

- matches `doctest_bundle_*::__doctest_*` in `is_doctest()` as well, which
  brings back the warning and the panic;
- panics for file snapshots in merged doctests, pointing at inline snapshots
  or `standalone_crate`. rustdoc doesn't tell a merged doctest which file it
  is in: `UNSTABLE_RUSTDOC_TEST_PATH` is only set for standalone doctests.
  Before this change these snapshots could never pass.

`standalone_crate` doctests are still compiled as `rust_out` and work as
before; there is a test for that.

## Tests

- Unit test for `is_doctest()` / `is_merged_doctest()`.
- `cargo-insta/tests/functional/doctest.rs`: edition 2024 projects with
  doctests enabled. Inline mismatch → warning; named file snapshot → the new
  panic; `standalone_crate` file snapshot → stored under `src/snapshots/`.
  The first two fail without the fix.
- `make test`, `cargo clippy --all-targets --all-features -- --deny warnings`
  and `cargo fmt --check` pass, run with rustc 1.96.1.

`map_or(false, …)` rather than `is_some_and` keeps the 1.66 MSRV.

🤖 Generated with [Claude Code](https://claude.com/claude-code)
