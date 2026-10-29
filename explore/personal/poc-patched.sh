#!/bin/bash
# Run ../rust-doctest-snapshots/poc.sh with the personal rustc and insta
# patches (see README.md).
#
#   RUST_SRC   rust-lang/rust checkout with both rust patches (README.md),
#              built with ./x build --stage 1 library src/tools/rustdoc
#   INSTA_SRC  insta checkout with the insta patches applied; this script
#              builds its cargo-insta
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
: "${RUST_SRC:?set RUST_SRC to the patched rust-lang/rust checkout}"
: "${INSTA_SRC:?set INSTA_SRC to the patched insta checkout}"

bin="$RUST_SRC/build/host/stage1/bin"
export RUSTC="$bin/rustc" RUSTDOC="$bin/rustdoc"
# Edition 2024 merges doctests, and a merged doctest's file!() is a
# temporary file; compile each doctest on its own instead.
export RUSTDOCFLAGS="-Z unstable-options --merge-doctests=no"
export INSTA_TRUST_DOCTEST_LINES=1
# The patched cargo-insta.  When ~/.cargo/bin is not in PATH, cargo looks
# there first, so name it explicitly, after the patched one.
(cd "$INSTA_SRC" && env -u CARGO_TARGET_DIR cargo build -q -p cargo-insta)
export PATH="$INSTA_SRC/target/debug:${CARGO_HOME:-$HOME/.cargo}/bin:$PATH"
export POC_CARGO_EXTRA="
[patch.crates-io]
insta = { path = \"$INSTA_SRC/insta\" }"

exec "$here/../rust-doctest-snapshots/poc.sh"
