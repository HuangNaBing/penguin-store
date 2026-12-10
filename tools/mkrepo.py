#!/usr/bin/env python3
"""扫仓库里的 APK，自动生成"每个旧版本 → 最新版"的补丁，并重写索引的 patches 字段。

目录约定（其它布局也认，只要 apk 在扫描范围内）:
  repo/
    apks/<pkg>/<任意名>.apk      # 同一包名的多个版本放一起
    index.json
    patches/<pkg>-<from>-to-<to>.patch

用法:
  python3 mkrepo.py --apks ./apks --index ./index.json --out ./out \
      --base-url https://example.com/repo --keep 3

  --urls F   URL 台账：{"文件名": "真实下载地址"}，用来回填 apkUrl / 补丁 apkUrl
  --keep N   每个应用最多保留最近 N 个旧版本各一条补丁（默认 3，0 表示全都生成）
  --dry-run  只打印将要做什么，不写文件

上传是异步的：先跑本脚本，把 out/urls.pending.json 里列的文件传上去，
用 tools/publish.py --record 文件名=地址 记进台账，再跑一次就会带上真地址。

脚本只处理索引里已存在的包；新包的 apps 条目需要人写（描述、分类这些没法自动编）。
"""
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from pgdelta import diff

AAPT = os.environ.get("AAPT2") or "/home/user/toolchain/android-sdk/build-tools/35.0.0/aapt2"


def sha256_file(path):
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def badging(apk):
    try:
        out = subprocess.run([AAPT, "dump", "badging", apk],
                             capture_output=True, text=True).stdout
    except Exception:
        return None
    pkg = re.search(r"package: name='([^']+)'", out)
    vc = re.search(r"versionCode='(\d+)'", out)
    vn = re.search(r"versionName='([^']*)'", out)
    if not pkg or not vc:
        return None
    return dict(pkg=pkg.group(1), versionCode=int(vc.group(1)),
                versionName=vn.group(1) if vn else "")


def permissions(apk):
    """aapt2 dump permissions → 去重后的权限全名列表；解析不了返回 None。"""
    try:
        out = subprocess.run([AAPT, "dump", "permissions", apk],
                             capture_output=True, text=True, errors="replace").stdout
    except Exception:
        return None
    perms, seen = [], set()
    for line in out.splitlines():
        m = re.match(r"\s*uses-permission: name='([^']+)'", line)
        if not m:
            continue
        name = m.group(1)
        if name in seen:
            continue
        seen.add(name)
        perms.append(name)
    return perms


def scan(root):
    """返回 {pkg: [APK 信息]}，按 versionCode 升序。"""
    found = {}
    for dirpath, _, files in os.walk(root):
        for fn in files:
            if not fn.lower().endswith(".apk"):
                continue
            path = os.path.join(dirpath, fn)
            info = badging(path)
            if not info:
                print("  跳过（不是 APK 或 aapt 解析失败）:", path)
                continue
            info["path"] = path
            info["size"] = os.path.getsize(path)
            found.setdefault(info["pkg"], []).append(info)
    for v in found.values():
        v.sort(key=lambda x: x["versionCode"])
        # 同一 versionCode 只留第一个
        dedup = []
        for apk in v:
            if dedup and dedup[-1]["versionCode"] == apk["versionCode"]:
                continue
            dedup.append(apk)
        v[:] = dedup
    return found


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--apks", required=True, help="APK 所在目录（会递归扫描）")
    ap.add_argument("--index", required=True, help="现有索引 JSON")
    ap.add_argument("--out", required=True, help="输出目录（写 patches/ 和新索引）")
    ap.add_argument("--base-url", default="", help="补丁的下载前缀，留空则只写 apkName")
    ap.add_argument("--urls", default=None, help="URL 台账 JSON，缺省用仓库根的 urls.json（存在才用）")
    ap.add_argument("--keep", type=int, default=3, help="每个应用保留几个旧版本的补丁，0=全部")
    ap.add_argument("--dry-run", action="store_true")
    args = ap.parse_args()

    urls = {}
    urls_path = args.urls
    if urls_path is None and os.path.isfile("urls.json"):
        urls_path = "urls.json"
    if urls_path and os.path.isfile(urls_path):
        with open(urls_path, encoding="utf-8") as f:
            urls = json.load(f)
        print("URL 台账 %s：%d 条" % (urls_path, len(urls)))
    pending = {}

    with open(args.index, encoding="utf-8") as f:
        index = json.load(f)
    packages = index.setdefault("packages", {})

    apks = scan(args.apks)

    # 权限：只要索引里有这个版本，就把 APK 里的 uses-permission 灌进去。
    # 老客户端不认识这个字段会直接忽略，所以加它不破坏兼容。
    if not args.dry_run:
        stamped = 0
        for pkg, versions in apks.items():
            ents = {e.get("versionCode"): e for e in packages.get(pkg, [])}
            for apk in versions:
                tgt = ents.get(apk["versionCode"])
                if tgt is None:
                    continue
                perms = permissions(apk["path"])
                if perms:
                    tgt["permissions"] = perms
                    stamped += 1
        print("权限写入 %d 个版本条目" % stamped)

    patch_dir = os.path.join(args.out, "patches")
    if not args.dry_run:
        os.makedirs(patch_dir, exist_ok=True)

    total_patch = 0
    made = 0
    for pkg, versions in sorted(apks.items()):
        if pkg not in packages:
            print("索引里没有 %s，跳过（请先手写 apps 条目）" % pkg)
            continue
        if len(versions) < 2:
            # 只有一个版本也要回填 apkUrl，否则客户端只能拼"仓库地址+文件名"
            newest = versions[-1]
            tgt = {e["versionCode"]: e for e in packages[pkg]}.get(newest["versionCode"])
            if tgt is not None and not args.dry_run:
                apk_file = os.path.basename(newest["path"])
                url = urls.get(apk_file) or urls.get(tgt.get("apkName", "")) or tgt.get("apkUrl")
                if url:
                    tgt["apkUrl"] = url
                else:
                    pending[tgt.get("apkName") or apk_file] = hashlib.sha256(
                        open(newest["path"], "rb").read()).hexdigest()
            print("%s 只有一个版本，跳过补丁" % pkg)
            continue
        entries = {e["versionCode"]: e for e in packages[pkg]}
        newest = versions[-1]
        olds = versions[:-1]
        if args.keep > 0:
            olds = olds[-args.keep:]

        print("\n%s：最新 %s(%d)，为 %d 个旧版本生成补丁"
              % (pkg, newest["versionName"], newest["versionCode"], len(olds)))
        patches = {}
        for old in olds:
            name = "%s-%d-to-%d.patch" % (pkg.replace(".", "_"), old["versionCode"],
                                          newest["versionCode"])
            dst = os.path.join(patch_dir, name)
            tgt = entries.get(newest["versionCode"])
            if tgt is None:
                print("  索引里没有 %d 这个版本，跳过" % newest["versionCode"])
                continue
            if args.dry_run:
                print("  [dry] %d -> %d" % (old["versionCode"], newest["versionCode"]))
                continue
            with open(old["path"], "rb") as f:
                old_bytes = f.read()
            with open(newest["path"], "rb") as f:
                new_bytes = f.read()
            blob, _ = diff(old_bytes, new_bytes)
            # 补丁省不下东西就别发了：小包上 delta 常常和整包一样大，白占一次请求
            if len(blob) >= 0.8 * len(new_bytes):
                print("  %d -> %d 补丁 %d KB / 整包 %d KB，省不下，丢弃"
                      % (old["versionCode"], newest["versionCode"],
                         len(blob) // 1024, len(new_bytes) // 1024))
                if os.path.exists(dst):
                    os.remove(dst)
                continue
            with open(dst, "wb") as f:
                f.write(blob)
            info = {
                "apkName": name,
                "size": len(blob),
                "hash": hashlib.sha256(blob).hexdigest(),
                "targetHash": hashlib.sha256(new_bytes).hexdigest(),
                "targetSize": len(new_bytes),
                "versionName": newest["versionName"],
            }
            if urls.get(name):
                info["apkUrl"] = urls[name]
            elif args.base_url:
                info["apkUrl"] = args.base_url.rstrip("/") + "/patches/" + name
            else:
                pending[name] = info["hash"]
            patches[str(old["versionCode"])] = info
            total_patch += len(blob)
            made += 1
            print("  %d -> %d  %d KB（%.1f%% of %d KB）"
                  % (old["versionCode"], newest["versionCode"], len(blob) // 1024,
                     100.0 * len(blob) / max(1, len(new_bytes)), len(new_bytes) // 1024))

        if not args.dry_run:
            tgt = entries.get(newest["versionCode"])
            if tgt is not None:
                apk_file = os.path.basename(newest["path"])
                if urls.get(apk_file):
                    tgt["apkUrl"] = urls[apk_file]
                elif urls.get(tgt.get("apkName", "")):
                    tgt["apkUrl"] = urls[tgt["apkName"]]
                elif not tgt.get("apkUrl"):
                    pending[tgt.get("apkName") or apk_file] = hashlib.sha256(
                        open(newest["path"], "rb").read()).hexdigest()
                if patches:
                    tgt["patches"] = patches
                else:
                    tgt.pop("patches", None)

    if not args.dry_run:
        os.makedirs(args.out, exist_ok=True)
        out_index = os.path.join(args.out, "index.json")
        with open(out_index, "w", encoding="utf-8") as f:
            json.dump(index, f, ensure_ascii=False, separators=(",", ":"))
        print("\n写出 %s（%d 字节），补丁 %d 个、合计 %.1f MB"
              % (out_index, os.path.getsize(out_index), made, total_patch / 1048576.0))
        pend_path = os.path.join(args.out, "urls.pending.json")
        with open(pend_path, "w", encoding="utf-8") as f:
            json.dump(pending, f, ensure_ascii=False, indent=1)
        if pending:
            print("待上传 %d 个（上传后用 --record 记账）:" % len(pending))
            for k in sorted(pending):
                print("   ", k)
        else:
            print("所有文件都有下载地址，索引里不会再出现裸 apkName")
    return 0


if __name__ == "__main__":
    sys.exit(main())