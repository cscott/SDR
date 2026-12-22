#!/bin/bash
# Film a sequence with Godot's Movie Maker, frame by frame, so the video is
# smooth however slow the machine:
#   GODOT=/path/to/godot ./render.sh 1 people out.mp4 [more arguments]
# Needs ffmpeg, and xvfb-run if there is no display.
set -e
seq=$1 cast=$2 out=$(realpath "$3"); shift 3
cd "$(dirname "$0")/project"
run=(); [ -n "$DISPLAY" ] || run=(xvfb-run -a -s "-screen 0 1280x720x24")
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
"${run[@]}" "${GODOT:-godot}" --path . --rendering-method gl_compatibility \
    --write-movie "$tmp/m.avi" --fixed-fps 60 -- \
    --movie --fps=60 --seq="$seq" --cast="$cast" "$@"
ffmpeg -v error -y -i "$tmp/m.avi" -c:v libx264 -crf 23 -preset medium \
    -pix_fmt yuv420p -c:a aac -b:a 128k -movflags +faststart "$out"
