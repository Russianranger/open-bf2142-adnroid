#!/usr/bin/env python3
"""Lists singleplayer and co-op at 16, 32 and 64 players in every level's Info/<level>.desc.

The retail levels ship their bot layers (gpm_sp, gpm_coop) at 16 players only; the engine (main.cpp,
"[OpenBF2142 port] Bot games at every size") plays a missing 32 or 64 bot layer with the 16 one and more bots.
This makes the game's menus offer those sizes. The archives stay untouched. The same edit as the app's
MapSizes.java (the launcher runs it after an import). Usage: map_sizes.py <game folder>
"""
import os
import re
import sys

SIZES = ('16', '32', '64')
MODE = re.compile(r'(<mode\s+type="(gpm_sp|gpm_coop)"\s*>)(.*?)(</mode>)', re.S | re.I)
MAPTYPE = re.compile(r'[ \t]*<maptype\b[^>]*players="(\d+)"[^>]*>.*?</maptype>[ \t]*\r?\n?', re.S | re.I)


def edit(text):
    def mode(m):
        body = m.group(3)
        types = list(MAPTYPE.finditer(body))
        sizes = {t.group(1) for t in types}
        base = next((t for t in types if t.group(1) == '16'), None)
        if base is None:
            return m.group(0)
        add = ''
        for size in SIZES:
            if size not in sizes:
                add += re.sub(r'players="16"', 'players="%s"' % size, base.group(0), count=1)
        if not add:
            return m.group(0)
        end = body.rstrip(' \t')
        indent = body[len(end):]
        if not add.endswith('\n'):
            add += '\n'
        return m.group(1) + end + add + indent + m.group(4)
    return MODE.sub(mode, text)


def main():
    game = sys.argv[1]
    changed = 0
    mods = os.path.join(game, 'mods')
    for mod in sorted(os.listdir(mods)):
        levels = next((os.path.join(mods, mod, d) for d in os.listdir(os.path.join(mods, mod))
                       if d.lower() == 'levels'), None) if os.path.isdir(os.path.join(mods, mod)) else None
        if not levels:
            continue
        for level in sorted(os.listdir(levels)):
            info = next((os.path.join(levels, level, d) for d in os.listdir(os.path.join(levels, level))
                         if d.lower() == 'info'), None)
            if not info:
                continue
            desc = next((os.path.join(info, f) for f in os.listdir(info) if f.lower() == level.lower() + '.desc'), None)
            if not desc:
                continue
            with open(desc, encoding='latin-1', newline='') as f:
                text = f.read()
            new = edit(text)
            if new != text:
                with open(desc, 'w', encoding='latin-1', newline='') as f:
                    f.write(new)
                changed += 1
                print('%s/%s: bot games at 16, 32 and 64' % (mod, level))
    print('%d levels changed' % changed)


if __name__ == '__main__':
    main()
