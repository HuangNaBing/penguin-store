#!/usr/bin/env python3
"""给索引加签名：JSON 原文 + 标记行 + base64(ECDSA-SHA256 签名)。

客户端（MainActivity.checkSignature）按同样的方式切分：找最后一个标记行，
标记之前的所有字节就是被签名的内容。

用法:
  python3 signindex.py index.json signed.json keys/index.key
  python3 signindex.py --verify signed.json keys/index.pub.pem
"""
import base64
import subprocess
import sys

MARK = b"\n-----PGSTORE-SIGNATURE-----"


def sign(data, key_path):
    p = subprocess.run(["openssl", "dgst", "-sha256", "-sign", key_path],
                       input=data, capture_output=True)
    if p.returncode != 0:
        raise SystemExit("openssl 签名失败：" + p.stderr.decode(errors="replace"))
    return p.stdout


def make(src, dst, key_path):
    data = open(src, "rb").read()
    at = data.rfind(MARK)
    if at >= 0:                       # 已经签过，先剥掉旧签名
        data = data[:at]
    sig = sign(data, key_path)
    open(dst, "wb").write(data + MARK + base64.b64encode(sig))
    print("签名 %d 字节 → %s（签名 %d 字节）" % (len(data), dst, len(sig)))


def verify(path, pub_path):
    data = open(path, "rb").read()
    at = data.rfind(MARK)
    if at < 0:
        raise SystemExit("没有签名块")
    payload, sig = data[:at], base64.b64decode(data[at + len(MARK):])
    open("/tmp/.pgd_sig.bin", "wb").write(sig)
    p = subprocess.run(["openssl", "dgst", "-sha256", "-verify", pub_path,
                        "-signature", "/tmp/.pgd_sig.bin"],
                       input=payload, capture_output=True)
    ok = p.returncode == 0
    print("验签" + ("通过" if ok else "失败") + "：" + p.stdout.decode(errors="replace").strip())
    return 0 if ok else 1


if __name__ == "__main__":
    if sys.argv[1] == "--verify":
        sys.exit(verify(sys.argv[2], sys.argv[3]))
    make(sys.argv[1], sys.argv[2], sys.argv[3])