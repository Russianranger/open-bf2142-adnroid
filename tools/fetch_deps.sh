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
    # voice codec: the engine's CMake clones it from gitlab.xiph.org; Xiph's own GitHub mirror has the same tag
    fetch speex-1.2.1.tar.gz https://github.com/xiph/speex/archive/refs/tags/Speex-1.2.1.tar.gz \
        beaf2642e81a822eaade4d9ebf92e1678f301abfc74a29159c4e721ee70fdce0
    # shader compiler for the build host (the Android build embeds SPIR-V like the PC build)
    fetch glslang-16.2.0.tar.gz https://github.com/KhronosGroup/glslang/archive/refs/tags/16.2.0.tar.gz \
        01985335785c97906a91afe3cb5ee015997696181ec6c125bab5555602ba08e2
    # sound (the game's OpenAL device) for Android: AAudio / OpenSL ES backends
    fetch openal-soft-1.24.3.tar.gz https://github.com/kcat/openal-soft/archive/refs/tags/1.24.3.tar.gz \
        7e1fecdeb45e7f78722b776c5cf30bd33934b961d7fd2a11e0494e064cc631ce
    # CPython's official Android build (libpython, its standard library, OpenSSL)
    fetch python-3.14.2-aarch64-linux-android.tar.gz \
        https://www.python.org/ftp/python/3.14.2/python-3.14.2-aarch64-linux-android.tar.gz \
        d842ed92a662e41f8008ad2ec6b0cb36e5872c64f073f5abfce7f8279a1c761c
fi
