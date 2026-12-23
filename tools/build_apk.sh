#!/usr/bin/env bash
# The Android APK: out/android/OpenBF2142.apk (no game data; the launcher imports the player's own copy).
#   tools/build_apk.sh          -> native libraries, then the APK
#   tools/build_apk.sh native   -> only the native libraries (engine, import)
#   VERSION=1.0 tools/build_apk.sh -> a named version ("1.0 <date> <commit>"; without it just date and commit)
# Runs in the tools/android/Containerfile image (podman, else docker; CONTAINER_ENGINE names one), after
# tools/apply_patches.sh. The APK is signed with out/android/dotandroid/debug.keystore; Gradle makes one when there
# is none (.github/workflows/apk.yml brings its own). The unstripped libraries are kept in out/android/symbols (for
# [crash] backtraces in the phone's log).
set -euo pipefail
cd "$(dirname "$0")/.."
ENGINE="${CONTAINER_ENGINE:-$(command -v podman || command -v docker)}"
grep -q bf2142AndroidPadStick engine/src/Main/AndroidState.cpp 2>/dev/null \
    || { echo "the engine has no port patches yet: run tools/apply_patches.sh first" >&2; exit 1; }
tools/build_android_deps.sh
[ -d out/android/src/unshield-6f14d7a7a8273ba0fffb21bfd4d0c3736c4eb9ce ] || tar -xzf deps/unshield-6f14d7a.tar.gz -C out/android/src
mkdir -p out/android/dotandroid out/android/gradle-home
# the engine's patches are no local change ("+")
BUILD_NAME="${VERSION:+$VERSION }$(date -u +%Y%m%d-%H%M) $(git rev-parse --short HEAD)$(git diff --quiet --ignore-submodules=dirty HEAD -- . || echo +)"
BUILD_CODE=$(( ($(date -u +%s) - $(date -u -d 2026-01-01 +%s)) / 60 ))
"$ENGINE" run --rm -v "$PWD":/w:z -v "$PWD/out/android/dotandroid":/root/.android:z \
    -v "$PWD/out/android/gradle-home":/root/.gradle:z -w /w -e STAGE="${1:-apk}" -e BUILD_NAME="$BUILD_NAME" \
    -e BUILD_CODE="$BUILD_CODE" bf2142-android-build bash -c '
  set -e
  J=$(nproc); API=28
  TC=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake
  P=/w/out/android/prefix; H=/w/out/android/host; PY=/w/out/android/python/prefix
  A="-G Ninja -DCMAKE_TOOLCHAIN_FILE=$TC -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-$API -DANDROID_STL=c++_shared \
     -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
  echo "== engine (libmain.so)"
  cmake -S engine -B /w/out/android/engine $A -DCMAKE_BUILD_TYPE=RelWithDebInfo -DBUILD_TESTING=OFF \
      -DCMAKE_FIND_ROOT_PATH="$P;$PY" -DSDL3_DIR=$P/lib/cmake/SDL3 -DCMAKE_PROGRAM_PATH=$H/bin \
      -DBF2142_PYTHON_ROOT=$PY -DBF2142_ANDROID_SOURCES=/w/android/jni/AndroidMain.cpp -DBF2142_MOVIES=OFF \
      -DOPENSSL_ROOT_DIR=$PY -DOPENSSL_USE_STATIC_LIBS=FALSE \
      -DFETCHCONTENT_SOURCE_DIR_SPEEX=/w/out/android/src/speex-Speex-1.2.1 \
      > /w/out/android/engine-configure.log 2>&1 || { tail -30 /w/out/android/engine-configure.log; exit 1; }
  python3 /w/tools/licenses.py > /w/out/android/licenses.txt      # every part is unpacked now
  cmake --build /w/out/android/engine --target bf2142 -j $J -- -k 0 > /w/out/android/engine-build.log 2>&1 \
      || { grep -nE "FAILED|error:|undefined (symbol|reference)" /w/out/android/engine-build.log | head -60; exit 1; }
  echo "== game data import (libbf2142import.so)"
  cmake -S android/jni/import -B /w/out/android/import $A -DCMAKE_BUILD_TYPE=Release \
      -DUNSHIELD_SRC=/w/out/android/src/unshield-6f14d7a7a8273ba0fffb21bfd4d0c3736c4eb9ce -DISX_SRC=/w/tools/isextract \
      > /w/out/android/import.log 2>&1 || { tail -30 /w/out/android/import.log; exit 1; }
  cmake --build /w/out/android/import -j $J >> /w/out/android/import.log 2>&1 || { grep -nE "error" /w/out/android/import.log | head; exit 1; }
  [ "$STAGE" = native ] && exit 0
  L=/w/out/android/jniLibs/arm64-v8a; S=/w/out/android/symbols; rm -rf $L; mkdir -p $L $S
  STRIP=$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip
  # OpenSSL from the CPython package (TLS for the account service): libssl and libcrypto by their sonames
  for lib in $P/lib/libSDL3.so $P/lib/libopenal.so $PY/lib/libpython3.14.so /w/out/android/engine/src/Main/libmain.so \
             $PY/lib/libssl_python.so $PY/lib/libcrypto_python.so \
             /w/out/android/import/libbf2142import.so \
             $ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/sysroot/usr/lib/aarch64-linux-android/libc++_shared.so; do
    cp "$lib" $S/; $STRIP --strip-unneeded -o $L/$(basename "$lib") "$lib"
  done
  ls -la $L
  # 0x4000: the library loads with 16 KB pages too
  for lib in $L/*.so; do
    echo "$(basename $lib): $($ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf -lW $lib | grep LOAD | awk "{print \$NF}" | sort -u | tr "\n" " ")"
  done > /w/out/android/page-sizes.txt; cat /w/out/android/page-sizes.txt
  # assets: the engine console tables, and the Python standard library (unpacked by the app at its first start)
  AS=/w/out/android/assets; rm -rf $AS; mkdir -p $AS/engine
  cp -r /w/engine/symbols $AS/engine/
  ( cd $PY/lib && python3 /w/tools/zip_stdlib.py python3.14 $AS/python-stdlib.zip )
  cp /w/out/android/licenses.txt $AS/
  gradle -p /w/android assembleRelease --no-daemon -q -PbuildName="$BUILD_NAME" -PbuildCode="$BUILD_CODE" 2>&1 | grep -v "^$" | tail -20
  cp /w/android/app/build/outputs/apk/release/app-release.apk /w/out/android/OpenBF2142.apk
  $ANDROID_HOME/build-tools/35.0.0/apksigner verify --print-certs /w/out/android/OpenBF2142.apk | grep -E "DN|SHA-256"'
[ "${1:-}" = native ] && exit 0
ls -la out/android/OpenBF2142.apk
