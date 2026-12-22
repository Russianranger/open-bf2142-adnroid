#!/usr/bin/env python3
"""Zips CPython's standard library for the APK's assets, without what a game never uses.

Usage (from the prefix's lib folder): zip_stdlib.py python3.14 out.zip
The app unpacks it into its files (files/python/lib/python3.14) at its first start; the engine finds it through
BF2142_PYTHON_HOME. lib-dynload's extension modules are included: Android lets an app load native code from
its own files.
"""
import os
import sys
import zipfile

SKIP_DIRS = {'test', 'idlelib', 'tkinter', 'turtledemo', 'ensurepip', '__pycache__', 'venv', 'pydoc_data',
             'lib2to3', 'sqlite3', 'tomllib', '_pyrepl'}
SKIP_PREFIXES = ('_test', 'xxlimited', '_xxtestfuzz', '_ctypes_test')


def main():
    src, out = sys.argv[1], sys.argv[2]
    with zipfile.ZipFile(out, 'w', zipfile.ZIP_DEFLATED) as z:
        for root, dirs, files in os.walk(src):
            dirs[:] = sorted(d for d in dirs if d not in SKIP_DIRS)
            for name in sorted(files):
                if name.startswith(SKIP_PREFIXES) or name.endswith(('.pyc', '.exe')):
                    continue
                path = os.path.join(root, name)
                z.write(path, os.path.relpath(path, os.path.dirname(src)))
    print('%s: %.1f MB' % (out, os.path.getsize(out) / 1048576))


if __name__ == '__main__':
    main()
