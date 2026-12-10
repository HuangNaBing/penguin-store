#!/usr/bin/env bash
# 一条命令出包 + 出补丁 + 重写索引。
#
# 用法（在仓库根目录）:
#   APKS=./apks INDEX=./index.json OUT=./outtools \
#   BASE_URL=https://example.com/repo ./tools/release.sh
#
# 约定:
#   APKS      存放各版本 APK 的目录（同一包名的多个版本放一起）
#   INDEX     现有索引 JSON（apps 条目要人手写）
#   OUT       输出目录，会写入 patches/ 和 index.json
#   BASE_URL  补丁的下载前缀；留空则只写 apkName，客户端退回"仓库地址+文件名"
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APKS="${APKS:-$ROOT/apks}"
INDEX="${INDEX:-$ROOT/index.json}"
OUT="${OUT:-$ROOT/out}"
BASE_URL="${BASE_URL:-}"

source /home/user/toolchain/env.sh
export GRADLE_USER_HOME="${GRADLE_USER_HOME:-/home/user/.gradle2}"
# env.sh 不把 build-tools 放进 PATH，aapt2 在这里补上
BT="$(ls -d "$ANDROID_HOME"/build-tools/* 2>/dev/null | sort -V | tail -1)"
[ -n "$BT" ] && export PATH="$BT:$PATH"

cd "$ROOT"
echo "==> 构建 release"
./gradlew assembleRelease --no-daemon --no-watch-fs -q

APK="app/build/outputs/apk/release/app-release.apk"
VC=$(aapt2 dump badging "$APK" | sed -n "s/.*versionCode='\([0-9]*\)'.*/\1/p" | head -1)
VN=$(aapt2 dump badging "$APK" | sed -n "s/.*versionName='\([^']*\)'.*/\1/p" | head -1)
mkdir -p "$APKS"
cp "$APK" "$APKS/app-$VN-vc$VC.apk"
echo "==> 已归档 $APKS/app-$VN-vc$VC.apk（$(stat -c%s "$APK") 字节）"

echo "==> 生成补丁、回填地址、签名索引"
BASE_URL="$BASE_URL" KEEP="${KEEP:-3}" python3 "$ROOT/tools/publish.py" ${INDEX_URL:+--index-url "$INDEX_URL"}

echo "==> 完成：$OUT/index.signed.json + $OUT/patches/（要传的是 .signed.json）"