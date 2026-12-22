#!/bin/sh
# Downloads what the PoC needs into deps/ (gitignored), and puts what the
# app needs in project/data/ and project/bin/ (also gitignored):
# libvosk (Linux, Android), a Vosk model, Godot, vosk-browser, and the
# song, SoundFont and grammar.
#
# The SoundFont is Debian's: apt install timgm6mb-soundfont (or set SDR_SF2).
set -eu
cd "$(dirname "$0")"
top=$(pwd)
mkdir -p deps
cd deps
get() { # url
    f=$(basename "$1")
    if [ ! -e "$f" ]; then
        curl -fL -o "$f.part" "$1"
        mv "$f.part" "$f"
    fi
}
get https://github.com/alphacep/vosk-api/releases/download/v0.3.45/vosk-linux-x86_64-0.3.45.zip
# Android's libvosk comes from the .aar on Maven Central: 0.3.75 is built
# for 16 KB pages, which Android 15+ checks for; GitHub's 0.3.45 is not.
get https://repo1.maven.org/maven2/com/alphacephei/vosk-android/0.3.75/vosk-android-0.3.75.aar
get https://alphacephei.com/vosk/models/vosk-model-small-en-us-0.15.zip
get https://github.com/godotengine/godot/releases/download/4.7.2-stable/Godot_v4.7.2-stable_linux.x86_64.zip
get https://registry.npmjs.org/vosk-browser/-/vosk-browser-0.0.8.tgz
unzip -qn vosk-linux-x86_64-0.3.45.zip
unzip -qn vosk-android-0.3.75.aar 'jni/*' -d vosk-android-0.3.75
unzip -qn vosk-model-small-en-us-0.15.zip
unzip -qn Godot_v4.7.2-stable_linux.x86_64.zip
mkdir -p vosk-browser-0.0.8
tar -xzf vosk-browser-0.0.8.tgz -C vosk-browser-0.0.8

data=$top/project/data
bin=$top/project/bin
mkdir -p "$data" "$bin/linux" "$bin/android/arm64-v8a"
cp "$top/calls.gram" "$top/sequences.txt" "$data/"
cp "$top/../../resources/net/cscott/sdr/sound/miss-sawyer.midi" "$data/"
cp -L "${SDR_SF2:-/usr/share/sounds/sf2/TimGM6mb.sf2}" "$data/TimGM6mb.sf2"
rm -rf "$data/vosk-model-small-en-us-0.15"
cp -rL vosk-model-small-en-us-0.15 "$data/"
# Recordings to dance to, with their beat maps from ../music/beatmap.py:
# SDR_SONGS is a directory of NAME.ogg (or .mp3, .wav, .flac) and
# NAME.beats.json.  As .track, so that Godot packs the file itself, not
# something it has imported.
if [ -n "${SDR_SONGS:-}" ]; then
    mkdir -p "$data/songs"
    for map in "$SDR_SONGS"/*.beats.json; do
        name=${map%.beats.json}
        for ext in ogg mp3 flac wav; do
            if [ -e "$name.$ext" ]; then
                cp "$name.$ext" "$data/songs/$(basename "$name").track"
                cp "$map" "$data/songs/"
                break
            fi
        done
    done
fi
cp vosk-linux-x86_64-0.3.45/libvosk.so "$bin/linux/"
cp vosk-android-0.3.75/jni/arm64-v8a/libvosk.so "$bin/android/arm64-v8a/"
echo "deps in $(pwd); app data in $data"
