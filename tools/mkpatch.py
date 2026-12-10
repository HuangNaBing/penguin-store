#!/usr/bin/env python3
"""生成增量补丁，并输出可直接并入索引的 JSON 片段。

用法:
  python3 mkpatch.py old.apk new.apk out.patch [--url https://.../out.patch]

输出示例:
{
  "8": {
    "apkName": "x-1.8-to-2.0.patch",
    "size": 26769,
    "hash": "<sha256 of patch>",
    "targetHash": "<sha256 of new apk>",
    "targetSize": 31006,
    "versionName": "2.0"
  }
}
把这个对象填进 packages.<pkg>[i].patches 里，键是"旧版本号"。
"""
import hashlib
import json
import os
import re
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from pgdelta import diff


def sha256(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def badging(apk):
    aapt = os.environ.get("AAPT2") or "/home/user/toolchain/android-sdk/build-tools/35.0.0/aapt2"
    try:
        out = subprocess.run([aapt, "dump", "badging", apk], capture_output=True, text=True).stdout
    except Exception:
        return None, None
    vc = re.search(r"versionCode='(\d+)'", out)
    vn = re.search(r"versionName='([^']*)'", out)
    return (int(vc.group(1)) if vc else None,
            vn.group(1) if vn else None)


def main():
    if len(sys.argv) < 4:
        print(__doc__)
        return 1
    old_path, new_path, out_path = sys.argv[1], sys.argv[2], sys.argv[3]
    url = None
    if "--url" in sys.argv:
        url = sys.argv[sys.argv.index("--url") + 1]

    old = open(old_path, "rb").read()
    new = open(new_path, "rb").read()
    patch, st = diff(old, new)
    with open(out_path, "wb") as f:
        f.write(patch)

    old_vc, _ = badging(old_path)
    new_vc, new_vn = badging(new_path)
    entry = {
        "apkName": os.path.basename(out_path),
        "size": len(patch),
        "hash": hashlib.sha256(patch).hexdigest(),
        "targetHash": hashlib.sha256(new).hexdigest(),
        "targetSize": len(new),
    }
    if url:
        entry["apkUrl"] = url
    if new_vn:
        entry["versionName"] = new_vn

    print("old %d -> new %d, patch %d (%.1f%% of new)"
          % (len(old), len(new), len(patch), 100.0 * len(patch) / max(1, len(new))))
    print(json.dumps({str(old_vc if old_vc is not None else "?"): entry},
                     ensure_ascii=False, indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main())