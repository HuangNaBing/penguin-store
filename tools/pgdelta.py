#!/usr/bin/env python3
"""PGDelta v2 — APK 感知的增量补丁生成器（服务端）

思路：不按字节块盲扫，而是解析 APK 的 zip 结构。
  - 未变条目（CRC32 与压缩长度都相同）：直接 COPY 旧包里的压缩字节区间
  - 变了的条目：整段 DATA 放进补丁
  - 中央目录 + EOCD：DATA
补丁格式与客户端 Delta.java 完全一致（PGDL/1），客户端只需按 COPY/DATA 顺序拼字节，
不需要理解 zip，也不需要 bzip2 / native 库。

用法:
  python3 pgdelta.py diff  old.apk new.apk out.patch
  python3 pgdelta.py apply old.apk in.patch out.apk
  python3 pgdelta.py stat  old.apk new.apk
"""
import hashlib
import struct
import zlib
import sys
import zipfile

MAGIC = b"PGDL\x01"


def parse_zip(data):
    """返回 (entries, cd_start)。entry: dict(name, hdr_off, hdr_len, data_off, csize, crc)"""
    eocd = data.rfind(b"PK\x05\x06", max(0, len(data) - 70000))
    if eocd < 0:
        raise ValueError("not a zip")
    (count, cd_size, cd_off) = struct.unpack_from("<HII", data, eocd + 10)
    entries = []
    p = cd_off
    for _ in range(count):
        if data[p:p + 4] != b"PK\x01\x02":
            break
        
        crc, csize, usize = struct.unpack_from("<III", data, p + 16)
        nlen, elen, clen = struct.unpack_from("<HHH", data, p + 28)
        loff = struct.unpack_from("<I", data, p + 42)[0]
        method = struct.unpack_from("<H", data, p + 10)[0]
        name = data[p + 46:p + 46 + nlen].decode("utf-8", "replace")
        (hnlen, helen) = struct.unpack_from("<HH", data, loff + 26)
        data_off = loff + 30 + hnlen + helen
        entries.append(dict(name=name, hdr_off=loff, hdr_len=data_off - loff,
                            data_off=data_off, csize=csize, crc=crc,
                            usize=usize, method=method))
        p += 46 + nlen + elen + clen
    return entries, cd_off


def diff(old, new):
    o_entries, _ = parse_zip(old)
    n_entries, n_cd = parse_zip(new)
    old_by_name = {}
    for e in o_entries:
        old_by_name.setdefault(e["name"], e)

    out = bytearray(MAGIC)
    stat = dict(copy=0, data=0, changed=[], added=[], same=0)

    def emit_copy(off, ln):
        if ln <= 0:
            return
        out.extend(b"\x01")
        out.extend(struct.pack(">QI", off, ln))
        stat["copy"] += ln

    def emit_data(b):
        if not b:
            return
        _c = zlib.compressobj(9, zlib.DEFLATED, -15)
        comp = _c.compress(b) + _c.flush()
        if len(comp) + 8 < len(b):
            out.extend(b"\x03")
            out.extend(struct.pack(">I", len(comp)))
            out.extend(comp)
            stat["data"] += len(comp)
        else:
            out.extend(b"\x02")
            out.extend(struct.pack(">I", len(b)))
            out.extend(b)
            stat["data"] += len(b)

    pos = 0  # 新文件已处理到的位置
    for e in n_entries:
        oe = old_by_name.get(e["name"])
        is_dir = e["name"].endswith("/")
        same = (oe is not None and not is_dir
                and oe["csize"] == e["csize"] and oe["crc"] == e["crc"]
                and old[oe["data_off"]:oe["data_off"] + oe["csize"]]
                    == new[e["data_off"]:e["data_off"] + e["csize"]])
        # 两个条目之间若有缝隙（例如签名块、对齐填充），先补上
        if e["hdr_off"] > pos:
            emit_data(new[pos:e["hdr_off"]])
        if same:
            # 本地文件头若逐字节相同就也 COPY，否则 DATA
            oh = old[oe["hdr_off"]:oe["hdr_off"] + oe["hdr_len"]]
            nh = new[e["hdr_off"]:e["hdr_off"] + e["hdr_len"]]
            if oh == nh:
                emit_copy(oe["hdr_off"], oe["hdr_len"])
            else:
                emit_data(nh)
            emit_copy(oe["data_off"], e["csize"])
            stat["same"] += 1
        else:
            seg = new[e["hdr_off"]:e["data_off"] + e["csize"]]
            emit_data(seg)
            (stat["changed"] if oe else stat["added"]).append(e["name"])
        pos = e["data_off"] + e["csize"]

    # 尾部：中央目录 + EOCD（含签名块等全部剩余字节）
    if pos < len(new):
        emit_data(new[pos:])
    return bytes(out), stat


def apply(old, patch):
    if not patch.startswith(MAGIC):
        raise ValueError("bad patch magic")
    out = bytearray()
    p = len(MAGIC)
    n = len(patch)
    while p < n:
        tag = patch[p]
        p += 1
        if tag == 1:
            off, ln = struct.unpack_from(">QI", patch, p)
            p += 12
            out.extend(old[off:off + ln])
        elif tag == 2:
            (ln,) = struct.unpack_from(">I", patch, p)
            p += 4
            out.extend(patch[p:p + ln])
            p += ln
        elif tag == 3:
            (ln,) = struct.unpack_from(">I", patch, p)
            p += 4
            out.extend(zlib.decompress(patch[p:p + ln], -15))
            p += ln
        else:
            raise ValueError("bad tag %d at %d" % (tag, p))
    return bytes(out)


def main(argv):
    if len(argv) < 4:
        print(__doc__)
        return 1
    cmd = argv[1]
    if cmd in ("diff", "stat"):
        old = open(argv[2], "rb").read()
        new = open(argv[3], "rb").read()
        patch, st = diff(old, new)
        if cmd == "diff":
            open(argv[4], "wb").write(patch)
        print("old %d  new %d  patch %d  ratio %.1f%%  (copy %d, data %d)"
              % (len(old), len(new), len(patch),
                 100.0 * len(patch) / max(1, len(new)), st["copy"], st["data"]))
        print("unchanged entries %d, changed %d, added %d"
              % (st["same"], len(st["changed"]), len(st["added"])))
        if st["changed"]:
            print("changed:", ", ".join(st["changed"][:12]))
    elif cmd == "apply":
        old = open(argv[2], "rb").read()
        patch = open(argv[3], "rb").read()
        out = apply(old, patch)
        open(argv[4], "wb").write(out)
        print("out %d bytes  sha256 %s" % (len(out), hashlib.sha256(out).hexdigest()[:16]))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))