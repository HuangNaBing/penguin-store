package io.gitee.jesse205.store;

import org.json.JSONObject;

/** 索引里的一个应用条目（合并了 apps[] 的元数据和 packages[] 的最新版本信息）。 */
public class Entry {
    String pkg, name, summary, description, versionName, apkName, hash, signer, apkUrl;
    int versionCode;
    int installedVersionCode = -1;
    String installedVersionName;
    String installedSigner;
    String iconUrl;
    String base;
    String category = "全部";
    android.graphics.Bitmap icon;
    long size;
    /** patches[fromVersionCode] = {apkName|apkUrl, size, hash, targetHash, targetSize} */
    JSONObject patches;
    /** 详情页截图，按索引里 screenshots 的顺序。 */
    java.util.List<String> shots;
    /** 这个版本申请的权限全名，索引里没有就是 null。 */
    java.util.List<String> perms;

    /** 索引里这个包的一个历史版本（只留能直接下载的字段）。 */
    static class Ver {
        int code;
        String name;
        String url;
        String hash;
        long size;
        String apkName;
    }

    /** 索引里所有版本，按 versionCode 从大到小。 */
    java.util.List<Ver> versions;

    /** 拿"这个版本"做一份临时条目去走下载安装，不动原条目（原条目代表最新版）。 */
    Entry forVersion(Ver v) {
        Entry x = new Entry();
        x.pkg = pkg;
        x.name = name;
        x.summary = summary;
        x.description = description;
        x.category = category;
        x.base = base;
        x.icon = icon;
        x.iconUrl = iconUrl;
        x.shots = shots;
        x.perms = perms;
        x.signer = signer;
        x.installedVersionCode = installedVersionCode;
        x.installedVersionName = installedVersionName;
        x.installedSigner = installedSigner;
        x.versionCode = v.code;
        x.versionName = v.name;
        x.apkName = v.apkName != null ? v.apkName : "app.apk";
        x.apkUrl = v.url;
        x.size = v.size;
        x.hash = v.hash;
        // 指定版本一律整包，别让增量补丁把方向搞反
        x.patches = null;
        return x;
    }
}

