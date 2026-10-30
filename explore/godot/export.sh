#!/bin/sh
# Builds the GDExtension and exports the demo to build/<platform>/.
#
#   ./export.sh [linux|android|web] [debug|release]
#
# Needs ./setup.sh run first, and Godot 4.7.2's export templates
# installed.  See README.md for what android and web need besides.
set -eu
cd "$(dirname "$0")"
platform=${1:-linux}
profile=${2:-debug}
godot=${GODOT:-$PWD/deps/Godot_v4.7.2-stable_linux.x86_64}
model=vosk-model-small-en-us-0.15
case $platform in
linux) preset=Linux out=build/linux/sdr-poc.x86_64 ;;
android) preset=Android out=build/android/sdr-poc.apk ;;
web) preset=Web out=build/web/index.html ;;
*)
    echo "usage: $0 [linux|android|web] [debug|release]" >&2
    exit 2
    ;;
esac

rust/build.sh "$platform" "$profile"
# (setup.sh copied these too, but they change.)
cp calls.gram sequences.txt project/data/
# The exporting editor loads the extension too (to parse main.gd).
[ -f project/bin/libsdr_godot.linux.debug.x86_64.so ] || rust/build.sh linux debug
mkdir -p "$(dirname "$out")"
# The first run imports the project; an export on an unimported project
# can miss the extension's classes.  Godot 4.7.2 crashes on exit (SIGSEGV,
# in its own code) the first time it opens the project with the extension,
# after the import is done; the next run is clean, and has to succeed.
if [ ! -d project/.godot ]; then
    "$godot" --headless --path project --import ||
        echo "export.sh: Godot crashed after the first import (expected); importing again" >&2
    "$godot" --headless --path project --import
fi
"$godot" --headless --path project "--export-$profile" "$preset" "../$out"

case $platform in
linux)
    cp project/bin/linux/libvosk.so build/linux/
    ;;
web)
    cp web/sdr-vosk.js deps/vosk-browser-0.0.8/package/dist/vosk.js build/web/
    # vosk-browser downloads the model as a .tar.gz with one top folder
    # (which it strips).  The fst mode's model is a second one, with our
    # grammar as its Gr.fst.
    tar -czf "build/web/$model.tar.gz" -C project/data "$model"
    cache=$PWD/rust/target/sdr-bench
    fst=$(cd rust && unset CARGO_TARGET_DIR && cargo run -q --release --bin sdr-bench -- \
        fst-model --model "../project/data/$model" --grammar ../calls.gram --cache "$cache")
    tar -czhf "build/web/$model-fst.tar.gz" -C "$(dirname "$fst")" --transform "s,^$(basename "$fst"),$model-fst," "$(basename "$fst")"
    ;;
esac
echo "exported $out"
