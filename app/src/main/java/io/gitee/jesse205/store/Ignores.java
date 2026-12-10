package io.gitee.jesse205.store;

import android.content.Context;

import org.json.JSONObject;

/**
 * 「忽略此版本」：包名 → 被忽略的 versionCode。
 *
 * 只忽略一个具体版本，不是永久忽略这个应用：下一个版本出来还会提醒。
 * 存成 JSON 串放在 SharedPreferences 里，另外在内存里留一份，列表每一行都要问，
 * 每行读一次 prefs 太重。
 */
final class Ignores {

    private static final String KEY = "ignored_v1";
    private static final java.util.Map<String, Integer> cache = new java.util.HashMap<>();
    private static boolean loaded;

    private Ignores() {
    }

    private static void ensure(Context c) {
        if (loaded) return;
        loaded = true;
        cache.clear();
        String raw = prefs(c).getString(KEY, null);
        if (raw == null || raw.isEmpty()) return;
        try {
            JSONObject o = new JSONObject(raw);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                cache.put(k, o.optInt(k, 0));
            }
        } catch (Exception ignored) {
        }
    }

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(IndexStore.PREFS, Context.MODE_PRIVATE);
    }

    static int get(Context c, String pkg) {
        if (pkg == null) return 0;
        ensure(c);
        Integer v = cache.get(pkg);
        return v == null ? 0 : v;
    }

    /** 忽略的就是当前这个版本才算数；索引里出了新版，忽略自动失效。 */
    static boolean isIgnored(Context c, Entry e) {
        return e != null && e.installedVersionCode >= 0 && get(c, e.pkg) == e.versionCode;
    }

    static void set(Context c, String pkg, int versionCode) {
        ensure(c);
        cache.put(pkg, versionCode);
        flush(c);
    }

    static void clear(Context c, String pkg) {
        ensure(c);
        cache.remove(pkg);
        flush(c);
    }

    private static void flush(Context c) {
        JSONObject o = new JSONObject();
        try {
            for (java.util.Map.Entry<String, Integer> en : cache.entrySet()) {
                o.put(en.getKey(), en.getValue());
            }
        } catch (Exception ignored) {
        }
        prefs(c).edit().putString(KEY, o.toString()).apply();
    }

    /** 定时检查在另一个进程外跑，改过之后这里要重读，否则通知还按旧规则算。 */
    static void invalidate() {
        loaded = false;
        cache.clear();
    }
}