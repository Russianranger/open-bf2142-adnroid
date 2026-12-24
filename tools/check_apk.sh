#!/usr/bin/env bash
# Looks into a finished APK, in the build image (tools/build_apk.sh runs it last): what it says about itself, that
# every part is in it, that the libraries have the functions the app calls, and that it is signed with the key in
# ~/.android/debug.keystore.
#   tools/check_apk.sh <apk>
set -euo pipefail
APK="$1"
APP="$(dirname "$0")/../android/app/src/main/java/io/github/sami16kazah/openbf2142"
TOOLS="$ANDROID_HOME/build-tools/35.0.0" LLVM="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64/bin"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
bad=0
wrong() { echo "APK check: $*" >&2; bad=1; }

"$TOOLS/aapt2" dump badging "$APK" | grep -E '^(package|sdkVersion|minSdkVersion|targetSdkVersion|launchable-activity|native-code)'

unzip -Z1 "$APK" > "$TMP/files"
for f in classes.dex assets/python-stdlib.zip assets/licenses.txt \
         lib/arm64-v8a/lib{main,SDL3,openal,python3.14,ssl_python,crypto_python,c++_shared,bf2142import}.so; do
    grep -qxF "$f" "$TMP/files" || wrong "$f is missing"
done
[ "$(grep -c '^assets/engine/symbols/' "$TMP/files")" -gt 0 ] || wrong "the engine's console tables are missing"
if grep '^lib/.*\.so$' "$TMP/files" | grep -qv '^lib/arm64-v8a/'; then wrong "it has libraries for another processor"; fi

unzip -qo "$APK" 'lib/arm64-v8a/*' -d "$TMP"
for lib in "$TMP"/lib/arm64-v8a/*.so; do
    # 0x4000: it loads with 4 KB and with 16 KB memory pages
    sizes="$("$LLVM/llvm-readelf" -lW "$lib" | awk '$1 == "LOAD" { print $NF }' | sort -u | tr '\n' ' ')"
    echo "$(basename "$lib"): pages $sizes"
    [ "$sizes" = "0x4000 " ] || wrong "$(basename "$lib") does not load on phones with 16 KB memory pages"
done
"$LLVM/llvm-nm" -D --defined-only "$TMP/lib/arm64-v8a/libmain.so" "$TMP/lib/arm64-v8a/libbf2142import.so" > "$TMP/symbols"
grep -q ' SDL_main$' "$TMP/symbols" || wrong "libmain.so has no SDL_main"
for class in GameActivity GameImport; do
    for method in $(grep -oE 'static native [^ ]+ [A-Za-z]+' "$APP/$class.java" | awk '{ print $NF }'); do
        grep -q " Java_io_github_sami16kazah_openbf2142_${class}_$method\$" "$TMP/symbols" || wrong "$class.$method has no native side"
    done
done

signer="$("$TOOLS/apksigner" verify --print-certs "$APK" | sed -n 's/^Signer #1 certificate SHA-256 digest: //p')"
key="$(keytool -list -keystore ~/.android/debug.keystore -storepass android -alias androiddebugkey 2> /dev/null \
    | grep -oE '([0-9A-F]{2}:){31}[0-9A-F]{2}' | tr -d ':' | tr 'A-F' 'a-f')"
echo "signed by $signer"
[ -n "$signer" ] && [ "$signer" = "$key" ] || wrong "it is not signed with the key it was given ($key)"
[ "$bad" = 0 ] && echo "APK check: all there"
exit "$bad"
