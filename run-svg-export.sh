#!/bin/bash
# Write an SVG of the dancers' paths for a sequence to standard output:
#   ./run-svg-export.sh [-f FORMATION] [-p PROGRAM] [-m dancers|faded|dots] [-d beats|moments|paths] [-n] CALL... > out.svg
D=$(dirname "$0")
if [ ! -f "$D/sdr.jar" ]; then
    echo "$0: $D/sdr.jar not found; build it with 'ant jar'" 1>&2
    exit 1
fi
java -cp "$D/resources:$D/sdr.jar:$D/lib/antlr-runtime-3.5.3.jar" -ea:net.cscott... net.cscott.sdr.toolbox.SvgExport "$@"
