package io.gitee.jesse205.store;

import android.app.Activity;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** 仓库管理：增删多个源，跟 F-OH 一样自己填地址，不再靠改常量。 */
public class SourcesActivity extends Activity {

    private int cBg, cCard, cText, cSub, cAccent, cStroke;
    private LinearLayout listBox;
    private EditText nameIn, urlIn;
    private TextView cacheInfo;

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.ps_in_fade, R.anim.ps_out_right);
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        int[] pal = Theme.palette(this);
        cBg = pal[0];
        cCard = pal[1];
        cText = pal[2];
        cSub = pal[3];
        cAccent = pal[4];
        cStroke = pal[5];

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(cBg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(6), dp(20), dp(24));
        scroll.addView(root);

        // 返回 + 标题
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(0, dp(10), 0, dp(12));
        android.widget.ImageView back = UiKit.iconButton(this, R.drawable.ic_ab_back, cText);
        back.setOnClickListener(v -> finish());
        bar.addView(back);
        TextView title = new TextView(this);
        title.setText("仓库");
        title.setTextSize(20);
        title.setTextColor(cText);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = dp(8);
        bar.addView(title, tlp);
        root.addView(bar);

        TextView note = new TextView(this);
        note.setText("可以挂多个仓库，列表会合并；同一个包名以靠前的源为准。"
                + "地址填索引 JSON 的直链，或者能读到 index.json / index-v1.json 的目录。");
        note.setTextSize(12);
        note.setTextColor(cSub);
        note.setLineSpacing(dp(3), 1f);
        root.addView(note);

        root.addView(section("已添加"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        root.addView(listBox);

        root.addView(section("添加"));
        nameIn = input("名称（可留空，自动取域名）");
        root.addView(nameIn, inputLp());
        urlIn = input("https://…/index.json");
        LinearLayout.LayoutParams ulp = inputLp();
        ulp.topMargin = dp(8);
        root.addView(urlIn, ulp);

        TextView add = button("添加仓库", cAccent, 0xFFFFFFFF);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        alp.topMargin = dp(12);
        add.setOnClickListener(v -> doAdd());
        root.addView(add, alp);

        root.addView(section("存储"));
        cacheInfo = new TextView(this);
        cacheInfo.setTextSize(12);
        cacheInfo.setTextColor(cSub);
        cacheInfo.setLineSpacing(dp(3), 1f);
        cacheInfo.setPadding(dp(4), 0, dp(4), dp(10));
        root.addView(cacheInfo);

        TextView clear = button("清空缓存", cCard, cSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        clear.setOnClickListener(v -> {
            for (String d : new String[]{"apk", "icons", "shots"}) {
                deleteTree(new java.io.File(getCacheDir(), d));
            }
            refreshCache();
            toast("缓存已清空");
        });
        root.addView(clear, clp);

        TextView done = button("返回并重新加载", cCard, cAccent);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        dlp.topMargin = dp(14);
        done.setOnClickListener(v -> finish());
        root.addView(done, dlp);

        setContentView(scroll);
        refreshList();
        refreshCache();
    }

    private void refreshList() {
        listBox.removeAllViews();
        List<IndexStore.Source> list = IndexStore.sourceList(this, MainActivity.DEFAULT_REPO);
        if (list.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("还没有仓库。下面加一个，或者返回用内置索引。");
            empty.setTextSize(13);
            empty.setTextColor(cSub);
            empty.setPadding(dp(4), dp(10), dp(4), dp(10));
            listBox.addView(empty);
            return;
        }
        for (IndexStore.Source s : list) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(UiKit.round(this, cCard, cStroke, 14));
            row.setPadding(dp(14), dp(12), dp(6), dp(12));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            TextView name = new TextView(this);
            name.setText(s.name);
            name.setTextSize(14);
            name.setTextColor(cText);
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(name);
            TextView url = new TextView(this);
            url.setText(s.url);
            url.setTextSize(11);
            url.setTextColor(cSub);
            url.setSingleLine(true);
            url.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            url.setPadding(0, dp(3), 0, 0);
            col.addView(url);
            row.addView(col, new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView del = new TextView(this);
            del.setText("删除");
            del.setTextSize(12);
            del.setTextColor(cSub);
            del.setGravity(Gravity.CENTER);
            del.setPadding(dp(12), dp(8), dp(12), dp(8));
            del.setOnClickListener(v -> {
                IndexStore.removeSource(this, s.url, MainActivity.DEFAULT_REPO);
                refreshList();
            });
            row.addView(del);

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.bottomMargin = dp(8);
            listBox.addView(row, rlp);
        }
    }

    private void doAdd() {
        String url = IndexStore.normalize(urlIn.getText().toString());
        if (url.isEmpty()) {
            toast("先填地址");
            return;
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            toast("地址要以 http:// 或 https:// 开头");
            return;
        }
        if (!IndexStore.isUsable(url)) {
            toast("这个地址是本机/内网地址，装到手机上连不上");
            return;
        }
        IndexStore.addSource(this, nameIn.getText().toString().trim(), url, MainActivity.DEFAULT_REPO);
        nameIn.setText("");
        urlIn.setText("");
        refreshList();
        toast("已添加");
    }

    /** 下载残留、图标、截图三块缓存的实际占用。 */
    private void refreshCache() {
        long apk = dirSize(new java.io.File(getCacheDir(), "apk"));
        long icons = dirSize(new java.io.File(getCacheDir(), "icons"));
        long shots = dirSize(new java.io.File(getCacheDir(), "shots"));
        cacheInfo.setText("下载残留 " + size(apk) + "\n图标 " + size(icons)
                + " · 截图 " + size(shots) + "\n总计 " + size(apk + icons + shots));
    }

    private String size(long b) {
        return b <= 0 ? "0 KB" : UiKit.humanSize(b);
    }

    private long dirSize(java.io.File f) {
        if (f == null || !f.exists()) return 0;
        if (f.isFile()) return f.length();
        long n = 0;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) n += dirSize(k);
        return n;
    }

    private void deleteTree(java.io.File f) {
        if (f == null || !f.exists()) return;
        java.io.File[] kids = f.listFiles();
        if (kids != null) for (java.io.File k : kids) deleteTree(k);
        f.delete();
    }

    private TextView section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(cSub);
        t.setPadding(dp(4), dp(18), 0, dp(8));
        return t;
    }

    private EditText input(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextSize(13);
        e.setTextColor(cText);
        e.setHintTextColor(cSub);
        e.setHint(hint);
        e.setBackground(UiKit.round(this, cCard, cStroke, 12));
        e.setPadding(dp(12), dp(11), dp(12), dp(11));
        return e;
    }

    private LinearLayout.LayoutParams inputLp() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private TextView button(String text, int fill, int textColor) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(textColor);
        t.setGravity(Gravity.CENTER);
        t.setBackground(UiKit.roundSolid(this, fill, 14));
        return t;
    }

    private int dp(int v) {
        return UiKit.dp(this, v);
    }

    private void toast(String m) {
        Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
    }
}