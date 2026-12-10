# 哈企商店（penguin-store）

一个 36 KB 的 Android 应用商店壳。读标准 F-Droid 索引 `index-v1.json`，列出应用、显示版本、下载并安装 APK。

零第三方依赖：只用 Android framework，没有 AndroidX、没有 Compose、没有 Kotlin 标准库。

## 它解决什么

自建应用分发通常有三种做法：网盘给链接、自写后端 + 客户端、或者上架商店。

这个项目走第四条：**用 F-Droid 的索引格式当协议**。服务端用 `fdroidserver` 生成静态索引，客户端自己实现（就是这个壳），两边都不需要后端服务。

好处是你只需要维护一个静态目录，`rsync` 上去就完事；坏处是得守索引的规矩（签名固定、versionCode 递增）。

## 功能

**多源聚合**：仓库页可加多个源。最多 3 个线程并行拉取（`Executors.newFixedThreadPool(3)`，每个源一份 `SourceResult`，线程之间不共享可变状态），再按包名合并、同包保留 `versionCode` 更高的；单个源失败不影响其他源，状态栏标注失败数量。

**列表**：图标、名称、版本、大小、安装状态。图标来自索引里的 `iconUrl`，取不到时回落到字母头像。

**状态判断**：读本机 `versionCode` 与索引比对，区分「未安装」「可更新」「已安装」。

**签名校验**：比对设备上证书的 SHA-256 与索引 `signer`，不一致时标「需卸载重装」，并且不计入可更新数量。

**下载**：流式写文件，边下边算 SHA-256，不把 APK 读进内存。状态栏写「下载 豌豆荚 3.4 MB / 22.1 MB (15%) 1.2 MB/s · 剩 18s」——速率取 700ms 窗口，避免抖动跳成 0 或虚高。

**安装**：`PackageInstaller` 会话 + 系统确认页回调，处理 `STATUS_PENDING_USER_ACTION`。

**搜索**：搜索框常驻（没有应用时才藏），空格或逗号分词、多词取「与」——搜「微信 聊天」要求两个词都命中；匹配名称、包名、简介、详情，右侧 `×` 一键清空。

**只看更新**：状态行右侧一个开关，只留 `installedVersionCode < versionCode` 的条目；空结果时提示改成「没有可更新的应用」，而不是一直挂着「正在读取索引…」。

**更新提醒**：启动时统计可更新数量，弹 Toast 并发一条通知（Android 13+ 会请求 `POST_NOTIFICATIONS`）。

**兜底**：所有远程源都失败时使用打包进 `assets/` 的索引。

## 不包含

应用截图与长描述排版

分类浏览与排序

增量更新（每次下载完整 APK）

后台定时检查（只在启动时查一次）

静默安装（需要系统签名或 root）

## 构建

需要 JDK 17+、Android SDK（compileSdk 34）。

```bash
./gradlew assembleDebug --no-daemon --no-watch-fs
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`，约 36 KB。

## 服务端

```bash
pip install fdroidserver

# 目录结构
# repo/         APK 与生成的索引
# metadata/     每个应用一个 yml
# config.yml    仓库地址与签名密钥配置

fdroid update
rsync -av --delete repo/ user@host:/var/www/fdroid/repo/
```

`config.yml` 里 `repo_url` 必须与最终对外地址一致，索引里会写死这个值。

## 索引字段说明

壳读取的字段，按 `index-v1.json` 的实际结构：

```jsonc
{
  "apps": [
    {
      "packageName": "io.example.app",
      "localized": { "zh-CN": { "name": "应用名" } },
      "summary": "一句话简介",
      "description": "长描述",
      "suggestedVersionCode": 12
    }
  ],
  "packages": {
    "io.example.app": [
      {
        "versionCode": 12,
        "versionName": "1.2",
        "apkName": "app-12.apk",
        "size": 1234567,
        "hash": "sha256 十六进制",
        "signer": "证书 SHA-256 十六进制",
        "apkUrl": "https://…/app-12.apk",   // 自定义，可选
        "iconUrl": "https://…/icon.webp"    // 自定义，可选
      }
    ]
  }
}
```

`apkUrl` 与 `iconUrl` 是本项目加的扩展字段。标准索引里没有，缺省时壳会退回「仓库地址 + apkName」拼相对路径，图标退回字母头像。

## 权限

索引里每个版本条目多一个 `permissions: ["android.permission.INTERNET", ...]`，由 `mkrepo.py` 用 `aapt2 dump permissions` 从 APK 里抠出来并灌进去，不用手写。老客户端不认识这个字段会直接忽略，所以加它不破坏兼容。

详情页在「详情」下面一栏「权限 · 共 86 项 · 3 项敏感」：按敏感度排序（运行时权限在前），中文标签 + 厂商自定义权限垫一行全名，默认摆 8 条，「展开全部 86 项」铺开。标签只认短名——豌豆荚同时声明了 `android.permission.READ_SETTINGS` 和七个厂商自己的 `com.xxx.launcher.permission.READ_SETTINGS`，段名一样意思一样，不该显示成九条不同权限。

## 签名固定

索引里每个版本带 `signer`（证书的 SHA-256）。安装前拿它和已装版本的实际证书比，不一致就拦下来：

```
if (installedVersionCode > 0 && signer 都不为空 && 不相等) → 弹「签名不一致」
```

对话框里显示两个证书的前 16 位，说明「同一个应用换了签名等于换了个发布者」，默认按钮是取消，要装得手动点「仍要安装」。

三个条件不触发拦截：全新安装、索引没给证书、读不到已装证书（个别 ROM 会拒）。后两个是宁可放过也不误杀——拦错了比放过了更烦人。

## 索引签名

索引可以带签名，防止 CDN/DNS 被劫持后整个目录被换掉。

格式是「JSON 原文 + 标记行 + base64 签名」，签名覆盖标记之前的所有字节：

```
{"repo":{...},"apps":[...],"packages":{...}}
-----PGSTORE-SIGNATURE-----
MEUCIQD+YLB7xL1PaB1ApkNB6cYX3zVJqfRCMU8kydEZ9v12PgIgdLtliepQ4px7YH...
```

ECDSA P-256 + SHA256，公钥硬编码在 `MainActivity.INDEX_PUB_KEY`（X.509 DER 的 base64）。换密钥必须重发客户端，所以密钥要备份。

```bash
python3 tools/signindex.py index.json signed.json keys/index.key
python3 tools/signindex.py --verify signed.json keys/index.pub.pem
```

客户端结果分三档：签名有效、没有签名、签名无效。**无效直接抛弃该源**并记一条错误；没有签名照常加载，但状态栏会标「未签名」。

这有个已知边界：**没签名能被剥离**。攻击者拿到签名索引后把尾部的签名块删掉，就退化成「没有签名」。要堵住得做 TOFU（首次记录公钥/要求签名，之后拒绝无签名），代价是自建源必须签名。现在没做，等真有第三方源再说。

## 离线缓存

每个源的原始字节存到 `files/idx/<url 的 hash>.idx`。拉取失败就用缓存，状态栏标「来自缓存」。这比内置 asset 兜底有用得多——内置的是写死的，缓存的是上次成功拉到的最新数据。

## 批量更新

标题右侧出现「全部更新」，点击后按顺序处理所有可更新项：下载 → 安装 → 等安装回调 → 下一个。跳过两类：签名不一致的，以及被「忽略此版本」的。

跑起来后状态行下面会出现队列面板：`批量更新 2/5`，一行一个应用，分别写「等待」「下载 46%」「已完成」「失败(状态码)」。面板上的「取消」会停掉当前下载并清空队列，已经下完的 `.part` 保留，下次续传。

## 忽略此版本

在详情页给可更新的应用点「忽略此版本」，只忽略**这一个 versionCode**。索引里出了更高版本仍然会提醒——和 F-Droid 的 "Ignore this update" 同一套语义。忽略状态存在 `store` 偏好里的 `ignored_v1`（包名 → 版本号），列表标灰「忽略」，排序也不再把它顶到最上面。定时检查也会读这份表，否则通知里的数字和列表对不上。

## 后台检查

`UpdateCheckReceiver` 用 `AlarmManager.setInexactRepeating` 每 24 小时跑一次，拉索引、比对已装版本、有更新就发通知。不用 WorkManager——那要拖进一整套 androidx，为一天一次的任务不值。

通知点进去不是"打开商店让你自己再点一次全部更新"，而是直接带 `io.gitee.jesse205.store.action.BATCH` 启动主页；主页等索引读完就自动开批量更新（`pendingBatch`，只认第一次创建，转屏不会重跑）。

```bash
# 不点通知也能测这条链路
adb shell am start -a io.gitee.jesse205.store.action.BATCH -n io.gitee.jesse205.store/.MainActivity
```

## 断点续传

下载先写 `<文件名>.part`，下次用 `Range: bytes=N-` 从断点续：

- 服务端回 `206` + `Content-Range: bytes a-b/total` → 接着写
- 回 `200`（服务端忽略 Range）→ 从 0 重来
- 传输完但 `done < total` → 抛「连接中断，已存 X，下次续传」，`.part` 保留
- 校验不过 → 删 `.part`；如果是续传拼出来的，自动整段重下一次再报错

校验一律对 `.part` 整体算 SHA-256，不信任增量哈希。CDN 已验证支持 `Accept-Ranges: bytes`。

## 增量更新（PGDL）

不下载整包，只下补丁。纯 Java，无 native、无 bzip2、无第三方依赖。

**补丁怎么来的。** 服务端解析新旧两个 APK 的 zip 结构，逐个条目比对压缩后的字节：

- 一模一样的条目（CRC 与压缩长度都相同、且字节逐位相等）→ `COPY` 旧包里的区间
- 变了的条目 → 整段放进 `DATA`（原文或 raw deflate）
- 中央目录与 EOCD → `DATA`

所以客户端不需要理解 zip，也不需要解压再重新压缩，只要按指令把字节拼起来。拼完用索引里的 `targetHash` / `targetSize` 校验，再交给 `PackageInstaller`。

**格式 PGDL/1**（大端）：

```
"PGDL" 0x01
0x01 COPY    <off:u64> <len:u32>     从旧包 offset 处拷 len 字节
0x02 DATA    <len:u32> <bytes>       原文
0x03 DEFLATE <len:u32> <bytes>       raw deflate 压缩块
```

**索引扩展。** 每个版本对象下多一个 `patches`，键是「从哪个 versionCode 升上来」：

```json
"patches": {
  "803040000": {
    "apkName": "wdj_834_840.patch",
    "apkUrl": "https://.../wdj_834_840.patch",
    "size": 12548932,
    "hash": "<补丁的 sha256>",
    "targetHash": "<新包的 sha256>",
    "targetSize": 23153289
  }
}
```

**工具。**

```bash
# 生成补丁 + 打印可直接并入索引的 JSON 片段
python3 tools/mkpatch.py old.apk new.apk out.patch [--url https://.../out.patch]

# 参考实现（diff/apply/stat），客户端 Delta.java 与它逐字节一致
python3 tools/pgdelta.py stat old.apk new.apk

# 扫一目录的 APK，给每个旧版本各生成一条"→ 最新版"的补丁，重写索引
python3 tools/mkrepo.py --apks apks --index index.json --out out --keep 3

# 一条命令：构建 → 归档到 apks/ → 出补丁 → 写新索引
APKS=./apks INDEX=./index.json OUT=./out BASE_URL=https://example.com/repo ./tools/release.sh
```

`mkrepo.py` 只给「旧版本 → 最新版本」建补丁，不做版本两两组合——用户手上只会是某个已安装的旧版，终点永远是当前最新。`--keep 3` 表示只保留最近 3 个旧版本，再往前的用户走整包。

**实测。**

| 场景 | 旧包 | 新包 | 补丁 | 占比 |
|---|---|---|---|---|
| 28.3 MB 包，改一个 8 字节配置文件 | 28.30 MB | 28.29 MB | 114 KB | 0.4% |
| 豌豆荚 8.3.4 → 8.4.0.2（真实跨两个大版本） | 38.2 MB | 23.2 MB | 12.5 MB | 54% |
| 本项目 1.8 → 2.0（31 KB 的包，dex 全变） | 25 KB | 31 KB | 26 KB | 86% |

结论很清楚：**补丁大小只跟"变了多少"有关，跟包多大无关**。包里 99% 的资源和 so 没动，就几乎不用传。本项目自己只有 31 KB，全部是 dex，增量没有意义；这功能是给几十兆的包准备的。

**旧的包从哪来。** 用已安装应用自己的 `ApplicationInfo.sourceDir`。读不到（部分 ROM 的 SELinux 限制）就自动回退整包，不会有第二种失败形态。

## 发布：一条命令，地址不用手改

`apkUrl` 和补丁的 `apkUrl` 必须指向上传后拿到的真实短链，而这些域名每次上传都会变。以前是出一次包、手改一次 `index.json`、再重签一次，漏一个就退回"仓库地址+文件名"那种拼不出来的地址。

现在地址记在 `urls.json`（跟着仓库走），构建时自动回填：

```bash
# 出包 + 出补丁 + 看看还缺哪些地址（缺的列在 out/urls.pending.json）
python3 tools/publish.py

# 传完把拿到的地址记账，再跑一次就带上真地址，顺带签名并自检
python3 tools/publish.py --record penguin-store-3.0-release.apk=https://aka.doubaocdn.com/s/xxx

# 只重签名
python3 tools/publish.py --sign-only
```

产物是 `out/index.signed.json`——**要传的是这个**，不是 `out/index.json`。签名不对脚本会直接退出，不会让你把一个客户端验不过的索引传上去。

`urls.json` 里只记 `文件名 → 地址`，换机器、换人接手都能接着用；同一个文件名重复传，以最后一次 `--record` 为准。

## 补丁什么时候别发

补丁大于整包 80% 就直接丢弃。本项目自己 43 KB 全是 dex，任何两个版本之间的 delta 都有整包的 85% 左右，传它不如直接传整包；这条阈值是给"包小、变化大"的场景兜底的，`--keep` 不用改。

## 踩过的坑

**`ArrayAdapter` 的布局根节点必须是 TextView。** `android.R.layout.simple_list_item_2` 的根是 `TwoLineListItem`，构造时不报错，绑数据时抛 `IllegalStateException: ArrayAdapter requires the resource ID to be a TextView`。要么用 `BaseAdapter` 自己 inflate，要么换布局。

**`PackageInstaller.STATUS_PENDING_USER_ACTION = -1`。** 这个负值不是失败，是「会话已就绪，等你确认」。必须从回调 Intent 里取 `EXTRA_INTENT` 并 `startActivity`，否则安装界面永远不出现，用户看到的是静默无反应。

**回调 `PendingIntent` 要 `FLAG_MUTABLE`。** Android 12 起系统要往里面塞 extras，`FLAG_IMMUTABLE` 会让它拿不到结果。

**索引地址的两种形态。** 用户可能给你目录地址，也可能给你索引文件的直链。要都试一遍，否则一个 404 就让人以为服务端坏了。

**签名不同时 `versionCode` 相同也会显示「已安装」。** 只比对版本号会误判，必须读证书。注意 API 28 之前用 `GET_SIGNATURES`，之后用 `GET_SIGNING_CERTIFICATES`。

## 许可证

GPL-3.0-or-later，见 `LICENSE`。