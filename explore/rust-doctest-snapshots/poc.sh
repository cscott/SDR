#!/bin/bash
# Can inline snapshots rewrite their expected text in place when it lives
# in a doctest?  For each experiment: copy the crate, blank out one kind of
# inline snapshot, run that tool's "update" mode, and diff the result
# against the committed source.
#
# Needs cargo-insta: cargo install --locked cargo-insta
set -euo pipefail

here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
export CARGO_TARGET_DIR="${CARGO_TARGET_DIR:-$work/target}"

# blank <crate dir> <which>: which is one of
#   insta-doc   insta snapshots in doc comments   (/// ... @"...")
#   insta-unit  insta snapshots in #[test] code
#   expect-doc  expect-test snapshots in doc comments
blank() {
    python3 -I - "$1/src/lib.rs" "$2" <<'EOF'
import re, sys
p, which = sys.argv[1], sys.argv[2]
s = open(p).read()
def insta(m):
    line = s[s.rfind('\n', 0, m.start()) + 1:m.start()].lstrip()
    if line.startswith('//!'):
        return m.group(0)  # prose, not a test
    doc = line.startswith('///')
    return '@""' if doc == (which == 'insta-doc') else m.group(0)
if which.startswith('insta'):
    s = re.sub(r'@r?"[^"]*"', insta, s)
else:
    s = re.sub(r'expect!\[\[r#".*?"#\]\]', 'expect![[""]]', s, flags=re.S)
open(p, 'w').write(s)
EOF
}

experiment() {
    # experiment <which> <label> <command...>
    local which=$1 label=$2
    shift 2
    echo "### $label: $*"
    rm -rf "$work/crate"
    mkdir "$work/crate"
    cp -r "$here/Cargo.toml" "$here/Cargo.lock" "$here/src" "$work/crate/"
    # Extra Cargo.toml text, eg a [patch.crates-io] section (../personal/).
    if [ -n "${POC_CARGO_EXTRA:-}" ]; then
        printf '%s\n' "$POC_CARGO_EXTRA" >> "$work/crate/Cargo.toml"
    fi
    blank "$work/crate" "$which"
    (cd "$work/crate" && "$@" 2>&1 | sed 's/\x1b\[[0-9;]*m//g' |
        grep -v '^\s*\(Compiling\|Finished\|Running\|Doc-tests\)' |
        grep -v '^$' | tail -15) || true
    (cd "$work/crate" && find . -type f -newer Cargo.toml ! -path './src/lib.rs' |
        sed 's/^/new file: /')
    if diff -u "$here/src/lib.rs" "$work/crate/src/lib.rs" > "$work/diff"; then
        echo "== $label: RESTORED (source matches the committed one)"
    else
        echo "== $label: NOT RESTORED; still differs from the committed source:"
        cat "$work/diff"
    fi
    echo
}

experiment insta-unit "insta, #[test] (control)" cargo insta test --accept --lib
experiment insta-doc "insta, doctest, plain run" cargo test --doc
experiment insta-doc "insta, doctest" cargo insta test --accept
experiment expect-doc "expect-test, doctest" env UPDATE_EXPECT=1 cargo test --doc
