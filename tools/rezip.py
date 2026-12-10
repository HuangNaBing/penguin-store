#!/usr/bin/env python3
"""把 APK 里的若干条目替换成新内容，其余条目原样保留压缩字节（用于造"新版本"做增量测试）。

用法: python3 rezip.py old.apk new.apk entry1=file1 [entry2=file2 ...]
"""
import struct
import sys
import zlib

sys.path.insert(0, __file__.rsplit("/", 1)[0])
from pgdelta import parse_zip


def main():
    old_path, new_path = sys.argv[1], sys.argv[2]
    repl = {}
    for a in sys.argv[3:]:
        k, v = a.split("=", 1)
        repl[k] = open(v, "rb").read()

    raw = open(old_path, "rb").read()
    entries, _ = parse_zip(raw)

    out = bytearray()
    central = bytearray()
    for e in entries:
        name = e["name"]
        if name in repl:
            data = repl[name]
            comp = zlib.compressobj(9, zlib.DEFLATED, -15)
            body = comp.compress(data) + comp.flush()
            crc = zlib.crc32(data) & 0xFFFFFFFF
            flags = 0
            method = 8
            usize = len(data)
        else:
            body = raw[e["data_off"]:e["data_off"] + e["csize"]]
            crc = e["crc"]
            flags = struct.unpack_from("<H", raw, e["hdr_off"] + 6)[0]
            method = e["method"]
            usize = e["usize"]

        name_b = name.encode()
        hdr = struct.pack("<IHHHHHIIIHH", 0x04034b50, 20, flags, method, 0, 0x21,
                          crc, len(body), usize, len(name_b), 0) + name_b
        off = len(out)
        out += hdr + body
        central += struct.pack("<IHHHHHHIIIHHHHHII", 0x02014b50, 20, 20, flags, method,
                               0, 0x21, crc, len(body), usize, len(name_b), 0, 0, 0, 0,
                               0, off) + name_b

    cd_off = len(out)
    out += central
    out += struct.pack("<IHHHHIIH", 0x06054b50, 0, 0, len(entries), len(entries),
                       len(central), cd_off, 0)
    open(new_path, "wb").write(out)
    print("wrote %s %d bytes (%d entries, %d replaced)" % (new_path, len(out), len(entries), len(repl)))


if __name__ == "__main__":
    main()