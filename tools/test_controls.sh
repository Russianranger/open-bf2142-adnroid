#!/usr/bin/env bash
# Tests the app's touch and gamepad controls on this computer: the real classes (FpsPad, PadMap, TouchLayout, ...)
# against stand-ins for Android's and a model of the engine (tests/controls). Needs a JDK (17 or newer), no Android
# SDK and no phone; a few seconds.
set -euo pipefail
cd "$(dirname "$0")/.."
OUT="$(mktemp -d)"
trap 'rm -rf "$OUT"' EXIT
APP=android/app/src/main/java/io/github/sami16kazah/openbf2142
find tests/controls -name '*.java' > "$OUT/sources"
javac -nowarn -Xlint:-options --release 8 -encoding UTF-8 -d "$OUT" @"$OUT/sources" \
    $APP/{FpsPad,PadMap,TouchLayout,TouchSettings,LayoutEditor}.java
java -cp "$OUT" io.github.sami16kazah.openbf2142.ControlsTest
