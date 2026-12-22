#!/usr/bin/env bash
# The PC version of the app's game data import: out/host/bf2142-import (the same tools/isextract code).
#   out/host/bf2142-import "<folder with Setup/ and the two patch exes>" out/content
#   out/host/bf2142-import --list "<folder>"            (what would be unpacked)
# Then tools/map_sizes.py out/content, and tools/check_content.py out/content compares the archives with
# DICE's 1.51 fingerprints. Nothing from the installer is run.
set -euo pipefail
cd "$(dirname "$0")/.."
tools/fetch_deps.sh
U=out/host/src/unshield-6f14d7a7a8273ba0fffb21bfd4d0c3736c4eb9ce
mkdir -p out/host/src out/host/cfg/lib
[ -d "$U" ] || tar -xzf deps/unshield-6f14d7a.tar.gz -C out/host/src
cat > out/host/cfg/lib/unshield_config.h <<'H'
#define HAVE_INTTYPES_H 1
#define HAVE_STDBOOL_H 1
#define HAVE_STDINT_H 1
#define HAVE_STDLIB_H 1
#define HAVE_STRINGS_H 1
#define HAVE_STRING_H 1
#define HAVE_SYS_STAT_H 1
#define HAVE_SYS_TYPES_H 1
#define HAVE_UNISTD_H 1
#define HAVE_FNMATCH 1
#define USE_OUR_OWN_MD5 1
#define SIZE_FORMAT "zi"
#define PACKAGE "unshield"
#define VERSION "1.6"
H
printf '#pragma once\n#define UNSHIELD_API\n' > out/host/cfg/libunshield_export.h
cc -O2 -Wall -DISX_MAIN -DHAVE_CONFIG_H -D_FILE_OFFSET_BITS=64 -Iout/host/cfg -I"$U" -I"$U/lib" -I"$U/lib/md5" \
    -o out/host/bf2142-import tools/isextract/isextract.c tools/isextract/rtpatch.c "$U"/lib/*.c "$U/lib/md5/md5c.c" -lz
echo out/host/bf2142-import
