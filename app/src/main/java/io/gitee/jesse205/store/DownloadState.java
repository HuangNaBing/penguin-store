package io.gitee.jesse205.store;

import java.net.HttpURLConnection;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/**
 * 下载与批量更新的共享状态。
 *
 * 这几样东西原来是散在 {@link MainActivity} 里的几个 volatile 字段，批量、取消、安装回调
 * 三边都要读要写，很容易互相踩。收进一个对象之后，谁在改、改成什么，至少集中在一处。
 */
class DownloadState {

    interface Listener {
        void onProgressChanged();
    }

    /** 包名 → 0..100，没有在下载的包不在表里。 */
    private final Map<String, Integer> progress = new HashMap<>();
    /** 批量更新的待办队列。 */
    final ArrayDeque<Entry> queue = new ArrayDeque<>();

    volatile String activePkg;
    volatile boolean cancelled;
    volatile HttpURLConnection conn;
    boolean batchRunning;

    private int lastPct = -1;
    private final Listener listener;

    DownloadState(Listener listener) {
        this.listener = listener;
    }

    /** 每 64 KB 一个回调太密，跨过 2% 才刷新一次列表；100% 必刷。 */
    void set(String pkg, int pct) {
        if (pkg == null) return;
        progress.put(pkg, pct);
        if (pct < 100 && lastPct >= 0 && pct - lastPct < 2) return;
        lastPct = pct;
        listener.onProgressChanged();
    }

    void clear(String pkg) {
        if (pkg == null) return;
        progress.remove(pkg);
        lastPct = -1;
        listener.onProgressChanged();
    }

    int of(String pkg) {
        Integer v = progress.get(pkg);
        return v == null ? -1 : v;
    }

    /** 用户主动取消：断连接、置标志，.part 保留，下次续传。 */
    void cancel() {
        cancelled = true;
        HttpURLConnection c = conn;
        if (c != null) {
            try {
                c.disconnect();
            } catch (Exception ignored) {
            }
        }
    }

    void resetCancel() {
        cancelled = false;
    }
}
