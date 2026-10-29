#!/bin/sh
# Downloads what the PoC needs into deps/ (gitignored): libvosk, a Vosk
# model and Godot.  Linux x86_64; see README.md for other platforms.
# The SoundFont is Debian's: apt install timgm6mb-soundfont (or set SDR_SF2).
set -eu
cd "$(dirname "$0")"
mkdir -p deps
cd deps
get() { # url
    f=$(basename "$1")
    if [ ! -e "$f" ]; then
        curl -fL -o "$f.part" "$1"
        mv "$f.part" "$f"
    fi
    unzip -qn "$f"
}
get https://github.com/alphacep/vosk-api/releases/download/v0.3.45/vosk-linux-x86_64-0.3.45.zip
get https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip
get https://github.com/godotengine/godot/releases/download/4.7.2-stable/Godot_v4.7.2-stable_linux.x86_64.zip
echo "deps ready in $(pwd)"
