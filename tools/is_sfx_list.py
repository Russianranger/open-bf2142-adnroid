#!/usr/bin/env python3
"""List the files appended to an InstallShield 10.5 "Setup Player" self-extracting exe.

Each entry after the PE image is: name\0 path\0 version\0 decimal-size\0 then size bytes.
Nothing is executed; the exe is only read.
"""
import struct, sys

def pe_end(f):
    d = f.read(4096)
    pe = struct.unpack_from('<I', d, 0x3c)[0]
    nsec = struct.unpack_from('<H', d, pe + 6)[0]
    opt = struct.unpack_from('<H', d, pe + 20)[0]
    sec = pe + 24 + opt
    end = 0
    for i in range(nsec):
        _, vs, va, rs, rp = struct.unpack_from('<8sIIII', d, sec + 40 * i)
        end = max(end, rp + rs)
    return end

def entries(path):
    with open(path, 'rb') as f:
        off = pe_end(f)
        f.seek(0, 2); total = f.tell()
        while off < total:
            f.seek(off)
            head = f.read(1024)
            parts = head.split(b'\0', 4)
            if len(parts) < 5:
                break
            name, rel, ver, size = parts[:4]
            hdr = len(name) + len(rel) + len(ver) + len(size) + 4
            size = int(size)
            yield name.decode('latin1'), rel.decode('latin1'), ver.decode('latin1'), off + hdr, size
            off += hdr + size

if __name__ == '__main__':
    for e in entries(sys.argv[1]):
        print(e)
