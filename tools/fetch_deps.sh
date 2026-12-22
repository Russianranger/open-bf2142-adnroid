#!/usr/bin/env bash
# Downloads the pinned third-party sources into deps/ and checks their SHA-256.
set -euo pipefail
cd "$(dirname "$0")/.."
mkdir -p deps
fetch() { # file url sha256
    if [ ! -f "deps/$1" ]; then
        echo "downloading $1"
        curl -fsSL -o "deps/$1.part" "$2" && mv "deps/$1.part" "deps/$1"
    fi
    echo "$3  deps/$1" | sha256sum -c --quiet - || { echo "checksum mismatch: deps/$1" >&2; exit 1; }
}
fetch SDL3-3.4.20.tar.gz https://github.com/libsdl-org/SDL/releases/download/release-3.4.20/SDL3-3.4.20.tar.gz \
    f3bb06f55bed9557227a700af2ea62e49497ebdf58037732a731a5fb3ef8581f
fetch SPIRV-Cross-vulkan-sdk-1.4.335.0.tar.gz \
    https://github.com/KhronosGroup/SPIRV-Cross/archive/refs/tags/vulkan-sdk-1.4.335.0.tar.gz \
    c3e935cb19e2dda8e2e03fcfcbe451131595fec2cfbc73ab79a6f4c4cd43eb16
# InstallShield cabinet reader (MIT) for the game data import
fetch unshield-6f14d7a.tar.gz https://github.com/twogood/unshield/archive/6f14d7a.tar.gz \
    e6a648670ed6be7e421abc9aa00f0c9736e5112175d45a01924d58ea84c2da08
if [ "${1:-}" = android ]; then
    : # Android-only sources are added by tools/build_android_deps.sh
fi
