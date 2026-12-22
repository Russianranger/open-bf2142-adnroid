#!/usr/bin/env bash
# PC test build: OpenBF2142 for x86-64 Linux (SDL3 GPU on Vulkan), in the tools/linux/Containerfile image
# (Fedora, like the development PC, so it runs on the host). Output: out/linux/bin/bf2142 (+ libSDL3.so).
#   tools/build_linux.sh         -> build
#   tools/build_linux.sh clean   -> drop the engine build dir first
set -euo pipefail
cd "$(dirname "$0")/.."
ENGINE="$(command -v podman || command -v docker)"
tools/fetch_deps.sh
"$ENGINE" build -q -t bf2142-linux-build -f tools/linux/Containerfile tools/linux > /dev/null
[ "${1:-}" = clean ] && rm -rf out/linux/engine
mkdir -p out/linux/src
[ -d out/linux/src/SDL3-3.4.20 ] || tar -xzf deps/SDL3-3.4.20.tar.gz -C out/linux/src
[ -d out/linux/src/SPIRV-Cross-vulkan-sdk-1.4.335.0 ] || tar -xzf deps/SPIRV-Cross-vulkan-sdk-1.4.335.0.tar.gz -C out/linux/src
"$ENGINE" run --rm -v "$PWD":/w:z -w /w -e EXTRA_CXXFLAGS="${EXTRA_CXXFLAGS:-}" -e BUILD_TYPE="${BUILD_TYPE:-RelWithDebInfo}" \
    bf2142-linux-build bash -c '
  set -e
  J=$(nproc); P=/w/out/linux/prefix; B=/w/out/linux
  if [ ! -f $P/lib/libSDL3.so ]; then echo "== SDL3"
    cmake -S $B/src/SDL3-3.4.20 -B $B/sdl3 -G Ninja -DCMAKE_BUILD_TYPE=Release -DCMAKE_INSTALL_PREFIX=$P \
      -DCMAKE_INSTALL_LIBDIR=lib -DSDL_SHARED=ON -DSDL_STATIC=OFF -DSDL_TEST_LIBRARY=OFF -DSDL_EXAMPLES=OFF > $B/sdl3.log
    cmake --build $B/sdl3 --target install -j $J >> $B/sdl3.log
  fi
  if [ ! -x $P/bin/spirv-cross ]; then echo "== SPIRV-Cross"
    cmake -S $B/src/SPIRV-Cross-vulkan-sdk-1.4.335.0 -B $B/spirv-cross -G Ninja -DCMAKE_BUILD_TYPE=Release \
      -DCMAKE_INSTALL_PREFIX=$P -DSPIRV_CROSS_ENABLE_TESTS=OFF -DSPIRV_CROSS_SHARED=OFF > $B/spirv-cross.log
    cmake --build $B/spirv-cross --target install -j $J >> $B/spirv-cross.log
  fi
  echo "== OpenBF2142"
  cmake -S engine -B $B/engine -G Ninja -DCMAKE_BUILD_TYPE=$BUILD_TYPE -DCMAKE_PREFIX_PATH=$P \
      -DCMAKE_C_COMPILER=clang -DCMAKE_CXX_COMPILER=clang++ -DCMAKE_EXE_LINKER_FLAGS="-stdlib=libc++ -fuse-ld=lld" \
      -DCMAKE_PROGRAM_PATH=$P/bin -DCMAKE_BUILD_RPATH="\$ORIGIN" -DCMAKE_INSTALL_RPATH="\$ORIGIN" \
      -DCMAKE_CXX_FLAGS="-stdlib=libc++ $EXTRA_CXXFLAGS" > $B/engine-configure.log 2>&1 \
      || { tail -40 $B/engine-configure.log; exit 1; }
  cmake --build $B/engine --target bf2142 -j $J > $B/engine-build.log 2>&1 \
      || { grep -nE "FAILED|error:|undefined reference" $B/engine-build.log | head -60; exit 1; }
  mkdir -p $B/bin
  cp -a $B/engine/src/Main/bf2142 $B/bin/
  cp -a $P/lib/libSDL3.so* $B/bin/
  cp -aL /usr/lib64/libc++.so.1 /usr/lib64/libc++abi.so.1 $B/bin/
  ls -la $B/bin
'
