package io.gitee.jesse205.store;

import android.text.TextUtils;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 索引解析与签名校验。纯逻辑，不碰 UI、不碰网络。 */
public final class IndexParser {

    private static final String TAG = "PenguinStore";

private static final String SIG_MARK = "\n-----PGSTORE-SIGNATURE-----";

/** 索引签名公钥（ECDSA P-256，X.509 DER 的 base64）。换密钥必须重发客户端。 */
    private static final String INDEX_PUB_KEY = "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAEFyXDkt8386XWEw1kKPEYbsIY38yHUpgsHu+F+NpydpwFHL89Kv4RIhPLUAV/zkc3DaWYxsuDRf3GlJCrY8aKYw==";

static List<Entry> parse(String json, String base) throws Exception {
        List<Entry> out = new ArrayList<>();
        JSONObject root = new JSONObject(json);
        JSONArray apps = root.optJSONArray("apps");
        JSONObject packages = root.optJSONObject("packages");
        if (apps == null) return out;

        for (int i = 0; i < apps.length(); i++) {
            JSONObject a = apps.optJSONObject(i);
            if (a == null) continue;
            Entry e = new Entry();
            e.pkg = a.optString("packageName");
            e.base = base;
            e.name = localized(a.optJSONObject("localized"), e.pkg);
            e.summary = a.optString("summary");
            e.description = a.optString("description");
            e.versionCode = a.optInt("suggestedVersionCode", 0);
            JSONArray cats = a.optJSONArray("categories");
            if (cats != null && cats.length() > 0) e.category = cats.optString(0, "全部");

            if (packages != null) {
                JSONArray vers = packages.optJSONArray(e.pkg);
                if (vers != null) {
                    JSONObject best = null;
                    for (int j = 0; j < vers.length(); j++) {
                        JSONObject v = vers.optJSONObject(j);
                        if (v == null) continue;
                        if (best == null || v.optInt("versionCode") > best.optInt("versionCode")) best = v;
                    }
                    // 顺手把能下载的历史版本全收下来，详情页要用
                    java.util.List<Entry.Ver> vs = new ArrayList<>();
                    for (int j = 0; j < vers.length(); j++) {
                        JSONObject v = vers.optJSONObject(j);
                        if (v == null) continue;
                        String u = v.optString("apkUrl");
                        if (TextUtils.isEmpty(u)) continue;
                        Entry.Ver vv = new Entry.Ver();
                        vv.code = v.optInt("versionCode");
                        vv.name = v.optString("versionName");
                        vv.url = u;
                        vv.hash = v.optString("hash");
                        vv.size = v.optLong("size");
                        vv.apkName = v.optString("apkName");
                        vs.add(vv);
                    }
                    if (!vs.isEmpty()) {
                        java.util.Collections.sort(vs, (x1, x2) -> x2.code - x1.code);
                        e.versions = vs;
                    }
                    if (best != null) {
                        e.versionCode = best.optInt("versionCode", e.versionCode);
                        e.versionName = best.optString("versionName");
                        e.apkName = best.optString("apkName");
                        e.size = best.optLong("size");
                        e.hash = best.optString("hash");
                        e.signer = best.optString("signer");
                        e.iconUrl = best.optString("iconUrl");
                        e.apkUrl = best.optString("apkUrl");
                        e.patches = best.optJSONObject("patches");
                        org.json.JSONArray pm = best.optJSONArray("permissions");
                        if (pm == null) pm = a.optJSONArray("permissions");
                        if (pm != null && pm.length() > 0) {
                            e.perms = new ArrayList<>();
                            for (int k = 0; k < pm.length(); k++) {
                                String name = pm.optString(k);
                                if (!TextUtils.isEmpty(name)) e.perms.add(name);
                            }
                        }
                        e.shots = null;
                        org.json.JSONArray sh = best.optJSONArray("screenshots");
                        if (sh == null) sh = a.optJSONArray("screenshots");
                        if (sh != null && sh.length() > 0) {
                            e.shots = new ArrayList<>();
                            for (int k = 0; k < sh.length(); k++) {
                                String u = sh.optString(k);
                                if (!TextUtils.isEmpty(u)) e.shots.add(u);
                            }
                        }
                    }
                }
            }
            out.add(e);
        }
        return out;
    }



static int checkSignature(byte[] raw) {
        byte[] mark;
        try {
            mark = SIG_MARK.getBytes("UTF-8");
        } catch (Exception e) {
            return -1;
        }
        int at = lastIndexOf(raw, mark);
        if (at < 0) return 0;
        try {
            int start = at + mark.length;
            String b64 = new String(raw, start, raw.length - start, "UTF-8").trim();
            byte[] sig = android.util.Base64.decode(b64, android.util.Base64.DEFAULT);
            byte[] der = android.util.Base64.decode(INDEX_PUB_KEY, android.util.Base64.DEFAULT);
            java.security.PublicKey key = java.security.KeyFactory.getInstance("EC")
                    .generatePublic(new java.security.spec.X509EncodedKeySpec(der));
            java.security.Signature s = java.security.Signature.getInstance("SHA256withECDSA");
            s.initVerify(key);
            s.update(raw, 0, at);
            return s.verify(sig) ? 1 : -1;
        } catch (Exception e) {
            Log.w(TAG, "verify index failed", e);
            return -1;
        }
    }



static String stripSignature(String text) {
        int i = text.lastIndexOf(SIG_MARK);
        return i < 0 ? text : text.substring(0, i);
    }



private static int lastIndexOf(byte[] data, byte[] needle) {
        outer:
        for (int i = data.length - needle.length; i >= 0; i--) {
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) continue outer;
            }
            return i;
        }
        return -1;
    }



static String localized(JSONObject localized, String fallback) {
        if (localized == null) return fallback;
        String[] order = {"zh-CN", "zh", "zh-Hans", "en-US", "en"};
        for (String k : order) {
            JSONObject o = localized.optJSONObject(k);
            if (o != null) {
                String n = o.optString("name");
                if (!TextUtils.isEmpty(n)) return n;
            }
        }
        JSONArray names = localized.names();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                JSONObject o = localized.optJSONObject(names.optString(i));
                if (o != null) {
                    String n = o.optString("name");
                    if (!TextUtils.isEmpty(n)) return n;
                }
            }
        }
        return fallback;
    }


}
