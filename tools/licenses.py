#!/usr/bin/env python3
"""The licences of the third-party parts the APK carries, as one text (assets/licenses.txt, and beside each
release). Run by tools/build_apk.sh once everything is unpacked and configured."""
import glob, os, sys

SRC, DEPS = 'out/android/src/', 'out/android/engine/_deps/'
PARTS = [  # name, licence, source, its texts
    ('SDL 3.4.20', 'zlib', 'https://github.com/libsdl-org/SDL', [SRC + 'SDL3-3.4.20/LICENSE.txt']),
    ('OpenAL Soft 1.24.3 (libopenal.so, a library of its own that can be replaced)', 'LGPL-2.0-or-later',
     'https://github.com/kcat/openal-soft/archive/refs/tags/1.24.3.tar.gz',
     [SRC + 'openal-soft-1.24.3/COPYING', SRC + 'openal-soft-1.24.3/BSD-3Clause', SRC + 'openal-soft-1.24.3/LICENSE-pffft']),
    ('CPython 3.14.2', 'PSF-2.0', 'https://www.python.org/ftp/python/3.14.2/',
     ['out/android/python/prefix/lib/python3.14/LICENSE.txt']),
    ("OpenSSL (from CPython's Android package) and LLVM's libc++ (from the Android NDK, with the LLVM exception)",
     'Apache-2.0', 'https://www.openssl.org, https://llvm.org', [SRC + 'SPIRV-Cross-vulkan-sdk-1.4.335.0/LICENSE']),
    ('unshield', 'MIT', 'https://github.com/twogood/unshield', [SRC + 'unshield-*/LICENSE']),
    ('libogg 1.3.5', 'BSD-3-Clause', 'https://github.com/xiph/ogg', [DEPS + 'ogg-src/COPYING']),
    ('libvorbis 1.3.7', 'BSD-3-Clause', 'https://github.com/xiph/vorbis', [DEPS + 'vorbis-src/COPYING']),
    ('Speex 1.2.1', 'BSD-3-Clause', 'https://github.com/xiph/speex', [SRC + 'speex-Speex-1.2.1/COPYING']),
    ('zlib 1.3.1', 'zlib', 'https://github.com/madler/zlib', [DEPS + 'zlib-src/LICENSE']),
]

os.chdir(os.path.join(os.path.dirname(os.path.abspath(__file__)), '..'))
print('OpenBF2142 for Android contains these third-party parts. It contains no files of Battlefield 2142.\n')
for name, licence, source, _ in PARTS:
    print('- %s: %s, %s' % (name, licence, source))
print('- Battlefield-2142-Decomp (the engine): no restrictions, https://github.com/ekwoka/Battlefield-2142-Decomp')
for name, licence, _, texts in PARTS:
    print('\n\n%s\n%s (%s)\n%s\n' % ('=' * 78, name, licence, '=' * 78))
    for text in texts:
        found = glob.glob(text)
        if not found:
            sys.exit('licenses.py: no ' + text)
        print(open(found[0], encoding='utf-8', errors='replace').read().strip())
