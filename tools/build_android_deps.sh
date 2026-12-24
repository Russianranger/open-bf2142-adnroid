#!/usr/bin/env bash
# Third-party parts of the Android build, in the tools/android/Containerfile image:
#   out/android/host/bin   glslangValidator and spirv-cross for the build host (the shaders are SPIR-V)
#   out/android/prefix     arm64 SDL3 (shared, with its Java glue) and OpenAL Soft (shared)
#   out/android/python     CPython's official Android build (libpython3.14.so, the standard library)
set -euo pipefail
cd "$(dirname "$0")/.."
ENGINE="${CONTAINER_ENGINE:-$(command -v podman || command -v docker)}"
tools/fetch_deps.sh android
"$ENGINE" build -q -t bf2142-android-build -f tools/android/Containerfile tools/android > /dev/null
mkdir -p out/android/src
for a in SDL3-3.4.20 openal-soft-1.24.3 glslang-16.2.0 SPIRV-Cross-vulkan-sdk-1.4.335.0; do
    [ -d "out/android/src/$a" ] || tar -xzf "deps/$a.tar.gz" -C out/android/src
done
[ -d out/android/src/speex-Speex-1.2.1 ] || tar -xzf deps/speex-1.2.1.tar.gz -C out/android/src
if [ ! -f out/android/python/prefix/lib/libpython3.14.so ]; then
    rm -rf out/android/python && mkdir -p out/android/python
    tar -xzf deps/python-3.14.2-aarch64-linux-android.tar.gz -C out/android/python ./prefix
fi
"$ENGINE" run --rm -v "$PWD":/w:z -w /w bf2142-android-build bash -c '
  set -e
  J=$(nproc); API=28
  TC=$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake
  # FLEXIBLE_PAGE_SIZES: libraries that also load on phones with 16 KB memory pages (Android 15 and newer)
  A="-G Ninja -DCMAKE_TOOLCHAIN_FILE=$TC -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-$API -DCMAKE_BUILD_TYPE=Release \
     -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON"
  H=/w/out/android/host; P=/w/out/android/prefix; B=/w/out/android/build; S=/w/out/android/src
  mkdir -p $H $P $B
  if [ ! -x $H/bin/glslangValidator ]; then echo "== glslang (host)"
    cmake -S $S/glslang-16.2.0 -B $B/glslang -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=$H \
      -DENABLE_OPT=OFF -DGLSLANG_TESTS=OFF -DENABLE_HLSL=OFF -DBUILD_EXTERNAL=OFF > $B/glslang.log 2>&1 || { tail -30 $B/glslang.log; exit 1; }
    cmake --build $B/glslang --target install -j $J >> $B/glslang.log 2>&1 || { tail -30 $B/glslang.log; exit 1; }
  fi
  if [ ! -x $H/bin/spirv-cross ]; then echo "== SPIRV-Cross (host)"
    cmake -S $S/SPIRV-Cross-vulkan-sdk-1.4.335.0 -B $B/spirv-cross -G Ninja -DCMAKE_BUILD_TYPE=Release \
      -DCMAKE_INSTALL_PREFIX=$H -DSPIRV_CROSS_ENABLE_TESTS=OFF -DSPIRV_CROSS_SHARED=OFF > $B/spirv-cross.log
    cmake --build $B/spirv-cross --target install -j $J >> $B/spirv-cross.log
  fi
  if [ ! -f $P/lib/libSDL3.so ]; then echo "== SDL3"
    cmake -S $S/SDL3-3.4.20 -B $B/sdl3 $A -DCMAKE_INSTALL_PREFIX=$P \
      -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST_LIBRARY=OFF -DSDL_EXAMPLES=OFF > $B/sdl3.log
    cmake --build $B/sdl3 --target install -j $J >> $B/sdl3.log
  fi
  if [ ! -f $P/lib/libopenal.so ]; then echo "== OpenAL Soft"
    cmake -S $S/openal-soft-1.24.3 -B $B/openal $A -DCMAKE_INSTALL_PREFIX=$P -DALSOFT_UTILS=OFF -DALSOFT_EXAMPLES=OFF \
      -DALSOFT_TESTS=OFF -DALSOFT_INSTALL_CONFIG=OFF -DALSOFT_INSTALL_HRTF_DATA=OFF -DALSOFT_INSTALL_AMBDEC_PRESETS=OFF \
      -DALSOFT_BACKEND_OBOE=OFF -DALSOFT_REQUIRE_OPENSL=ON > $B/openal.log 2>&1 || { tail -30 $B/openal.log; exit 1; }
    cmake --build $B/openal --target install -j $J >> $B/openal.log 2>&1 || { tail -30 $B/openal.log; exit 1; }
  fi
  ls $H/bin $P/lib'
