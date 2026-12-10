#!/usr/bin/env python3
"""发布一条龙：记账 → 出补丁 → 回填地址 → 签名 → 自检 → 提示还要传什么。

为什么要有它：apkUrl / 补丁 apkUrl 必须指向上传后拿到的真实短链，而这些短链
每次上传都会变。手工改索引容易漏、漏了客户端就退回"仓库地址+文件名"这种拼不出来的
地址。这里把"文件名 → 地址"记成台账 urls.json（跟着仓库走），后续每次出包自动回填。

用法（仓库根目录）:

  # 1) 出包 + 出补丁，看看还缺哪些地址
  python3 tools/publish.py

  # 2) 把文件传上去，把拿到的地址记账（可重复 --record）
  python3 tools/publish.py --record penguin-store-3.0-release.apk=https://aka.doubaocdn.com/s/xxx \
                          --record penguin_store-29-to-30.patch=https://aka.doubaocdn.com/s/yyy

  # 3) 只签名不重建
  python3 tools/publish.py --sign-only

  --index-url URL   这次索引会挂在哪；和客户端 DEFAULT_REPO 不一致就提示需要重编
"""
import argparse
import json
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
TOOLS = os.path.join(ROOT, "tools")
URLS = os.path.join(ROOT, "urls.json")
INDEX = os.path.join(ROOT, "index.json")
OUT = os.path.join(ROOT, "out")
APKS = os.path.join(ROOT, "apks")
KEY = os.path.join(ROOT, "keys", "index.key")
PUB = os.path.join(ROOT, "keys", "index.pub.pem")
MAIN = os.path.join(ROOT, "app/src/main/java/io/gitee/jesse205/store/MainActivity.java")


def load_urls():
    if os.path.isfile(URLS):
        with open(URLS, encoding="utf-8") as f:
            return json.load(f)
    return {}


def save_urls(d):
    with open(URLS, "w", encoding="utf-8") as f:
        json.dump(d, f, ensure_ascii=False, indent=1, sort_keys=True)


def record(pairs):
    d = load_urls()
    for pair in pairs:
        if "=" not in pair:
            raise SystemExit("--record 要写成 文件名=地址：" + pair)
        name, url = pair.split("=", 1)
        name = os.path.basename(name.strip())
        url = url.strip()
        if not url.startswith("http"):
            raise SystemExit("地址不像 URL：" + pair)
        d[name] = url
        print("记账 %s → %s" % (name, url))
    save_urls(d)
    return d


def build():
    cmd = [sys.executable, os.path.join(TOOLS, "mkrepo.py"),
           "--apks", APKS, "--index", INDEX, "--out", OUT,
           "--urls", URLS, "--keep", os.environ.get("KEEP", "3")]
    if not os.path.isfile(URLS):
        cmd = [c for c in cmd if c not in ("--urls", URLS)]
    subprocess.run(cmd, check=True)


def sign():
    signed = os.path.join(OUT, "index.signed.json")
    subprocess.run([sys.executable, os.path.join(TOOLS, "signindex.py"),
                    os.path.join(OUT, "index.json"), signed, KEY], check=True)
    r = subprocess.run([sys.executable, os.path.join(TOOLS, "signindex.py"),
                        "--verify", signed, PUB])
    if r.returncode != 0:
        raise SystemExit("索引自检没过，别传")
    return signed


REQUIRED = ("versionCode", "versionName", "apkName", "size", "hash")


def guard():
    """索引被谁改瘦了就当场拦住：缺 apps[] 会丢名称，缺 iconUrl 会丢图标。"""
    path = os.path.join(OUT, "index.json")
    with open(path, encoding="utf-8") as f:
        idx = json.load(f)
    apps = {a.get("packageName") for a in idx.get("apps", [])}
    bad = []
    for pkg, versions in idx.get("packages", {}).items():
        if pkg not in apps:
            bad.append("%s 没有 apps[] 条目（列表会只剩包名）" % pkg)
        for e in versions:
            miss = [k for k in REQUIRED if not e.get(k)]
            if miss:
                bad.append("%s/%s 缺 %s" % (pkg, e.get("versionCode"), ",".join(miss)))
            if not e.get("iconUrl"):
                bad.append("%s/%s 没有 iconUrl（列表会退成首字色块）" % (pkg, e.get("versionCode")))
    if bad:
        raise SystemExit("索引不完整，不签也不传：\n  " + "\n  ".join(bad))
    print("索引体检通过：%d 个应用，字段齐全" % len(apps))


def client_repo():
    try:
        src = open(MAIN, encoding="utf-8").read()
    except OSError:
        return None
    m = re.search(r'DEFAULT_REPO\s*=\s*"([^"]+)"', src)
    return m.group(1) if m else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--record", action="append", default=[], metavar="NAME=URL")
    ap.add_argument("--sign-only", action="store_true")
    ap.add_argument("--index-url", default="", help="这次索引的公开地址")
    args = ap.parse_args()

    if args.record:
        record(args.record)

    if not args.sign_only:
        build()
    guard()
    signed = sign()
    size = os.path.getsize(signed)

    print("\n== 产物 ==")
    print("  签名索引 %s（%d 字节）← 这个才是要上传的那个" % (signed, size))

    pend = os.path.join(OUT, "urls.pending.json")
    if os.path.isfile(pend):
        with open(pend, encoding="utf-8") as f:
            missing = json.load(f)
        if missing:
            print("  还缺下载地址 %d 个：" % len(missing))
            for k in sorted(missing):
                print("    %s" % k)
            print("  传完用 tools/publish.py --record 文件名=地址 记账，再跑一次")

    cur = client_repo()
    if args.index_url:
        if cur and cur != args.index_url:
            print("\n!! 客户端写死的是 %s\n   本次索引在 %s\n   → 想让已装用户收到这次更新，必须重编客户端改 DEFAULT_REPO"
                  % (cur, args.index_url))
        elif cur:
            print("\n索引地址和客户端一致（%s），这次不用重编客户端" % cur)
    elif cur:
        print("\n提醒：客户端 DEFAULT_REPO 仍是 %s，索引换地址就要重编" % cur)
    return 0


if __name__ == "__main__":
    sys.exit(main())