#!/bin/bash
# Export every sequence to project/data/.  Needs the engine, built with
# `ant jar`: ./export.sh /path/to/SDR
set -e
engine=$(realpath "${1:?usage: export.sh /path/to/built/SDR}")
cd "$(dirname "$0")/.."
cp=$engine/sdr.jar:$engine/lib/$(ls "$engine/lib" | grep antlr-runtime):$engine/lib/commons-lang-2.4.jar:$engine/lib/jutil.jar
for f in sequences/${2:-*}.txt; do
    echo "== $f" >&2
    java -cp "$cp" export/ExportTimeline.java "$f" "project/data/$(basename "$f" .txt).json"
done
