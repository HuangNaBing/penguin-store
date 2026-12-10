package io.gitee.jesse205.store;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * 最小可用商店壳：读 F-Droid 索引 index-v1.json，列出应用，点开可下载安装。
 * 只用 Android 框架，无任何第三方依赖。
 */
public class MainActivity extends Activity {

    private static final String TAG = "PenguinStore";
    private static final String PREFS = IndexStore.PREFS;
    private static final String KEY_REPO = "repo";
    private static final String ACTION_INSTALL_RESULT = "io.gitee.jesse205.store.INSTALL_RESULT";
    /** 从通知点进来：索引读完就直接开批量更新。 */
    static final String ACTION_BATCH = "io.gitee.jesse205.store.action.BATCH";
    static final String EXTRA_BATCH = "batch";
    /** 默认源：哈企商店索引。换仓库时改这一行。 */
    static final String DEFAULT_REPO =
            "https://cdn.jsdelivr.net/gh/HuangNaBing/penguin-store@main/docs/index.json";

    private String sourceSig;
    private TextView emptyView;
    private TextView batchBtn;
    private final DownloadState dl = new DownloadState(() -> {
        // 回调来自下载线程，队列面板和列表都得回主线程改
        MainActivity.this.ui.post(() -> {
            if (MainActivity.this.adapter != null) MainActivity.this.adapter.notifyDataSetChanged();
            renderQueue();
        });
    });
    int cBg, cCard, cText, cSub, cAccent, cStroke;
    private TextView status;
    private TextView updToggle;
    private android.widget.HorizontalScrollView suggestScroll;
    private LinearLayout suggestBar;
    private static final String RECENT_SEARCH_KEY = "recent_search_v1";
    private boolean onlyUpd;
    private final List<String> tokens = new ArrayList<>();
    private LinearLayout queuePanel;
    private TextView queueTitle;
    private LinearLayout queueRows;
    private ListView list;
    private final List<Entry> entries = new ArrayList<>();
    private final List<Entry> allEntries = new ArrayList<>();
    private EditText searchInput;
    private LinearLayout searchBar;
    private android.widget.Spinner categorySpinner;
    private android.widget.Spinner sortSpinner;
    /** 0=可更新优先 1=名称 2=体积小到大 */
    private int sortMode = 0;
    private String selectedCategory = "全部";
    private boolean fillingCategories = false;
    private String keyword = "";
    private EntryAdapter adapter;
    private static MainActivity instance;
    private String repoBase;
    private String currentBase = "";
    private final Handler ui = new Handler(Looper.getMainLooper());

    private BroadcastReceiver installReceiver;
    private TextView ptrView;
    private int ptrHeight;
    private boolean refreshing;
    /** 通知点进来要看的是"直接开更新"，得等索引读完再启动。 */
    private boolean pendingBatch;

    static MainActivity getInstance() {
        return instance;
    }

    public void startInstall(Entry e) {
        startInstallInternal(e);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        instance = this;
        // 从通知进来：执行完这一次就不再算，避免转屏重建时又跑一遍
        pendingBatch = savedInstanceState == null
                && (ACTION_BATCH.equals(getIntent().getAction())
                || getIntent().getBooleanExtra(EXTRA_BATCH, false));

        int[] t = Theme.palette(this);
        cBg = t[0];
        cCard = t[1];
        cText = t[2];
        cSub = t[3];
        cAccent = t[4];
        cStroke = t[5];

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(cBg);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(cBg);
            getWindow().setNavigationBarColor(cBg);
        }

        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        titleRow.setPadding(dp(18), dp(14), dp(8), dp(4));

        TextView title = new TextView(this);
        title.setText("哈企商店");
        title.setTextSize(21);
        title.setTextColor(cText);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        batchBtn = new TextView(this);
        batchBtn.setText("全部更新");
        batchBtn.setTextSize(12.5f);
        batchBtn.setTextColor(cAccent);
        batchBtn.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        batchBtn.setGravity(android.view.Gravity.CENTER);
        batchBtn.setPadding(dp(12), 0, dp(12), 0);
        batchBtn.setBackground(roundSolid(night() ? 0x26317AF7 : 0x140A59F7, 15));
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
        bblp.leftMargin = dp(2);
        bblp.rightMargin = dp(2);
        batchBtn.setVisibility(View.GONE);
        batchBtn.setOnClickListener(v -> startBatch());
        titleRow.addView(batchBtn, bblp);

        ImageView gear = iconButton(R.drawable.ic_settings, cSub);
        titleRow.addView(gear);
        root.addView(titleRow);

        gear.setOnClickListener(v -> {
            startActivity(new android.content.Intent(MainActivity.this, SourcesActivity.class));
            overridePendingTransition(R.anim.ps_in_right, R.anim.ps_out_left);
        });

        // 搜索框常驻：胶囊容器 + 居中的放大镜，图标与输入框各自由容器排布，避免用 compound drawable 跟着字基线跑
        searchBar = new LinearLayout(this);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        searchBar.setBackground(round(cCard, cStroke, 20));

        ImageView mag = new ImageView(this);
        mag.setImageResource(R.drawable.ic_search);
        mag.setColorFilter(cSub);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(16), dp(16));
        ilp.leftMargin = dp(14);
        ilp.rightMargin = dp(10);
        searchBar.addView(mag, ilp);

        searchInput = new EditText(this);
        searchInput.setSingleLine(true);
        searchInput.setHint("搜索名称、包名、简介");
        searchInput.setTextSize(14);
        searchInput.setTextColor(cText);
        searchInput.setHintTextColor(cSub);
        searchInput.setBackground(null);
        searchInput.setPadding(0, 0, 0, 0);
        searchInput.setMinHeight(0);
        searchInput.setMinimumHeight(0);
        searchInput.setIncludeFontPadding(false);
        searchInput.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.rightMargin = dp(2);
        searchBar.addView(searchInput, tlp);

        final TextView clearBtn = new TextView(this);
        clearBtn.setText("×");
        clearBtn.setTextSize(17);
        clearBtn.setTextColor(cSub);
        clearBtn.setGravity(android.view.Gravity.CENTER);
        clearBtn.setPadding(dp(8), 0, dp(12), 0);
        clearBtn.setVisibility(View.GONE);
        clearBtn.setOnClickListener(v -> searchInput.setText(""));
        searchBar.addView(clearBtn, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40));
        slp.leftMargin = dp(18);
        slp.rightMargin = dp(18);
        slp.bottomMargin = dp(6);
        root.addView(searchBar, slp);

        // 搜索建议条：空框时给"最近搜过的"，打字时给"猜你要搜"
        suggestScroll = new android.widget.HorizontalScrollView(this);
        suggestScroll.setHorizontalScrollBarEnabled(false);
        suggestScroll.setVisibility(View.GONE);
        suggestBar = new LinearLayout(this);
        suggestBar.setOrientation(LinearLayout.HORIZONTAL);
        suggestBar.setGravity(android.view.Gravity.CENTER_VERTICAL);
        suggestScroll.addView(suggestBar);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sblp.leftMargin = dp(18);
        sblp.rightMargin = dp(18);
        sblp.bottomMargin = dp(2);
        root.addView(suggestScroll, sblp);

        searchInput.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(android.text.Editable e) {
                String raw = e.toString().trim().toLowerCase();
                keyword = raw;
                tokens.clear();
                // 空格/逗号分词，多词之间是"与"：搜"微信 聊天"要两个都命中
                for (String t : raw.split("[\\s,，、]+")) if (!t.isEmpty()) tokens.add(t);
                clearBtn.setVisibility(e.length() > 0 ? View.VISIBLE : View.GONE);
                applyFilter();
                updateSuggest();
            }
        });

        searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.setOnEditorActionListener((v, actionId, ev) -> {
            if (!keyword.isEmpty()) recordSearch(keyword);
            updateSuggest();
            return false;
        });

        categorySpinner = new android.widget.Spinner(this);
        categorySpinner.setVisibility(View.GONE);
        sortSpinner = new android.widget.Spinner(this);
        ArrayAdapter<String> sa = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item,
                new String[]{"可更新优先", "名称 A→Z", "体积 小→大"});
        sortSpinner.setAdapter(sa);
        sortSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                if (sortMode == pos) return;
                sortMode = pos;
                applyFilter();
            }

            @Override
            public void onNothingSelected(AdapterView<?> p) {
            }
        });

        LinearLayout filterRow = new LinearLayout(this);
        filterRow.setOrientation(LinearLayout.HORIZONTAL);
        filterRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        filterRow.addView(categorySpinner, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.4f));
        LinearLayout.LayoutParams splp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        splp.leftMargin = dp(6);
        filterRow.addView(sortSpinner, splp);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = dp(18);
        clp.rightMargin = dp(18);
        root.addView(filterRow, clp);
        categorySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (fillingCategories) return;
                Object item = parent.getItemAtPosition(position);
                selectedCategory = item == null ? "全部" : item.toString();
                applyFilter();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        statusRow.setPadding(dp(19), dp(2), dp(18), dp(8));

        status = new TextView(this);
        status.setTextSize(12);
        status.setTextColor(cSub);
        status.setSingleLine(true);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        statusRow.addView(status, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        updToggle = new TextView(this);
        updToggle.setText("只看更新");
        updToggle.setTextSize(12);
        updToggle.setTextColor(cSub);
        updToggle.setPadding(dp(10), dp(2), 0, dp(2));
        updToggle.setOnClickListener(v -> {
            onlyUpd = !onlyUpd;
            updToggle.setTextColor(onlyUpd ? cAccent : cSub);
            updToggle.setText(onlyUpd ? "显示全部" : "只看更新");
            applyFilter();
        });
        statusRow.addView(updToggle);

        root.addView(statusRow);

        // 批量更新队列面板：谁在跑、还有几个、每个到哪一步，都在这一块里看
        queuePanel = new LinearLayout(this);
        queuePanel.setOrientation(LinearLayout.VERTICAL);
        queuePanel.setBackground(round(cCard, cStroke, 14));
        queuePanel.setPadding(dp(14), dp(10), dp(14), dp(10));
        queuePanel.setVisibility(View.GONE);

        LinearLayout qHead = new LinearLayout(this);
        qHead.setOrientation(LinearLayout.HORIZONTAL);
        qHead.setGravity(android.view.Gravity.CENTER_VERTICAL);

        queueTitle = new TextView(this);
        queueTitle.setTextSize(13);
        queueTitle.setTextColor(cText);
        queueTitle.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        qHead.addView(queueTitle, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView qCancel = new TextView(this);
        qCancel.setText("取消");
        qCancel.setTextSize(12);
        qCancel.setTextColor(cAccent);
        qCancel.setPadding(dp(10), dp(2), 0, dp(2));
        qCancel.setOnClickListener(v -> stopBatch());
        qHead.addView(qCancel);
        queuePanel.addView(qHead);

        queueRows = new LinearLayout(this);
        queueRows.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams qrlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qrlp.topMargin = dp(4);
        queuePanel.addView(queueRows, qrlp);

        LinearLayout.LayoutParams qplp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        qplp.leftMargin = dp(16);
        qplp.rightMargin = dp(16);
        qplp.bottomMargin = dp(6);
        root.addView(queuePanel, qplp);

        // 下拉刷新头：高度从 0 长出来，松手过阈值就重新拉索引
        ptrView = new TextView(this);
        ptrView.setGravity(android.view.Gravity.CENTER);
        ptrView.setTextSize(12);
        ptrView.setTextColor(cSub);
        root.addView(ptrView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0));

        list = new ListView(this);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        list.setClipToPadding(false);
        list.setPadding(0, dp(2), 0, dp(12));
        list.setBackgroundColor(cCard);
        root.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        emptyView = new TextView(this);
        emptyView.setText("正在读取索引…");
        emptyView.setTextSize(13);
        emptyView.setTextColor(cSub);
        emptyView.setGravity(android.view.Gravity.CENTER);
        emptyView.setPadding(dp(30), dp(60), dp(30), 0);
        ((android.view.ViewGroup) list.getParent()).addView(emptyView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);

        adapter = new EntryAdapter(entries);
        list.setAdapter(adapter);
        list.setEmptyView(emptyView);
        final float[] downY = {0};
        final boolean[] armed = {false};
        list.setOnTouchListener((v, ev) -> {
            switch (ev.getActionMasked()) {
                case android.view.MotionEvent.ACTION_DOWN:
                    downY[0] = ev.getY();
                    armed[0] = false;
                    break;
                case android.view.MotionEvent.ACTION_MOVE: {
                    if (refreshing) break;
                    if (list.canScrollVertically(-1)) {
                        if (ptrHeight > 0) setPtrHeight(0);
                        break;
                    }
                    float dy = ev.getY() - downY[0];
                    int want = (int) Math.min(dp(64), Math.max(0, dy * 0.5f));
                    if (want > 0) {
                        setPtrHeight(want);
                        ptrView.setText(want >= dp(48) ? "松手刷新" : "下拉刷新");
                        armed[0] = want >= dp(48);
                        return true;
                    }
                    break;
                }
                case android.view.MotionEvent.ACTION_UP:
                case android.view.MotionEvent.ACTION_CANCEL:
                    if (armed[0] && !refreshing) {
                        startPullRefresh();
                    } else {
                        setPtrHeight(0);
                    }
                    armed[0] = false;
                    break;
            }
            return false;
        });

        list.setOnItemLongClickListener((parent, view, position, id) -> {
            Entry e = entries.get(position);
            showEntryMenu(e);
            return true;
        });

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Entry e = entries.get(position);
                if (!keyword.isEmpty()) recordSearch(keyword);
                if (dl.of(e.pkg) >= 0) {
                    cancelDownload(e);
                    return;
                }
                DetailActivity.current = e;
                startActivity(new android.content.Intent(MainActivity.this, DetailActivity.class));
                overridePendingTransition(R.anim.ps_in_right, R.anim.ps_out_left);
            }
        });

        List<String> src = IndexStore.sources(this, DEFAULT_REPO);
        repoBase = src.isEmpty() ? DEFAULT_REPO : src.get(0);
        sourceSig = android.text.TextUtils.join("|", src);

        registerInstallReceiver();
        UpdateCheckReceiver.schedule(this);
        loadIndex();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从仓库管理页回来：源被加了/删了，就重新拉一遍
        List<String> now = IndexStore.sources(this, DEFAULT_REPO);
        String sig = android.text.TextUtils.join("|", now);
        if (sourceSig != null && !sig.equals(sourceSig)) {
            sourceSig = sig;
            repoBase = now.isEmpty() ? DEFAULT_REPO : now.get(0);
            loadIndex();
            return;
        }
        // 从系统卸载界面回来：版本号可能变了，重新读一遍包信息就够，不用重新拉索引
        if (!allEntries.isEmpty()) {
            queryInstalled(allEntries);
            applyFilter();
        }
    }

    // ---------- 索引加载 ----------

            private void setPtrHeight(int h) {
        ptrHeight = h;
        android.view.ViewGroup.LayoutParams lp = ptrView.getLayoutParams();
        lp.height = h;
        ptrView.setLayoutParams(lp);
        ptrView.setAlpha(Math.min(1f, h / (float) Math.max(1, dp(36))));
    }

    private void startPullRefresh() {
        refreshing = true;
        ptrView.setText("正在刷新…");
        setPtrHeight(dp(36));
        loadIndex();
    }

    private void endPullRefresh() {
        if (!refreshing) {
            setPtrHeight(0);
            return;
        }
        refreshing = false;
        ptrView.setText("已更新");
        ptrView.postDelayed(() -> setPtrHeight(0), 420);
    }

    private void loadIndex() {
        final List<String> list = IndexStore.sources(this, repoBase);
        // 源被删光时不报错，直接落回内置索引，用户随时可以在齿轮里加回来
        setStatus(list.isEmpty() ? "没有仓库，用内置索引"
                : "正在读取 " + list.size() + " 个源…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.util.LinkedHashMap<String, Entry> merged = new java.util.LinkedHashMap<>();
                StringBuilder errs = new StringBuilder();
                int okSources = 0;
                int signedSources = 0;
                int cachedSources = 0;
                // 一个源可以带几条镜像地址（同一个文件的不同通道），拉到哪份算哪份，
                // 合并时按版本号取新的，所以主通道缓存旧了也不会把新版本盖住
                final int groups = list.size();
                final boolean[] gOk = new boolean[groups];
                final boolean[] gSigned = new boolean[groups];
                final boolean[] gCached = new boolean[groups];
                final String[] gErr = new String[groups];
                List<String[]> flat = new ArrayList<>();
                for (int gi = 0; gi < groups; gi++) {
                    flat.add(new String[]{list.get(gi), String.valueOf(gi), "0"});
                    for (String m : IndexStore.mirrorsFor(list.get(gi))) {
                        flat.add(new String[]{m, String.valueOf(gi), "1"});
                    }
                }
                // 并行拉：源多了串行等一圈要好几秒，这里最多同时跑 3 路
                java.util.concurrent.ExecutorService pool =
                        java.util.concurrent.Executors.newFixedThreadPool(3);
                List<java.util.concurrent.Future<Object[]>> jobs = new ArrayList<>();
                for (final String[] f : flat) {
                    jobs.add(pool.submit(() -> new Object[]{
                            Integer.valueOf(f[1]), f[2], fetchSource(f[0])}));
                }
                pool.shutdown();
                for (java.util.concurrent.Future<Object[]> job : jobs) {
                    Object[] got;
                    try {
                        got = job.get();
                    } catch (Exception ex) {
                        continue;
                    }
                    int gi = (Integer) got[0];
                    boolean mirror = "1".equals(got[1]);
                    SourceResult r = (SourceResult) got[2];
                    if (!r.ok) {
                        // 镜像失败不打扰用户：主地址通了就当它不存在
                        if (!mirror && gErr[gi] == null) gErr[gi] = r.err;
                        continue;
                    }
                    gOk[gi] = true;
                    if (r.signed) gSigned[gi] = true;
                    if (r.cached) gCached[gi] = true;
                    for (Entry e : r.entries) {
                        Entry old = merged.get(e.pkg);
                        if (old == null || e.versionCode > old.versionCode) merged.put(e.pkg, e);
                    }
                }
                for (int gi = 0; gi < groups; gi++) {
                    if (gOk[gi]) {
                        okSources++;
                        if (gSigned[gi]) signedSources++;
                        if (gCached[gi]) cachedSources++;
                    } else if (gErr[gi] != null) {
                        if (errs.length() > 0) errs.append(" | ");
                        errs.append(gErr[gi]);
                    }
                }

                boolean offline = false;
                if (merged.isEmpty()) {
                    String baked = IndexStore.readAsset(MainActivity.this, "index-v1.json");
                    if (baked != null) {
                        try {
                            currentBase = DEFAULT_REPO;
                            for (Entry e : IndexParser.parse(baked, DEFAULT_REPO)) merged.put(e.pkg, e);
                            offline = true;
                        } catch (Exception ignored) {}
                    }
                }
                final boolean usedBaked = offline;
                if (merged.isEmpty()) {
                    ui.post(new Runnable() {
                        @Override
                        public void run() {
                            status.setText("读取失败：" + (errs.length() > 0 ? errs : "无数据"));
                        }
                    });
                    return;
                }

                List<Entry> values = new ArrayList<>(merged.values());
                sortEntries(values);
                final List<Entry> parsed = values;
                final int ok = okSources;
                final int signedN = signedSources;
                final int cachedN = cachedSources;
                final String errText = errs.toString();
                ui.post(new Runnable() {
                    @Override
                    public void run() {
                        allEntries.clear();
                        allEntries.addAll(parsed);
                        queryInstalled(allEntries);
                        loadIcons(allEntries);
                        searchBar.setVisibility(allEntries.isEmpty() ? View.GONE : View.VISIBLE);
                        fillCategories();
                        updateSuggest();
                        int upd = countUpdatable();
                        applyFilter();
                        if (usedBaked) {
                            status.setText("离线模式 · 内置索引（" + allEntries.size() + " 个应用）");
                        } else {
                            String tag = cachedN > 0 ? " · 来自缓存"
                                    : (signedN == ok ? " · 已验签" : (signedN > 0 ? " · 部分验签" : " · 未签名"));
                            status.setText("源 " + ok + "/" + list.size() + tag);
                            if (ok < list.size()) status.append(" · " + (list.size() - ok) + " 个源失败");
                        }
                        refreshBatchButton();
                        if (upd > 0) notifyUpdates(upd);
                        endPullRefresh();
                        if (pendingBatch) {
                            pendingBatch = false;
                            startBatch();
                        }
                    }
                });
            }
        }).start();
    }

    /** 一个源的完整活：拉取 → 缓存回退 → 验签 → 解析。多源时几个源各在一个线程里跑。 */
    private SourceResult fetchSource(String base) {
        SourceResult r = new SourceResult();
        String[] candidates = base.endsWith(".json")
                ? new String[]{base}
                : new String[]{base + "/index-v1.json", base};
        byte[] raw = null;
        for (String u : candidates) {
            try {
                raw = IndexStore.http(IndexStore.noCache(u));
                IndexStore.writeCache(this, u, raw);
                break;
            } catch (Exception ex) {
                r.err = (r.err == null ? "" : r.err + " | ") + ex.getMessage();
            }
        }
        if (raw == null) {
            for (String u : candidates) {
                raw = IndexStore.readCache(this, u);
                if (raw != null) {
                    r.cached = true;
                    break;
                }
            }
        }
        if (raw == null) return r;
        int sig = IndexParser.checkSignature(raw);
        if (sig < 0) {
            r.err = "索引签名无效，已拒绝";
            return r;
        }
        r.signed = sig > 0;
        try {
            r.entries = IndexParser.parse(IndexParser.stripSignature(new String(raw, "UTF-8")), base);
            r.ok = true;
        } catch (Exception ex) {
            r.err = "解析失败:" + ex.getMessage();
        }
        return r;
    }

    /** 一个源的读取结果，线程之间只传这个对象，不碰共享状态。 */
    private static final class SourceResult {
        boolean ok, signed, cached;
        String err;
        List<Entry> entries = new ArrayList<>();
    }

    private int countUpdatable() {
        int upd = 0;
        for (Entry en : allEntries) {
            if (en.installedVersionCode >= 0 && en.installedVersionCode < en.versionCode
                    && !Ignores.isIgnored(this, en)
                    && (TextUtils.isEmpty(en.signer) || TextUtils.isEmpty(en.installedSigner)
                        || en.signer.equalsIgnoreCase(en.installedSigner))) upd++;
        }
        return upd;
    }

    private void notifyUpdates(int count) {
        Toast.makeText(this, count + " 个应用有新版本", Toast.LENGTH_LONG).show();
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 1001);
            return;
        }
        try {
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            String ch = "updates";
            if (Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationChannel c = new android.app.NotificationChannel(
                        ch, "更新提醒", android.app.NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(c);
            }
            android.app.Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new android.app.Notification.Builder(this, ch)
                    : new android.app.Notification.Builder(this);
            int pflags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) pflags |= PendingIntent.FLAG_IMMUTABLE;
            // 点通知就直接开更新，不再只是"打开商店让你自己点全部更新"
            Intent open = new Intent(this, MainActivity.class).setAction(ACTION_BATCH);
            b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("哈企商店")
                    .setContentText(count + " 个应用有新版本 · 点开直接更新")
                    .setContentIntent(PendingIntent.getActivity(this, 3, open, pflags))
                    .setAutoCancel(true);
            nm.notify(1, b.build());
        } catch (Exception ignored) {
        }
    }

        private void queryInstalled(List<Entry> list) {
        for (Entry e : list) {
            try {
                android.content.pm.PackageInfo pi;
                if (Build.VERSION.SDK_INT >= 28) {
                    pi = getPackageManager().getPackageInfo(e.pkg,
                            android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES);
                } else {
                    pi = getPackageManager().getPackageInfo(e.pkg,
                            android.content.pm.PackageManager.GET_SIGNATURES);
                }
                e.installedVersionCode = pi.versionCode;
                e.installedVersionName = pi.versionName;
                e.installedSigner = certSha256(pi);
            } catch (Exception ignored) {
                e.installedVersionCode = -1;
                e.installedVersionName = null;
                e.installedSigner = null;
            }
        }
    }

    private static String certSha256(android.content.pm.PackageInfo pi) {
        try {
            byte[] cert;
            if (Build.VERSION.SDK_INT >= 28 && pi.signingInfo != null) {
                android.content.pm.Signature[] sigs = pi.signingInfo.hasMultipleSigners()
                        ? pi.signingInfo.getApkContentsSigners()
                        : pi.signingInfo.getSigningCertificateHistory();
                if (sigs == null || sigs.length == 0) return null;
                cert = sigs[0].toByteArray();
            } else if (pi.signatures != null && pi.signatures.length > 0) {
                cert = pi.signatures[0].toByteArray();
            } else {
                return null;
            }
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest(cert)) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception ex) {
            return null;
        }
    }

        // ---------- 详情与安装 ----------

    private void startInstallInternal(Entry e) {
        if (TextUtils.isEmpty(e.apkName)) {
            Toast.makeText(this, "索引里没有可下载的包", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!signerMatches(e)) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "请先允许本应用安装未知应用", Toast.LENGTH_LONG).show();
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception ignored) {
            }
            return;
        }
        beginDownload(e);
    }

    /**
     * 签名固定：已装版本的证书必须和索引里的一致，否则拒绝。
     * 返回 false 表示这次不装了（已经弹过提示）。
     */
    private boolean signerMatches(final Entry e) {
        if (e.installedVersionCode <= 0) return true;           // 全新安装
        if (TextUtils.isEmpty(e.signer)) return true;            // 索引没给证书，无从比对
        if (TextUtils.isEmpty(e.installedSigner)) return true;   // 读不到已装证书（个别 ROM）
        if (e.signer.equalsIgnoreCase(e.installedSigner)) return true;

        new AlertDialog.Builder(this)
                .setTitle("签名不一致")
                .setMessage("已安装的 " + e.pkg + " 证书是\n"
                        + shortSha(e.installedSigner) + "\n\n索引里给的是\n"
                        + shortSha(e.signer) + "\n\n同一个应用换了签名，等于换了个发布者。"
                        + "继续装会覆盖掉原来的应用数据，而且很可能是冒充包。")
                .setPositiveButton("取消", null)
                .setNegativeButton("仍要安装", (d, w) -> beginDownload(e))
                .show();
        return false;
    }

    private static String shortSha(String sha) {
        return sha == null ? "?" : (sha.length() > 16 ? sha.substring(0, 16) + "…" : sha);
    }

    private void beginDownload(Entry e) {
        Toast.makeText(this, "开始下载 " + e.name, Toast.LENGTH_SHORT).show();
        new Thread(() -> downloadAndInstall(e)).start();
    }

    // ---------- 批量更新 ----------

    /** 队列里的一条：应用 + 它现在走到哪一步。 */
    private static final class QueueItem {
        static final int WAIT = 0, RUN = 1, DONE = 2, FAIL = 3;
        final Entry e;
        int state = WAIT;
        String note;

        QueueItem(Entry e) {
            this.e = e;
        }
    }

    /** 队列顺序（ArrayDeque 只能从头拿，面板要按顺序整排显示，另存一份）。 */
    private final List<QueueItem> batchItems = new ArrayList<>();
    private QueueItem currentItem;

    private void startBatch() {
        if (dl.batchRunning) return;
        dl.queue.clear();
        batchItems.clear();
        currentItem = null;
        for (Entry e : allEntries) {
            if (e.installedVersionCode >= 0 && e.installedVersionCode < e.versionCode
                    && !Ignores.isIgnored(this, e)
                    && (TextUtils.isEmpty(e.signer) || TextUtils.isEmpty(e.installedSigner)
                    || e.signer.equalsIgnoreCase(e.installedSigner))) {
                dl.queue.add(e);
                batchItems.add(new QueueItem(e));
            }
        }
        int skipped = 0;
        for (Entry e : allEntries) {
            if (e.installedVersionCode >= 0 && e.installedVersionCode < e.versionCode
                    && Ignores.isIgnored(this, e)) skipped++;
        }
        if (dl.queue.isEmpty()) {
            toast(skipped > 0 ? "没有可更新的应用（" + skipped + " 个已忽略）" : "没有可更新的应用");
            return;
        }
        dl.batchRunning = true;
        batchBtn.setVisibility(View.GONE);
        renderQueue();
        if (skipped > 0) toast("有 " + skipped + " 个版本被你忽略，跳过");
        nextBatch();
    }

    /** 面板上按队列顺序画：还没轮到的写"等待"，正在跑的带百分比。 */
    private void renderQueue() {
        if (queuePanel == null) return;
        if (!dl.batchRunning || batchItems.isEmpty()) {
            queuePanel.setVisibility(View.GONE);
            return;
        }
        queuePanel.setVisibility(View.VISIBLE);
        queuePanel.setAlpha(0f);
        queuePanel.setTranslationY(-dp(4));
        queuePanel.animate().alpha(1f).translationY(0).setDuration(170).start();
        int done = 0;
        for (QueueItem it : batchItems) if (it.state >= QueueItem.DONE) done++;
        queueTitle.setText("批量更新 " + done + "/" + batchItems.size());

        queueRows.removeAllViews();
        int shown = 0;
        for (QueueItem it : batchItems) {
            if (shown >= 6) break;
            shown++;
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(4), 0, dp(4));

            TextView n = new TextView(this);
            n.setText(it.e.name);
            n.setTextSize(12.5f);
            n.setTextColor(it.state == QueueItem.WAIT ? cSub : cText);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            row.addView(n, new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView s = new TextView(this);
            s.setTextSize(12);
            s.setPadding(dp(8), 0, 0, 0);
            String text;
            int color = cSub;
            if (it.state == QueueItem.RUN) {
                int pct = dl.of(it.e.pkg);
                text = pct >= 0 ? "下载 " + pct + "%" : "准备中";
                color = cAccent;
            } else if (it.state == QueueItem.DONE) {
                text = "已完成";
                color = 0xFF2E7D32;
            } else if (it.state == QueueItem.FAIL) {
                text = TextUtils.isEmpty(it.note) ? "失败" : it.note;
                color = 0xFFE84026;
            } else {
                text = "等待";
            }
            s.setText(text);
            s.setTextColor(color);
            row.addView(s);
            queueRows.addView(row);
        }
        if (batchItems.size() > shown) {
            TextView more = new TextView(this);
            more.setText("还有 " + (batchItems.size() - shown) + " 个等待");
            more.setTextSize(11.5f);
            more.setTextColor(cSub);
            more.setPadding(0, dp(2), 0, 0);
            queueRows.addView(more);
        }
    }

    private void nextBatch() {
        Entry e = dl.queue.poll();
        if (e == null) {
            dl.batchRunning = false;
            currentItem = null;
            int ok = 0, bad = 0;
            for (QueueItem it : batchItems) {
                if (it.state == QueueItem.DONE) ok++;
                else if (it.state == QueueItem.FAIL) bad++;
            }
            queuePanel.setVisibility(View.GONE);
            refreshBatchButton();
            applyFilter();                                  // 先刷列表，否则状态行会被它覆盖
            setStatus("批量更新结束：成功 " + ok + (bad > 0 ? " · 失败 " + bad : ""));
            toast("批量更新结束：成功 " + ok + (bad > 0 ? "，失败 " + bad : ""));
            return;
        }
        currentItem = itemOf(e);
        if (currentItem != null) currentItem.state = QueueItem.RUN;
        setStatus("批量更新：" + e.name + (dl.queue.isEmpty() ? "" : "（还剩 " + dl.queue.size() + " 个）"));
        renderQueue();
        startInstallInternal(e);
    }

    private QueueItem itemOf(Entry e) {
        for (QueueItem it : batchItems) if (it.e == e) return it;
        return null;
    }

    /** 面板上的「取消」：停掉当前下载，剩下的一并不做了。 */
    private void stopBatch() {
        if (!dl.batchRunning) return;
        dl.cancel();
        dl.batchRunning = false;
        dl.queue.clear();
        if (currentItem != null && currentItem.state == QueueItem.RUN) {
            currentItem.note = "已取消";
            currentItem.state = QueueItem.FAIL;
        }
        for (QueueItem it : batchItems) if (it.state == QueueItem.WAIT) it.state = QueueItem.FAIL;
        renderQueue();
        queuePanel.setVisibility(View.GONE);
        refreshBatchButton();
        applyFilter();
        setStatus("批量更新已取消，已下载的部分保留，下次续传");
    }

    private void refreshBatchButton() {
        batchBtn.setVisibility(!dl.batchRunning && countUpdatable() > 0 ? View.VISIBLE : View.GONE);
    }

    /** 中断正在跑的下载：断连接、置标志，.part 保留，下次从断点续。 */
    private void cancelDownload(Entry e) {
        if (dl.batchRunning) {
            stopBatch();
            toast("已取消批量更新，已下载部分保留，下次续传");
            return;
        }
        dl.cancel();
        setStatus("正在取消 " + e.name + "…");
        toast("已取消 " + e.name + "，已下载部分保留，下次续传");
    }

    private void downloadAndInstall(Entry e) {
        dl.activePkg = e.pkg;
        dl.resetCancel();
        dl.set(e.pkg, 0);
        try {
            if (tryDeltaInstall(e)) return;
            downloadFull(e);
        } finally {
            dl.activePkg = null;
            dl.clear(e.pkg);
        }
    }

                /** 有旧版本 + 索引里有对应补丁时走增量；返回 true 表示这条路径已经接管。 */
    private boolean tryDeltaInstall(Entry e) {
        if (e.patches == null || e.installedVersionCode <= 0) return false;
        JSONObject p = e.patches.optJSONObject(String.valueOf(e.installedVersionCode));
        if (p == null) return false;
        File base = installedApk(e.pkg);
        if (base == null) {
            Log.i(TAG, "旧包不可读，跳过增量");
            return false;
        }
        String patchName = p.optString("apkName");
        String patchUrl = p.optString("apkUrl");
        if (TextUtils.isEmpty(patchName) && TextUtils.isEmpty(patchUrl)) return false;

        File dir = new File(getCacheDir(), "apk");
        if (!dir.exists() && !dir.mkdirs()) return false;
        File patch = new File(dir, "delta.patch");
        File target = new File(dir, "delta.apk");
        try {
            String url = TextUtils.isEmpty(patchUrl)
                    ? (TextUtils.isEmpty(e.base) ? repoBase : e.base) + "/" + patchName
                    : patchUrl;
            setStatus("增量更新 " + e.name + "：获取补丁");
            long patchSize = downloadTo(url, patch, p.optString("hash"), "补丁 · " + e.name);

            setStatus("增量合成 " + e.name);
            final long[] last = {0};
            Delta.apply(base, patch, target, (done, total) -> {
                long now = System.currentTimeMillis();
                if (now - last[0] > 200) {
                    last[0] = now;
                    int pct = total > 0 ? (int) (done * 100 / total) : 0;
                    dl.set(e.pkg, pct);
                    setStatus("增量合成 " + e.name + "  " + pct + "%");
                }
            });

            long expectSize = p.optLong("targetSize", 0);
            if (expectSize > 0 && target.length() != expectSize) {
                throw new Exception("合成大小不符 " + target.length() + " / " + expectSize);
            }
            String targetHash = p.optString("targetHash");
            if (!TextUtils.isEmpty(targetHash) && !targetHash.equalsIgnoreCase(sha256(target))) {
                throw new Exception("合成校验失败");
            }

            String saved = UiKit.humanSize(Math.max(0, e.size - patchSize));
            setStatus("增量完成，省 " + saved + "，正在安装 " + e.name);
            toast("增量更新：" + UiKit.humanSize(patchSize) + "（整包 " + UiKit.humanSize(e.size) + "）");
            commitInstall(target, e);
            return true;
        } catch (Exception ex) {
            if (ex instanceof CancelException || dl.cancelled) {
                setStatus("已取消 " + e.name);
                return true;
            }
            Log.w(TAG, "delta failed, fallback to full", ex);
            patch.delete();
            target.delete();
            setStatus("增量不可用，改用整包");
            return false;
        }
    }

    private File installedApk(String pkg) {
        try {
            String path = getPackageManager().getApplicationInfo(pkg, 0).sourceDir;
            if (TextUtils.isEmpty(path)) return null;
            File f = new File(path);
            if (!f.isFile() || f.length() <= 0) return null;
            try (InputStream in = new FileInputStream(f)) {
                if (in.read() < 0) return null;
            }
            return f;
        } catch (Exception ex) {
            return null;
        }
    }

    private String sha256(File f) throws Exception {
        java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /**
     * 下载到文件（支持断点续传），校验可选 sha256，返回字节数。
     *
     * 未完成的下载留在 out + ".part"，下次用 Range 从断点续；
     * 服务端不回 206（或者文件变了）就从 0 重来。校验不过才删 .part，
     * 网络中断不删，这样 32 MB 的包断一次不用从头再来。
     */
    private long downloadTo(String url, File out, String expectHash, String label) throws Exception {
        return downloadTo(url, out, expectHash, label, false);
    }

    /** retried=true 表示已经因为校验失败重来过一次，不再递归。 */
    private long downloadTo(String url, File out, String expectHash, String label,
                            boolean retried) throws Exception {
        File part = new File(out.getPath() + ".part");
        long have = part.isFile() ? part.length() : 0;
        if (have > 0) setStatus("尝试续传 " + label + "（已有 " + UiKit.humanSize(have) + "）");

        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "PenguinStore/1.1");
            dl.conn = c;
            if (have > 0) c.setRequestProperty("Range", "bytes=" + have + "-");

            int code = c.getResponseCode();
            if (code == 200) {
                have = 0;                       // 服务端忽略 Range，整包重下
            } else if (code != 206) {
                throw new Exception("HTTP " + code);
            }

            long total;
            if (code == 206) {
                total = parseTotal(c.getHeaderField("Content-Range"), have + c.getContentLength());
            } else {
                total = c.getContentLength();
            }

            long done = have;
            long lastPost = 0;
            long tickAt = 0;
            long tickBytes = done;
            double speed = 0;
            try (InputStream in = c.getInputStream();
                 OutputStream os = new FileOutputStream(part, have > 0)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) {
                    if (dl.cancelled) throw new CancelException();
                    os.write(buf, 0, n);
                    done += n;
                    long now = System.currentTimeMillis();
                    if (now - lastPost > 200) {
                        lastPost = now;
                        // 速率取 700ms 窗口，抖一下不会跳成 0 或几百 MB/s
                        if (now - tickAt >= 700) {
                            speed = (done - tickBytes) * 1000.0 / (now - tickAt);
                            tickAt = now;
                            tickBytes = done;
                        }
                        if (total > 0 && dl.activePkg != null) {
                            dl.set(dl.activePkg, (int) (done * 100 / total));
                        }
                        StringBuilder sb = new StringBuilder("下载 ").append(label).append("  ")
                                .append(UiKit.humanSize(done));
                        if (total > 0) {
                            sb.append(" / ").append(UiKit.humanSize(total))
                                    .append("  (").append(done * 100 / total).append("%)");
                        }
                        String rate = rateText(speed);
                        if (!rate.isEmpty()) sb.append("  ").append(rate);
                        if (speed > 1024 && total > done) {
                            sb.append(" · ").append(etaText((long) ((total - done) / speed)));
                        }
                        setStatus(sb.toString());
                    }
                }
            }

            if (total > 0 && done < total) {
                throw new Exception("连接中断，已存 " + UiKit.humanSize(done) + "，下次续传");
            }

            if (!TextUtils.isEmpty(expectHash)) {
                String actual = sha256(part);
                if (!actual.equalsIgnoreCase(expectHash)) {
                    long wasResumed = have;
                    part.delete();
                    // 续传拼出来的东西不对，多半是服务端文件换了：整段重下一次
                    if (wasResumed > 0 && !retried) {
                        if (c != null) c.disconnect();
                        return downloadTo(url, out, expectHash, label, true);
                    }
                    throw new Exception("校验失败，文件可能被篡改");
                }
            }
            if (out.exists()) out.delete();
            if (!part.renameTo(out)) throw new Exception("无法保存到 " + out.getName());
            return done;
        } catch (CancelException ce) {
            throw ce;
        } finally {
            dl.conn = null;
            if (c != null) c.disconnect();
        }
    }

    /** 用户主动取消，不算失败。 */
    static class CancelException extends java.io.IOException {
    }

    private static String rateText(double bytesPerSec) {
        if (bytesPerSec <= 0) return "";
        long v = Math.round(bytesPerSec);
        if (v < 1024) return v + " B/s";
        return UiKit.humanSize(v) + "/s";
    }

    private static String etaText(long seconds) {
        if (seconds <= 0) return "剩 0s";
        if (seconds < 60) return "剩 " + seconds + "s";
        long m = seconds / 60, sec = seconds % 60;
        if (m < 60) return "剩 " + m + "m" + (sec > 0 ? sec + "s" : "");
        return "剩 " + (m / 60) + "h" + (m % 60) + "m";
    }

    /** "bytes 100-999/1000" → 1000；解析不出来就用兜底值。 */
    private static long parseTotal(String contentRange, long fallback) {
        if (contentRange == null) return fallback;
        int slash = contentRange.lastIndexOf('/');
        if (slash < 0) return fallback;
        try {
            return Long.parseLong(contentRange.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void downloadFull(Entry e) {
        File dir = new File(getCacheDir(), "apk");
        if (!dir.exists() && !dir.mkdirs()) {
            toast("无法创建缓存目录");
            return;
        }
        File out = new File(dir, TextUtils.isEmpty(e.apkName) ? "download.apk" : e.apkName);
        String url = TextUtils.isEmpty(e.apkUrl)
                ? (TextUtils.isEmpty(e.base) ? repoBase : e.base) + "/" + e.apkName
                : e.apkUrl;
        try {
            downloadTo(url, out, e.hash, e.name);
            setStatus("下载完成，正在安装 " + e.name);
            commitInstall(out, e);
        } catch (Exception ex) {
            if (ex instanceof CancelException || dl.cancelled) {
                Log.i(TAG, "download dl.cancelled by user");
                setStatus("已取消 " + e.name + "（已下载部分保留，下次续传）");
                return;
            }
            Log.w(TAG, "download failed", ex);
            setStatus("下载失败：" + ex.getMessage());
            toast("下载失败：" + ex.getMessage());
        }
    }

    private void loadIcons(List<Entry> list) {
        final File dir = new File(getCacheDir(), "icons");
        if (!dir.exists()) dir.mkdirs();
        for (final Entry e : list) {
            if (TextUtils.isEmpty(e.iconUrl)) continue;
            final File f = new File(dir, Math.abs(e.pkg.hashCode()) + ".img");
            if (f.exists() && f.length() > 0) {
                android.graphics.Bitmap bmp = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bmp != null) {
                    e.icon = UiKit.roundIcon(bmp);
                    continue;
                }
                f.delete();
            }
            new Thread(new Runnable() {
                @Override
                public void run() {
                    HttpURLConnection c = null;
                    try {
                        c = (HttpURLConnection) new URL(e.iconUrl).openConnection();
                        c.setConnectTimeout(10000);
                        c.setReadTimeout(15000);
                        c.setRequestProperty("User-Agent", "PenguinStore/1.3");
                        if (c.getResponseCode() != 200) return;
                        byte[] data = readAll(c.getInputStream());
                        final android.graphics.Bitmap bmp =
                                android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
                        if (bmp == null) return;
                        try (OutputStream os = new FileOutputStream(f)) {
                            os.write(data);
                        } catch (Exception ignored) {
                        }
                        ui.post(new Runnable() {
                            @Override
                            public void run() {
                                e.icon = UiKit.roundIcon(bmp);
                                adapter.notifyDataSetChanged();
                            }
                        });
                    } catch (Exception ignored) {
                    } finally {
                        if (c != null) c.disconnect();
                    }
                }
            }).start();
        }
        adapter.notifyDataSetChanged();
    }

    private static byte[] readAll(InputStream in) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        in.close();
        return bos.toByteArray();
    }

    private void clearApkCache() {
        File dir = new File(getCacheDir(), "apk");
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) f.delete();
    }

    private void fillCategories() {
        java.util.TreeSet<String> set = new java.util.TreeSet<>();
        for (Entry e : allEntries) {
            if (!TextUtils.isEmpty(e.category)) set.add(e.category);
        }
        if (set.size() < 2) {
            categorySpinner.setVisibility(View.GONE);
            selectedCategory = "全部";
            return;
        }
        List<String> items = new ArrayList<>();
        items.add("全部");
        items.addAll(set);
        fillingCategories = true;
        android.widget.ArrayAdapter<String> a = new android.widget.ArrayAdapter<>(
                this, android.R.layout.simple_spinner_item, items);
        a.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        categorySpinner.setAdapter(a);
        categorySpinner.setSelection(Math.max(0, items.indexOf(selectedCategory)));
        categorySpinner.setVisibility(View.VISIBLE);
        fillingCategories = false;
    }

    private static boolean updatable(Entry e) {
        return e.installedVersionCode >= 0 && e.installedVersionCode < e.versionCode;
    }

    private void sortEntries(List<Entry> list) {
        final int mode = sortMode;
        java.util.Collections.sort(list, new java.util.Comparator<Entry>() {
            @Override
            public int compare(Entry a, Entry b) {
                if (mode == 1) return a.name.compareToIgnoreCase(b.name);
                if (mode == 2) return Long.compare(a.size, b.size);
                // 忽略掉的版本别顶在最上面，用户已经明确说过这次不要了
                boolean ua = updatable(a) && !Ignores.isIgnored(MainActivity.this, a);
                boolean ub = updatable(b) && !Ignores.isIgnored(MainActivity.this, b);
                if (ua != ub) return ua ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
    }

    /** 多词是"与"：每个词都要在名称/包名/简介/详情里出现过。 */
    private boolean matches(Entry e) {
        if (tokens.isEmpty()) return true;
        String name = e.name == null ? "" : e.name.toLowerCase();
        String pkg = e.pkg == null ? "" : e.pkg.toLowerCase();
        String sum = e.summary == null ? "" : e.summary.toLowerCase();
        String desc = e.description == null ? "" : e.description.toLowerCase();
        for (String t : tokens) {
            if (name.contains(t) || pkg.contains(t) || sum.contains(t) || desc.contains(t)) continue;
            return false;
        }
        return true;
    }

    private void applyFilter() {
        entries.clear();
        for (Entry e : allEntries) {
            if (!"全部".equals(selectedCategory) && !selectedCategory.equals(e.category)) continue;
            if (onlyUpd && !updatable(e)) continue;
            if (matches(e)) entries.add(e);
        }
        sortEntries(entries);
        adapter.notifyDataSetChanged();
        int upd = 0, ign = 0;
        for (Entry en : allEntries) {
            if (en.installedVersionCode >= 0 && en.installedVersionCode < en.versionCode) {
                if (Ignores.isIgnored(this, en)) ign++;
                else upd++;
            }
        }
        status.setText((keyword.isEmpty() ? "共 " + entries.size() + " 个应用" : "匹配 " + entries.size() + " 个")
                + (onlyUpd ? " · 仅可更新" : "")
                + (upd > 0 ? " · " + upd + " 个可更新" : "")
                + (ign > 0 ? " · " + ign + " 个已忽略" : ""));
        if (entries.isEmpty() && !allEntries.isEmpty()) {
            emptyView.setText(onlyUpd ? "没有可更新的应用"
                    : (tokens.isEmpty() ? "这个分类下没有应用" : "没有匹配「" + keyword + "」的应用"));
        }
    }

    private void setStatus(final String text) {
        ui.post(new Runnable() {
            @Override
            public void run() {
                status.setText(text);
            }
        });
    }

    private void commitInstall(File apk, Entry e) {
        try {
            PackageInstaller installer = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams params =
                    new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            if (!TextUtils.isEmpty(e.pkg)) params.setAppPackageName(e.pkg);
            int sessionId = installer.createSession(params);

            PackageInstaller.Session session = installer.openSession(sessionId);
            try (InputStream in = new FileInputStream(apk);
                 OutputStream os = session.openWrite("base.apk", 0, apk.length())) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                session.fsync(os);
            }

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent cb = PendingIntent.getBroadcast(this, sessionId,
                    new Intent(ACTION_INSTALL_RESULT).setPackage(getPackageName()), flags);
            session.commit(cb.getIntentSender());
            session.close();
            toast("安装器已启动");
        } catch (Exception ex) {
            Log.w(TAG, "install failed", ex);
            toast("安装失败：" + ex.getMessage());
        }
    }

    private void registerInstallReceiver() {
        installReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                int code = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
                String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
                if (code == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    Intent confirm;
                    if (Build.VERSION.SDK_INT >= 33) {
                        confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
                    } else {
                        confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                    }
                    if (confirm != null) {
                        confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        try {
                            startActivity(confirm);
                        } catch (Exception ex) {
                            Toast.makeText(MainActivity.this, "无法拉起安装界面：" + ex.getMessage(), Toast.LENGTH_LONG).show();
                        }
                    } else {
                        Toast.makeText(MainActivity.this, "需要确认安装，但系统没给确认界面", Toast.LENGTH_LONG).show();
                    }
                    return;
                }
                if (code == PackageInstaller.STATUS_SUCCESS) {
                    clearApkCache();
                    Toast.makeText(MainActivity.this, "安装成功", Toast.LENGTH_SHORT).show();
                    if (dl.batchRunning) {
                        if (currentItem != null) currentItem.state = QueueItem.DONE;
                        nextBatch();
                    }
                } else {
                    Toast.makeText(MainActivity.this, "安装失败(" + code + ")：" + msg, Toast.LENGTH_LONG).show();
                    if (dl.batchRunning) {
                        if (currentItem != null) {
                            currentItem.state = QueueItem.FAIL;
                            currentItem.note = "失败 " + code;
                        }
                        nextBatch();
                    }
                }
            }
        };
        IntentFilter f = new IntentFilter(ACTION_INSTALL_RESULT);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(installReceiver, f, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(installReceiver, f);
        }
    }

    @Override
    protected void onDestroy() {
        if (instance == this) instance = null;
        if (installReceiver != null) {
            try {
                unregisterReceiver(installReceiver);
            } catch (Exception ignored) {
            }
        }
        super.onDestroy();
    }

    // ---------- 工具 ----------

    // ---------- 索引缓存与签名 ----------


                        private static String sha256(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(data);
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private void toast(final String msg) {
        ui.post(() -> Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show());
    }

    private ImageView iconButton(int res, int tint) {
        return UiKit.iconButton(this, res, tint);
    }

    private boolean night() {
        int mode = getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    android.graphics.drawable.GradientDrawable round(int fill, int stroke, int radiusDp) {
        return UiKit.round(this, fill, stroke, radiusDp);
    }

    android.graphics.drawable.GradientDrawable roundSolid(int fill, int radiusDp) {
        return UiKit.roundSolid(this, fill, radiusDp);
    }

    /** 长按列表项：复制 / 忽略 / 看详情，比进详情页再找快。 */
    private void showEntryMenu(final Entry e) {
        if (e == null) return;
        final java.util.List<String> labels = new java.util.ArrayList<>();
        final java.util.List<Integer> acts = new java.util.ArrayList<>();
        labels.add("打开详情");
        acts.add(0);
        labels.add("复制包名");
        acts.add(1);
        if (!android.text.TextUtils.isEmpty(e.apkUrl)) {
            labels.add("复制下载地址");
            acts.add(2);
        }
        boolean updatable = e.installedVersionCode > 0 && e.versionCode > e.installedVersionCode;
        if (updatable && !Ignores.isIgnored(this, e)) {
            labels.add("忽略此版本 v" + e.versionName);
            acts.add(3);
        } else if (Ignores.isIgnored(this, e)) {
            labels.add("恢复此版本");
            acts.add(4);
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle(e.name)
                .setItems(labels.toArray(new String[0]), (d, which) -> {
                    switch (acts.get(which)) {
                        case 0:
                            DetailActivity.current = e;
                            startActivity(new android.content.Intent(this, DetailActivity.class));
                            overridePendingTransition(R.anim.ps_in_right, R.anim.ps_out_left);
                            break;
                        case 1:
                            copyText(e.pkg);
                            break;
                        case 2:
                            copyText(e.apkUrl);
                            break;
                        case 3:
                            Ignores.set(this, e.pkg, e.versionCode);
                            applyFilter();
                            setStatus("已忽略 " + e.name + " v" + e.versionName);
                            break;
                        case 4:
                            Ignores.clear(this, e.pkg);
                            applyFilter();
                            setStatus("已恢复 " + e.name);
                            break;
                    }
                })
                .show();
    }

    private void copyText(String t) {
        if (android.text.TextUtils.isEmpty(t)) return;
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("penguin", t));
        android.widget.Toast.makeText(this, "已复制", android.widget.Toast.LENGTH_SHORT).show();
    }

    /** 最近搜过的词，最近的排前面，最多 8 条。 */
    private java.util.List<String> recentSearches() {
        java.util.List<String> out = new java.util.ArrayList<>();
        String raw = getSharedPreferences(IndexStore.PREFS, MODE_PRIVATE)
                .getString(RECENT_SEARCH_KEY, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            org.json.JSONArray a = new org.json.JSONArray(raw);
            for (int i = 0; i < a.length(); i++) {
                String v = a.optString(i, "");
                if (!v.isEmpty() && !out.contains(v)) out.add(v);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void recordSearch(String kw) {
        if (kw == null) return;
        final String t = kw.trim();
        if (t.isEmpty()) return;
        java.util.List<String> list = recentSearches();
        list.remove(t);
        list.add(0, t);
        while (list.size() > 8) list.remove(list.size() - 1);
        org.json.JSONArray a = new org.json.JSONArray();
        for (String v : list) a.put(v);
        getSharedPreferences(IndexStore.PREFS, MODE_PRIVATE).edit()
                .putString(RECENT_SEARCH_KEY, a.toString()).apply();
    }

    /** 建议条：空框时给历史词，有输入时先给命中的应用名，再补历史词。 */
    private void updateSuggest() {
        if (suggestBar == null || suggestScroll == null) return;
        suggestBar.removeAllViews();
        final java.util.List<String> recents = recentSearches();
        java.util.List<String> items = new java.util.ArrayList<>();
        if (keyword.isEmpty()) {
            items.addAll(recents);
            if (items.isEmpty()) {
                showSuggestBar(false);
                return;
            }
        } else {
            for (Entry e : allEntries) {
                if (items.size() >= 4) break;
                String nm = e.name == null ? "" : e.name;
                if (!nm.isEmpty() && nm.toLowerCase().contains(keyword) && !items.contains(nm)) {
                    items.add(nm);
                }
            }
            for (String r : recents) {
                if (items.size() >= 6) break;
                if (r.startsWith(keyword) && !items.contains(r)) items.add(r);
            }
            if (items.isEmpty()) {
                showSuggestBar(false);
                return;
            }
        }

        for (final String it : items) {
            TextView chip = new TextView(this);
            chip.setText(it);
            chip.setTextSize(12);
            chip.setTextColor(cText);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(dp(11), 0, dp(11), 0);
            chip.setBackground(UiKit.roundSolid(this, cCard, 15));
            chip.setSingleLine(true);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
            clp.rightMargin = dp(8);
            suggestBar.addView(chip, clp);
            chip.setOnClickListener(v -> {
                searchInput.setText(it);
                searchInput.setSelection(it.length());
            });
        }

        if (!recents.isEmpty()) {
            TextView clear = new TextView(this);
            clear.setText("清除");
            clear.setTextSize(12);
            clear.setTextColor(cSub);
            clear.setGravity(android.view.Gravity.CENTER);
            clear.setPadding(dp(8), 0, dp(8), 0);
            clear.setBackground(UiKit.roundSolid(this, cBg, 15));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
            clp.rightMargin = dp(8);
            suggestBar.addView(clear, clp);
            clear.setOnClickListener(v -> {
                getSharedPreferences(IndexStore.PREFS, MODE_PRIVATE).edit()
                        .remove(RECENT_SEARCH_KEY).apply();
                updateSuggest();
            });
        }
        showSuggestBar(true);
    }

    /** 建议条别硬闪，淡入淡出带一点位移。 */
    private void showSuggestBar(final boolean show) {
        if (suggestScroll == null) return;
        if (show) {
            if (suggestScroll.getVisibility() == View.VISIBLE) return;
            suggestScroll.setVisibility(View.VISIBLE);
            suggestScroll.setAlpha(0f);
            suggestScroll.setTranslationY(-dp(6));
            suggestScroll.animate().alpha(1f).translationY(0).setDuration(150).start();
        } else {
            if (suggestScroll.getVisibility() != View.VISIBLE) return;
            suggestScroll.animate().alpha(0f).translationY(-dp(6)).setDuration(110)
                    .withEndAction(() -> suggestScroll.setVisibility(View.GONE)).start();
        }
    }

    private int dp(int v) {
        return UiKit.dp(this, v);
    }

    /** 带环形进度的图标：圆角图标 + 一圈描边，下载时描边按百分比走。 */
    class IconView extends android.view.View {
        private android.graphics.Bitmap bmp;
        private int pct = -1;
        private final android.graphics.Paint bmpPaint =
                new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Paint ringPaint =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        IconView(android.content.Context c) {
            super(c);
        }

        void setBitmap(android.graphics.Bitmap b) {
            bmp = b;
            invalidate();
        }

        void setPercent(int p) {
            if (p != pct) {
                pct = p;
                invalidate();
            }
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float inset = pct >= 0 ? dpF(3) : 0;
            if (bmp != null) {
                canvas.drawBitmap(bmp, null, new android.graphics.RectF(inset, inset, w - inset, h - inset), bmpPaint);
            }
            if (pct >= 0) {
                float sw = dpF(2);
                float pad = sw / 2f + dpF(0.5f);
                android.graphics.RectF oval = new android.graphics.RectF(pad, pad, w - pad, h - pad);
                ringPaint.setStyle(android.graphics.Paint.Style.STROKE);
                ringPaint.setStrokeWidth(sw);
                ringPaint.setStrokeCap(android.graphics.Paint.Cap.BUTT);
                ringPaint.setColor(cStroke);
                canvas.drawArc(oval, 0, 360, false, ringPaint);
                ringPaint.setColor(cAccent);
                ringPaint.setStrokeCap(android.graphics.Paint.Cap.ROUND);
                canvas.drawArc(oval, -90, 360f * pct / 100f, false, ringPaint);
            }
        }
    }

    private float dpF(float v) {
        return UiKit.dpF(this, v);
    }

    // ---------- 数据与适配器 ----------

        class EntryAdapter extends android.widget.BaseAdapter {
        private final List<Entry> data;
        private final java.util.Map<String, android.graphics.Bitmap> avatarCache = new java.util.HashMap<>();

        EntryAdapter(List<Entry> data) {
            this.data = data;
        }

        @Override
        public int getCount() {
            return data.size();
        }

        @Override
        public Entry getItem(int position) {
            return data.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        private android.graphics.Bitmap avatar(String name) {
            android.graphics.Bitmap bmp = avatarCache.get(name);
            if (bmp != null) return bmp;
            int size = dp(48);
            bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(bmp);
            android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            int[] colors = {0xFF3F51B5, 0xFF009688, 0xFFE64A19, 0xFF7B1FA2, 0xFF0288D1, 0xFF388E3C};
            int color = colors[Math.abs(name.hashCode()) % colors.length];
            paint.setColor(color);
            c.drawRoundRect(0, 0, size, size, dp(12), dp(12), paint);
            paint.setColor(0xFFFFFFFF);
            paint.setTextSize(dp(22));
            paint.setTextAlign(android.graphics.Paint.Align.CENTER);
            String ch = name.isEmpty() ? "?" : name.substring(0, 1);
            android.graphics.Paint.FontMetrics fm = paint.getFontMetrics();
            float y = size / 2f - (fm.ascent + fm.descent) / 2f;
            c.drawText(ch, size / 2f, y, paint);
            avatarCache.put(name, bmp);
            return bmp;
        }

        private String statusText(Entry e) {
            if (e.installedVersionCode < 0) return "未安装";
            if (!TextUtils.isEmpty(e.signer) && !TextUtils.isEmpty(e.installedSigner)
                    && !e.signer.equalsIgnoreCase(e.installedSigner)) {
                return "签名不同，需卸载重装";
            }
            if (e.installedVersionCode < e.versionCode)
                return "可更新 " + e.installedVersionCode + "→" + e.versionCode;
            return "已安装";
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            LinearLayout wrap;
            if (convertView == null) {
                wrap = new LinearLayout(MainActivity.this);
                wrap.setOrientation(LinearLayout.VERTICAL);

                LinearLayout row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(dp(16), dp(13), dp(16), dp(13));

                IconView iv = new IconView(MainActivity.this);
                iv.setId(1001);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(48), dp(48));
                ilp.rightMargin = dp(16);
                row.addView(iv, ilp);

                LinearLayout col = new LinearLayout(MainActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                LinearLayout titleLine = new LinearLayout(MainActivity.this);
                titleLine.setOrientation(LinearLayout.HORIZONTAL);
                titleLine.setGravity(android.view.Gravity.CENTER_VERTICAL);
                col.addView(titleLine);

                TextView t1 = new TextView(MainActivity.this);
                t1.setId(android.R.id.text1);
                t1.setTextSize(16);
                t1.setTextColor(cText);
                t1.setSingleLine(true);
                t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
                titleLine.addView(t1, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                TextView ver = new TextView(MainActivity.this);
                ver.setId(1003);
                ver.setTextSize(12);
                ver.setTextColor(cSub);
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                vlp.leftMargin = dp(6);
                titleLine.addView(ver, vlp);

                TextView t2 = new TextView(MainActivity.this);
                t2.setId(android.R.id.text2);
                t2.setTextSize(14);
                t2.setTextColor(cSub);
                t2.setSingleLine(true);
                t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                t2lp.topMargin = dp(2);
                t2lp.rightMargin = dp(8);
                col.addView(t2, t2lp);

                TextView pill = new TextView(MainActivity.this);
                pill.setId(1002);
                pill.setTextSize(11.5f);
                pill.setGravity(android.view.Gravity.CENTER);
                pill.setPadding(dp(7), dp(2), dp(7), dp(2));
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                plp.leftMargin = dp(8);
                row.addView(pill, plp);

                wrap.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

                View divider = new View(MainActivity.this);
                divider.setId(1004);
                divider.setBackgroundColor(cStroke);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
                dlp.leftMargin = dp(80);
                wrap.addView(divider, dlp);
            } else {
                wrap = (LinearLayout) convertView;
            }

            Entry e = data.get(position);
            IconView iv = wrap.findViewById(1001);
            TextView t1 = wrap.findViewById(android.R.id.text1);
            TextView t2 = wrap.findViewById(android.R.id.text2);
            TextView ver = wrap.findViewById(1003);
            TextView pill = wrap.findViewById(1002);
            View divider = wrap.findViewById(1004);

            iv.setBitmap(e.icon != null ? e.icon : avatar(e.name));
            final int dlPct = dl.of(e.pkg);
            iv.setPercent(dlPct);
            t1.setText(e.name);
            ver.setText("v" + e.versionName);
            t2.setText((TextUtils.isEmpty(e.summary) ? "" : e.summary + " · ") + UiKit.humanSize(e.size));

            boolean upd = e.installedVersionCode >= 0 && e.installedVersionCode < e.versionCode;
            boolean ignored = upd && Ignores.isIgnored(MainActivity.this, e);
            boolean conflict = !TextUtils.isEmpty(e.signer) && !TextUtils.isEmpty(e.installedSigner)
                    && !e.signer.equalsIgnoreCase(e.installedSigner);
            if (dlPct >= 0) {
                pill.setText(dlPct + "%");
                pill.setTextColor(cAccent);
                pill.setBackground(roundSolid(night() ? 0x26317AF7 : 0x140A59F7, 10));
            } else if (conflict) {
                pill.setText("冲突");
                pill.setTextColor(0xFFE84026);
                pill.setBackground(roundSolid(night() ? 0x26E84026 : 0x14E84026, 10));
            } else if (ignored) {
                pill.setText("忽略");
                pill.setTextColor(cSub);
                pill.setBackground(roundSolid(night() ? 0x14FFFFFF : 0x0D000000, 10));
            } else if (upd) {
                pill.setText("更新");
                pill.setTextColor(cAccent);
                pill.setBackground(roundSolid(night() ? 0x26317AF7 : 0x140A59F7, 10));
            } else if (e.installedVersionCode >= 0) {
                pill.setText("已装");
                pill.setTextColor(cSub);
                pill.setBackground(roundSolid(night() ? 0x14FFFFFF : 0x0D000000, 10));
            } else {
                pill.setText("");
                pill.setBackground(null);
            }
            divider.setVisibility(position == data.size() - 1 ? View.GONE : View.VISIBLE);
            return wrap;
        }
    }
}
