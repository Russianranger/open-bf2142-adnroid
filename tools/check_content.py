#!/usr/bin/env python3
"""Checks a Battlefield 2142 game folder against its own content fingerprints.

std_archive.md5 (the mod's common archives) and every level's archive.md5 hold DICE's striped MD5
fingerprints (the algorithm of the game's generate_md5.py). A match means the archives are exactly the
retail files the fingerprints were made for, e.g. that an import without the 1.50 update still gives
1.51's archives. Usage: check_content.py <game folder> [mod]
"""
import hashlib, os, sys

ORDINALS, BLOCK, MAX_BLOCKS = 10, 16384, 500

def fingerprint(files):
    ctx = [hashlib.md5() for _ in range(ORDINALS)]
    for path in files:
        sz = os.stat(path).st_size
        num_blocks = sz // BLOCK + 1
        with open(path, 'rb') as f:
            if sz > MAX_BLOCKS * BLOCK:
                for _ in range(10):
                    data = f.read(BLOCK)
                    for c in ctx:
                        c.update(data)
                f.seek(max(0, sz - MAX_BLOCKS * BLOCK))
            for block in range(min(MAX_BLOCKS, num_blocks + 1)):
                data = f.read(BLOCK)
                if data:
                    ctx[block % ORDINALS].update(data)
        for c in ctx:
            c.update(str(sz).encode())
    return ['%d %s' % (i, c.hexdigest()) for i, c in enumerate(ctx)]

def ci(root, rel):
    """Case-insensitive path lookup under root."""
    cur = root
    for part in rel.replace('\\', '/').split('/'):
        if not part:
            continue
        hit = next((n for n in os.listdir(cur) if n.lower() == part.lower()), None)
        if hit is None:
            return None
        cur = os.path.join(cur, hit)
    return cur

def main():
    game = sys.argv[1]
    mod = sys.argv[2] if len(sys.argv) > 2 else 'bf2142'
    modp = ci(game, 'mods/' + mod)
    archives = []
    for con in ('ClientArchives.con', 'ServerArchives.con'):
        for line in open(ci(modp, con), encoding='latin1'):
            parts = line.split()
            if len(parts) > 1:
                a = parts[1].replace('\\', '/')
                if not a.lower().startswith('mods'):
                    a = 'mods/%s/%s' % (mod, a)
                archives.append(a.lower())
    archives.sort()
    ok = True
    want = [l.strip() for l in open(ci(modp, 'std_archive.md5')) if l.strip()]
    got = fingerprint([ci(game, a) for a in archives])
    print('common archives:', 'ok' if got == want else 'DIFFERENT')
    ok &= got == want
    levels = ci(modp, 'levels')
    for lv in sorted(os.listdir(levels)):
        d = os.path.join(levels, lv)
        md5 = ci(d, 'archive.md5')
        arcs = sorted(os.path.join(d, n) for n in os.listdir(d) if n.lower() in ('server.zip', 'client.zip'))
        if not md5 or not arcs:
            print('%-24s no fingerprint' % lv)
            continue
        want = [' '.join(l.split()[1:]) for l in open(md5) if l.strip()]
        got = fingerprint(arcs)
        print('%-24s %s' % (lv, 'ok' if got == want else 'DIFFERENT'))
        ok &= got == want
    sys.exit(0 if ok else 1)

if __name__ == '__main__':
    main()
