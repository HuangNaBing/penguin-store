package io.gitee.jesse205.store;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * 每天查一次索引，有更新就发通知。用 AlarmManager 的重启保留的定时器，
 * 不引入 WorkManager（那个要带一整套 androidx，不值）。
 */
public class UpdateCheckReceiver extends BroadcastReceiver {

    private static final String TAG = "PenguinStore";
    private static final int REQ = 0x51A7;
    private static final long PERIOD = 24 * 3600 * 1000L;

    public static void schedule(Context c) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            Intent i = new Intent(c, UpdateCheckReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(c, REQ, i, flags);
            am.setInexactRepeating(AlarmManager.ELAPSED_REALTIME,
                    SystemClock.elapsedRealtime() + PERIOD, PERIOD, pi);
        } catch (Exception e) {
            Log.w(TAG, "schedule failed", e);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context ctx = context.getApplicationContext();
        final PendingResult pr = goAsync();
        new Thread(() -> {
            try {
                int n = check(ctx);
                if (n > 0) notify(ctx, n);
            } catch (Exception e) {
                Log.w(TAG, "check failed", e);
            } finally {
                pr.finish();
            }
        }).start();
    }

    private int check(Context ctx) throws Exception {
        String repo = ctx.getSharedPreferences("store", Context.MODE_PRIVATE)
                .getString("repo", MainActivity.DEFAULT_REPO);
        if (repo == null || repo.isEmpty()) return 0;
        String[] candidates = repo.endsWith(".json")
                ? new String[]{repo}
                : new String[]{repo + "/index-v1.json", repo};
        String text = null;
        for (String u : candidates) {
            try {
                text = fetch(u);
                break;
            } catch (Exception ignored) {
            }
        }
        if (text == null) return 0;
        text = strip(text);
        JSONObject root = new JSONObject(text);
        JSONObject packages = root.optJSONObject("packages");
        if (packages == null) return 0;

        PackageManager pm = ctx.getPackageManager();
        java.util.Map<String, Integer> skipMap = ignoredMap(ctx);
        int count = 0;
        JSONArray names = packages.names();
        for (int i = 0; i < names.length(); i++) {
            String pkg = names.optString(i);
            JSONArray vers = packages.optJSONArray(pkg);
            if (vers == null || vers.length() == 0) continue;
            int newest = 0;
            for (int j = 0; j < vers.length(); j++) {
                JSONObject v = vers.optJSONObject(j);
                if (v != null) newest = Math.max(newest, v.optInt("versionCode", 0));
            }
            try {
                int installed = pm.getPackageInfo(pkg, 0).versionCode;
                Integer skip = skipMap.get(pkg);
                if (installed < newest && (skip == null || skip != newest)) count++;
            } catch (Exception ignored) {
                // 没装，不算更新
            }
        }
        return count;
    }

    /** 用户忽略的版本：和索引里的最新版号相同就不算更新。 */
    private static java.util.Map<String, Integer> ignoredMap(Context ctx) {
        java.util.Map<String, Integer> out = new java.util.HashMap<>();
        String raw = ctx.getSharedPreferences("store", Context.MODE_PRIVATE)
                .getString("ignored_v1", null);
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONObject o = new JSONObject(raw);
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                out.put(k, o.optInt(k, 0));
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private static String strip(String text) {
        int i = text.lastIndexOf("\n-----PGSTORE-SIGNATURE-----");
        return i < 0 ? text : text.substring(0, i);
    }

    private static String fetch(String urlStr) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(urlStr).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(20000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "PenguinStore/2.2");
        try {
            if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[32 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                return new String(bos.toByteArray(), "UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }

    private void notify(Context ctx, int n) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            String ch = "updates";
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(ch, "更新提醒",
                        NotificationManager.IMPORTANCE_DEFAULT));
            }
            // 点通知直接开批量更新，不再停在列表让人自己再点一次
            Intent open = new Intent(ctx, MainActivity.class).setAction(MainActivity.ACTION_BATCH);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx, 5, open, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, ch) : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("哈企商店")
                    .setContentText(n + " 个应用有新版本 · 点开直接更新")
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            nm.notify(2, b.build());
        } catch (Exception e) {
            Log.w(TAG, "notify failed", e);
        }
    }
}