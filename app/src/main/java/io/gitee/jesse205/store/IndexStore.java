package io.gitee.jesse205.store;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** 索引的存取：内置资产、磁盘缓存、多源地址解析、最朴素的 HTTP GET。 */
final class IndexStore {

    static final String PREFS = "store";
    static final String KEY_REPOS = "repos";          // 旧版：一行逗号分隔的地址，仅用于迁移
    static final String KEY_SOURCES = "sources_v2";   // 新版：[{"name":..,"url":..}]

    private IndexStore() {
    }

    /** 读 assets 里的内置索引，读不到返回 null。 */
    static String readAsset(Context ctx, String name) {
        InputStream in = null;
        try {
            in = ctx.getAssets().open(name);
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception ex) {
            return null;
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** 一条仓库源。名称只用来显示，真正的身份是 url。 */
    static final class Source {
        String name;
        String url;

        Source(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    /**
     * 同一个索引文件的备用通道。jsDelivr 的 @main 有时缓存十几分钟不刷新，
     * 直连 raw 的代理通道刚拉最新，两边都试、按版本号取新的最省心。
     */
    static final String[][] MIRRORS = {
            {"https://cdn.jsdelivr.net/gh/HuangNaBing/penguin-store@main/docs/index.json",
                    "https://gh-proxy.com/https://raw.githubusercontent.com/HuangNaBing/penguin-store/main/docs/index.json"},
            {"https://raw.githubusercontent.com/HuangNaBing/penguin-store/main/docs/index.json",
                    "https://gh-proxy.com/https://raw.githubusercontent.com/HuangNaBing/penguin-store/main/docs/index.json"},
    };

    /** 索引地址带个时间戳参数：代理和 CDN 都会按完整地址缓存，换个参数就是新资源，免得拿到旧索引。 */
    static String noCache(String url) {
        String u = url;
        String sep = u.indexOf('?') >= 0 ? "&" : "?";
        return u + sep + "t=" + (System.currentTimeMillis() / 60000L);
    }

    /** 给一个源地址找出配套的镜像地址；没有就返回空表。 */
    static List<String> mirrorsFor(String url) {
        List<String> out = new ArrayList<>();
        String u = normalize(url);
        for (String[] pair : MIRRORS) {
            if (normalize(pair[0]).equals(u)) {
                String m = normalize(pair[1]);
                if (!m.equals(u) && !out.contains(m)) out.add(m);
            }
        }
        return out;
    }

    /** 地址去掉结尾斜杠；顺手把主机名当默认名称。 */
    static String normalize(String url) {
        String u = url == null ? "" : url.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    static String guessName(String url) {
        try {
            String h = new java.net.URI(url).getHost();
            if (h != null && !h.isEmpty()) return h;
        } catch (Exception ignored) {
        }
        return url;
    }

    /** 读仓库列表；老版本的逗号串会在这里迁移成列表，空则给一条内置默认源。 */
    static List<Source> sourceList(Context ctx, String fallback) {
        List<Source> out = new ArrayList<>();
        String raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_SOURCES, null);
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(raw);
                for (int i = 0; i < arr.length(); i++) {
                    org.json.JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    String u = normalize(o.optString("url"));
                    if (u.isEmpty() || has(out, u)) continue;
                    String n = o.optString("name");
                    out.add(new Source(n.isEmpty() ? guessName(u) : n, u));
                }
            } catch (Exception ignored) {
            }
            // 用户可能把源删光了：存的是合法 JSON 就照原样返回，别再偷偷补回默认源
            return out;
        }

        // 迁移：旧版把多个地址塞在一个字符串里
        String legacy = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_REPOS, null);
        if (legacy != null) {
            for (String part : legacy.split("[\\s,;]+")) {
                String u = normalize(part);
                if (!u.isEmpty() && isUsable(u) && !has(out, u)) out.add(new Source(guessName(u), u));
            }
        }
        if (out.isEmpty()) {
            String u = normalize(fallback);
            if (!u.isEmpty()) out.add(new Source("哈企源", u));
        }
        saveSources(ctx, out);
        return out;
    }

    /** 早期版本写死过内网/回环地址，那些必然连不上。 */
    static boolean isUsable(String url) {
        return !(url.contains("9.104.124.182") || url.contains("127.0.0.1")
                || url.contains("192.168.") || url.contains("10.0.2.2"));
    }

    private static boolean has(List<Source> list, String url) {
        for (Source s : list) if (s.url.equals(url)) return true;
        return false;
    }

    static void saveSources(Context ctx, List<Source> list) {
        org.json.JSONArray arr = new org.json.JSONArray();
        StringBuilder flat = new StringBuilder();
        for (Source s : list) {
            org.json.JSONObject o = new org.json.JSONObject();
            try {
                o.put("name", s.name);
                o.put("url", s.url);
            } catch (Exception ignored) {
            }
            arr.put(o);
            if (flat.length() > 0) flat.append(",");
            flat.append(s.url);
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_SOURCES, arr.toString())
                // 同时维护旧键：万一回滚到老版本，至少地址还在
                .putString(KEY_REPOS, flat.toString())
                .apply();
    }

    static void addSource(Context ctx, String name, String url, String fallback) {
        List<Source> list = sourceList(ctx, fallback);
        String u = normalize(url);
        for (Source s : list) {
            if (s.url.equals(u)) {
                s.name = name == null || name.isEmpty() ? s.name : name;
                saveSources(ctx, list);
                return;
            }
        }
        list.add(new Source(name == null || name.isEmpty() ? guessName(u) : name, u));
        saveSources(ctx, list);
    }

    static void removeSource(Context ctx, String url, String fallback) {
        List<Source> list = sourceList(ctx, fallback);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).url.equals(normalize(url))) list.remove(i);
        }
        saveSources(ctx, list);
    }

    /** 只要能开出一条地址就能用；给下载回落用。 */
    static List<String> sources(Context ctx, String fallback) {
        List<String> out = new ArrayList<>();
        for (Source s : sourceList(ctx, fallback)) out.add(s.url);
        return out;
    }

    /** 每个源的原始字节缓存到 files/idx/<url hash>.idx。 */
    static File cacheFile(Context ctx, String url) {
        File d = new File(ctx.getFilesDir(), "idx");
        if (!d.exists()) d.mkdirs();
        return new File(d, Integer.toHexString(url.hashCode()) + ".idx");
    }

    static void writeCache(Context ctx, String url, byte[] raw) {
        try (FileOutputStream os = new FileOutputStream(cacheFile(ctx, url))) {
            os.write(raw);
        } catch (Exception ignored) {
        }
    }

    static byte[] readCache(Context ctx, String url) {
        try {
            File f = cacheFile(ctx, url);
            if (!f.isFile() || f.length() <= 0 || f.length() > 8 * 1024 * 1024) return null;
            byte[] b = new byte[(int) f.length()];
            try (FileInputStream in = new FileInputStream(f)) {
                int off = 0, n;
                while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
                return off == b.length ? b : null;
            }
        } catch (Exception e) {
            return null;
        }
    }

    static byte[] http(String urlStr) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "PenguinStore/0.1");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return bos.toByteArray();
            }
        } finally {
            c.disconnect();
        }
    }
}