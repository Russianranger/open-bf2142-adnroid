#!/usr/bin/env bash
# Puts the port's changes on the engine submodule, which stays pinned and unmodified in git:
#   patches/0001-openbf2142-android.patch       the Android port, as upstream has it: into engine's index
#   patches/0002-gamepad-and-touch-state.patch  this fork's own changes on top: into its working tree only
# So "git -C engine diff" shows the fork's own changes alone, and saves them back:
#   git -C engine add -A -N && git -C engine diff > patches/0002-gamepad-and-touch-state.patch
# To start over: git submodule update --init --force engine && git -C engine clean -fd
set -euo pipefail
cd "$(dirname "$0")/.."
PORT=../patches/0001-openbf2142-android.patch FORK=../patches/0002-gamepad-and-touch-state.patch
[ -f engine/CMakeLists.txt ] || git submodule update --init --depth 1 engine
if git -C engine apply --check --reverse "$FORK" 2>/dev/null; then
    echo "engine: the patches are in already"
    exit 0
fi
if [ -n "$(git -C engine status --porcelain)" ]; then
    echo "engine/ has other changes; see the top of tools/apply_patches.sh for starting over" >&2
    exit 1
fi
git -C engine apply --index --whitespace=nowarn "$PORT"
git -C engine apply --whitespace=nowarn "$FORK"
echo "engine: patches applied"
