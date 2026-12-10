package io.gitee.jesse205.store;

import android.app.Activity;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import java.io.File;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/** 应用详情页。数据从 MainActivity 静态传入，避免序列化。 */
public class DetailActivity extends Activity {

    static Entry current;

    private int cBg, cCard, cText, cSub, cAccent, cStroke;

    @Override
    public void finish() {
        super.finish();
        overridePendingTransition(R.anim.ps_in_fade, R.anim.ps_out_right);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        final Entry e = current;
        if (e == null) {
            finish();
            return;
        }

        int[] pal = Theme.palette(this);
        cBg = pal[0];
        cCard = pal[1];
        cText = pal[2];
        cSub = pal[3];
        cAccent = pal[4];
        cStroke = pal[5];

        boolean mismatch = !TextUtils.isEmpty(e.signer) && !TextUtils.isEmpty(e.installedSigner)
                && !e.signer.equalsIgnoreCase(e.installedSigner);

        // 外层：内容可滚动，底部操作栏固定——描述再长也不用滚到底才能装
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(cBg);

        ScrollView scroll = new ScrollView(this);
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(6), dp(20), dp(20));
        scroll.addView(root);

        // 返回
        LinearLayout backRow = new LinearLayout(this);
        backRow.setOrientation(LinearLayout.HORIZONTAL);
        backRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        backRow.setPadding(0, dp(8), 0, dp(10));
        ImageView backIcon = new ImageView(this);
        backIcon.setImageResource(R.drawable.ic_ab_back);
        backIcon.setColorFilter(cText);
        backIcon.setScaleType(ImageView.ScaleType.CENTER);
        // 4.4 的 Up 箭头本身就是 12x16dp，盒子照原样给 16dp，别再往 22dp 撑
        LinearLayout.LayoutParams bilp = new LinearLayout.LayoutParams(dp(16), dp(16));
        bilp.rightMargin = dp(6);
        backRow.addView(backIcon, bilp);
        TextView backText = new TextView(this);
        backText.setText("返回");
        backText.setTextSize(15);
        backText.setTextColor(cText);
        backRow.addView(backText);
        backRow.setOnClickListener(v -> finish());
        root.addView(backRow);

        // Hero：主色渐隐背景 + 居中大图标，一眼看清装的是哪个应用
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        hero.setPadding(dp(16), dp(22), dp(16), dp(20));
        GradientDrawable hbg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.night(this) ? 0x2E317AF7 : 0x240A59F7, 0x00FFFFFF & (Theme.night(this) ? 0xFF000000 : 0xFF000000)});
        hbg.setCornerRadius(dp(20));
        hbg.setStroke(Math.max(1, dp(1) / 2), cStroke);
        hero.setBackground(hbg);
        root.addView(hero, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView icon = new ImageView(this);
        hero.addView(icon, new LinearLayout.LayoutParams(dp(88), dp(88)));
        if (e.icon != null) icon.setImageBitmap(e.icon);

        TextView name = new TextView(this);
        name.setText(e.name);
        name.setTextSize(21);
        name.setTextColor(cText);
        name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        name.setGravity(android.view.Gravity.CENTER);
        name.setPadding(0, dp(14), 0, 0);
        hero.addView(name);

        TextView sub = new TextView(this);
        sub.setText("v" + e.versionName + " · " + UiKit.humanSize(e.size)
                + (e.installedVersionCode >= 0
                ? " · 已装 v" + (TextUtils.isEmpty(e.installedVersionName)
                ? String.valueOf(e.installedVersionCode) : e.installedVersionName)
                : ""));
        sub.setTextSize(12.5f);
        sub.setTextColor(cSub);
        sub.setGravity(android.view.Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, 0);
        hero.addView(sub);

        TextView pkg = new TextView(this);
        pkg.setText(e.pkg);
        pkg.setTextSize(11);
        pkg.setTextColor(cSub);
        pkg.setGravity(android.view.Gravity.CENTER);
        pkg.setPadding(0, dp(3), 0, 0);
        hero.addView(pkg);

        // 截图：横滑一排，点开看大图
        if (e.shots != null && !e.shots.isEmpty()) {
            LinearLayout sHead = new LinearLayout(this);
            sHead.setOrientation(LinearLayout.HORIZONTAL);
            sHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.topMargin = dp(22);
            root.addView(sHead, hlp);
            sHead.addView(sectionLabel("截图", 0));
            TextView cnt = new TextView(this);
            cnt.setText("  共 " + e.shots.size() + " 张");
            cnt.setTextSize(11);
            cnt.setTextColor(cSub);
            sHead.addView(cnt);

            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            hs.setClipToPadding(false);
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setPadding(0, dp(10), dp(4), 0);
            hs.addView(strip);
            root.addView(hs);
            // 图片是异步变宽的，宽度一变 ScrollView 会把偏移留在中间，强制回到最左
            hs.addOnLayoutChangeListener((v, l, t, rr, b, ol, ot, orr, ob) -> {
                if (v.getScrollX() != 0) v.scrollTo(0, 0);
            });

            final String[] shotUrls = e.shots.toArray(new String[0]);
            for (int si = 0; si < shotUrls.length; si++) {
                final String url = shotUrls[si];
                final int shotIndex = si;
                final ShotView sv = new ShotView(this);
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(162), dp(288));
                slp.rightMargin = dp(10);
                strip.addView(sv, slp);
                sv.setOnClickListener(v -> ShotViewer.show(DetailActivity.this, shotUrls, shotIndex,
                        DetailActivity.this::loadShot));
                loadShot(url, bmp -> {
                    if (bmp == null) return;
                    sv.setBitmap(bmp, url);
                    ViewGroup.LayoutParams lp = sv.getLayoutParams();
                    lp.width = Math.max(dp(120), (int) (lp.height * (bmp.getWidth() / (float) bmp.getHeight())));
                    sv.setLayoutParams(lp);
                    hs.scrollTo(0, 0);
                });
            }
        }

        // 简介
        if (!TextUtils.isEmpty(e.summary)) {
            TextView s = new TextView(this);
            s.setText(e.summary);
            s.setTextSize(14);
            s.setTextColor(cText);
            s.setLineSpacing(dp(3), 1f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(20);
            root.addView(s, slp);
        }

        // 详情
        if (!TextUtils.isEmpty(e.description)) {
            root.addView(sectionLabel("详情", dp(20)));
            TextView d = new TextView(this);
            d.setText(e.description);
            d.setTextSize(13);
            d.setTextColor(cSub);
            d.setLineSpacing(dp(5), 1f);
            d.setPadding(dp(16), dp(14), dp(16), dp(14));
            d.setBackground(card());
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = dp(8);
            root.addView(d, dlp);
        }

        // 权限：索引带了才显示。豌豆荚那种 86 项的，先摆 8 条，按敏感度排
        if (e.perms != null && !e.perms.isEmpty()) {
            final java.util.List<String> perms = new java.util.ArrayList<>(e.perms);
            java.util.Collections.sort(perms, new java.util.Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    int ra = Perms.rank(a), rb = Perms.rank(b);
                    if (ra != rb) return ra - rb;
                    return Perms.label(a).compareToIgnoreCase(Perms.label(b));
                }
            });
            int danger = 0;
            for (String p : perms) if (Perms.sensitive(p)) danger++;

            LinearLayout pHead = new LinearLayout(this);
            pHead.setOrientation(LinearLayout.HORIZONTAL);
            pHead.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams phlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            phlp.topMargin = dp(22);
            root.addView(pHead, phlp);
            pHead.addView(sectionLabel("权限", 0));
            TextView pc = new TextView(this);
            pc.setText("  共 " + perms.size() + " 项" + (danger > 0 ? " · " + danger + " 项敏感" : ""));
            pc.setTextSize(11);
            pc.setTextColor(cSub);
            pHead.addView(pc);

            final LinearLayout permBox = new LinearLayout(this);
            permBox.setOrientation(LinearLayout.VERTICAL);
            permBox.setPadding(dp(16), dp(8), dp(16), dp(8));
            permBox.setBackground(card());
            LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            pblp.topMargin = dp(8);
            root.addView(permBox, pblp);

            final int first = Math.min(8, perms.size());
            addPermRows(permBox, perms, 0, first);
            if (perms.size() > first) {
                final TextView moreBtn = new TextView(this);
                moreBtn.setText("展开全部 " + perms.size() + " 项");
                moreBtn.setTextSize(12);
                moreBtn.setTextColor(cAccent);
                moreBtn.setGravity(android.view.Gravity.CENTER);
                moreBtn.setPadding(0, dp(10), 0, dp(4));
                moreBtn.setOnClickListener(v -> {
                    permBox.removeAllViews();
                    addPermRows(permBox, perms, 0, perms.size());
                    moreBtn.setVisibility(View.GONE);
                });
                root.addView(moreBtn);
            }
        }

        // 版本历史：索引里能下载的版本全列出来，点哪个装哪个（降级由系统把关）
        if (e.versions != null && e.versions.size() > 1) {
            root.addView(sectionLabel("版本历史", dp(20)));
            LinearLayout verBox = new LinearLayout(this);
            verBox.setOrientation(LinearLayout.VERTICAL);
            verBox.setPadding(dp(4), dp(4), dp(4), dp(4));
            verBox.setBackground(card());
            LinearLayout.LayoutParams vblp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vblp.topMargin = dp(8);
            root.addView(verBox, vblp);

            for (final Entry.Ver v : e.versions) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                row.setPadding(dp(13), dp(11), dp(13), dp(11));
                row.setBackground(UiKit.roundSolid(this, 0x00000000, 10));

                TextView nm = new TextView(this);
                nm.setText(v.name == null || v.name.isEmpty() ? String.valueOf(v.code) : v.name);
                nm.setTextSize(13);
                nm.setTextColor(cText);
                row.addView(nm, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                if (v.code == e.versionCode) {
                    nm.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                }

                TextView sz = new TextView(this);
                sz.setText("  " + UiKit.humanSize(v.size));
                sz.setTextSize(11);
                sz.setTextColor(cSub);
                row.addView(sz, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                String badge;
                int badgeColor;
                if (v.code == e.installedVersionCode) {
                    badge = "已安装";
                    badgeColor = cAccent;
                } else if (v.code == e.versionCode) {
                    badge = "最新";
                    badgeColor = cAccent;
                } else if (e.installedVersionCode > 0 && v.code < e.installedVersionCode) {
                    badge = "降级";
                    badgeColor = 0xFFE0574A;
                } else {
                    badge = "可安装";
                    badgeColor = cSub;
                }
                TextView tag = new TextView(this);
                tag.setText(badge);
                tag.setTextSize(11);
                tag.setTextColor(badgeColor);
                row.addView(tag);

                row.setOnClickListener(x -> confirmInstallVersion(e, v));
                verBox.addView(row, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            }
        }

        // 增量（有对应补丁时才显示）
        long patchSize = patchSizeFor(e);
        if (patchSize > 0) {
            root.addView(sectionLabel("更新方式", dp(20)));
            LinearLayout deltaCard = new LinearLayout(this);
            deltaCard.setOrientation(LinearLayout.VERTICAL);
            deltaCard.setPadding(dp(16), dp(14), dp(16), dp(14));
            deltaCard.setBackground(card());

            TextView t1 = new TextView(this);
            t1.setText("增量更新 · 只需 " + UiKit.humanSize(patchSize));
            t1.setTextSize(14);
            t1.setTextColor(cAccent);
            t1.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            deltaCard.addView(t1);

            TextView t2 = new TextView(this);
            long saved = Math.max(0, e.size - patchSize);
            t2.setText("整包 " + UiKit.humanSize(e.size)
                    + "，省下 " + UiKit.humanSize(saved)
                    + "（" + (e.size > 0 ? saved * 100 / e.size : 0) + "%）");
            t2.setTextSize(12);
            t2.setTextColor(cSub);
            t2.setPadding(0, dp(5), 0, 0);
            deltaCard.addView(t2);

            LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            klp.topMargin = dp(8);
            root.addView(deltaCard, klp);
        }

        // 信息
        root.addView(sectionLabel("信息", dp(22)));
        LinearLayout infoBox = new LinearLayout(this);
        infoBox.setOrientation(LinearLayout.VERTICAL);
        infoBox.setPadding(dp(16), dp(6), dp(16), dp(6));
        infoBox.setBackground(card());
        addRow(infoBox, "包名", e.pkg);
        addRow(infoBox, "版本", e.versionName + "（" + e.versionCode + "）");
        addRow(infoBox, "大小", UiKit.humanSize(e.size));
        if (!TextUtils.isEmpty(e.signer)) {
            addRow(infoBox, "签名", e.signer.substring(0, Math.min(16, e.signer.length())) + "…");
        }
        if (e.installedVersionCode >= 0) {
            addRow(infoBox, "本机版本", String.valueOf(e.installedVersionCode));
        }
        boolean canUpdate = e.installedVersionCode >= 0 && e.installedVersionCode < e.versionCode;
        if (canUpdate) {
            addRow(infoBox, "更新提醒", Ignores.isIgnored(this, e) ? "已忽略此版本" : "开启");
        }
        if (mismatch) addRow(infoBox, "注意", "签名与本机不一致，需先卸载");
        LinearLayout.LayoutParams ibp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ibp.topMargin = dp(8);
        root.addView(infoBox, ibp);

        // 底部固定操作栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setBackgroundColor(cBg);

        View line = new View(this);
        line.setBackgroundColor(cStroke);
        bar.addView(line, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2)));

        LinearLayout barInner = new LinearLayout(this);
        barInner.setOrientation(LinearLayout.VERTICAL);
        barInner.setPadding(dp(20), dp(12), dp(20), dp(14));
        bar.addView(barInner);

        TextView action = new TextView(this);
        action.setGravity(android.view.Gravity.CENTER);
        action.setTextSize(15);
        action.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(24));
        if (mismatch) {
            bg.setColor(Theme.night(this) ? 0xFF222222 : 0xFFE6E8EB);
            action.setTextColor(cSub);
            action.setText("签名冲突，无法覆盖安装");
            action.setEnabled(false);
        } else {
            bg.setColor(cAccent);
            action.setTextColor(0xFFFFFFFF);
            String sizeText = patchSize > 0 ? UiKit.humanSize(patchSize) : UiKit.humanSize(e.size);
            // 已经是最新版时别说"更新"，那是骗点击；本机版本比索引新（索引还没跟上）
            // 也按"重新安装"处理，降级要用户去版本历史里自己点
            String verb = e.installedVersionCode < 0 ? "安装"
                    : (e.installedVersionCode < e.versionCode ? "更新" : "重新安装");
            action.setText(verb + " · " + sizeText);
            action.setOnClickListener(v -> {
                MainActivity host = MainActivity.getInstance();
                if (host != null) host.startInstall(e);
                finish();
            });
        }
        action.setBackground(bg);
        barInner.addView(action, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));

        // 已装的话多给两个动作：打开、卸载。以前只能退回桌面长按图标
        if (e.installedVersionCode >= 0) {
            LinearLayout secRow = new LinearLayout(this);
            secRow.setOrientation(LinearLayout.HORIZONTAL);

            TextView openBtn = secondary("打开应用");
            openBtn.setOnClickListener(v -> {
                android.content.Intent it = getPackageManager().getLaunchIntentForPackage(e.pkg);
                if (it == null) {
                    toast("这个应用没有启动界面");
                } else {
                    try {
                        startActivity(it);
                    } catch (Exception ex) {
                        toast("打不开：" + ex.getMessage());
                    }
                }
            });
            secRow.addView(openBtn, new LinearLayout.LayoutParams(0, dp(42), 1f));

            TextView delBtn = secondary("卸载");
            delBtn.setOnClickListener(v -> doUninstall(e.pkg));
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            dlp.leftMargin = dp(8);
            secRow.addView(delBtn, dlp);

            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.topMargin = dp(8);
            barInner.addView(secRow, rlp);
        }

        // 可更新但暂时不想升：忽略这一个版本，下次索引里出了更高版本还会再提示
        if (canUpdate && !mismatch) {
            final boolean ignored = Ignores.isIgnored(this, e);
            TextView ignoreRow = new TextView(this);
            ignoreRow.setText(ignored
                    ? "已忽略 v" + e.versionName + " · 点按恢复提醒"
                    : "忽略此版本 v" + e.versionName + "，不再提示更新");
            ignoreRow.setTextSize(12);
            ignoreRow.setTextColor(cSub);
            ignoreRow.setGravity(android.view.Gravity.CENTER);
            ignoreRow.setPadding(0, dp(12), 0, 0);
            ignoreRow.setOnClickListener(v -> {
                if (Ignores.isIgnored(this, e)) {
                    Ignores.clear(this, e.pkg);
                    toast("已恢复 v" + e.versionName + " 的更新提醒");
                } else {
                    Ignores.set(this, e.pkg, e.versionCode);
                    toast("已忽略 v" + e.versionName + "，下个版本仍会提醒");
                }
                recreate();
            });
            barInner.addView(ignoreRow);
        }

        shell.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        setContentView(shell);
        setTitle(e.name);
    }

    private void addPermRows(LinearLayout box, java.util.List<String> list, int from, int to) {
        for (int i = from; i < to; i++) {
            String full = list.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(0, dp(6), 0, dp(6));

            android.text.SpannableStringBuilder sb =
                    new android.text.SpannableStringBuilder(Perms.label(full));
            if (Perms.sensitive(full)) {
                int start = sb.length();
                sb.append(" · 敏感");
                sb.setSpan(new android.text.style.ForegroundColorSpan(0xFFE84026), start, sb.length(),
                        android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
            TextView t = new TextView(this);
            t.setText(sb);
            t.setTextSize(13);
            t.setTextColor(cText);
            row.addView(t);

            // 厂商自定义的权限名光看短名认不出来，把全名垫一行小字
            if (!Perms.known(full)) {
                TextView sub = new TextView(this);
                sub.setText(full);
                sub.setTextSize(10.5f);
                sub.setTextColor(cSub);
                sub.setSingleLine(true);
                sub.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                row.addView(sub);
            }
            box.addView(row);
        }
    }

    /** 次要动作：深色底、不加粗，跟主按钮区分开。 */
    private TextView secondary(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(cText);
        t.setGravity(android.view.Gravity.CENTER);
        t.setBackground(UiKit.roundSolid(this, cCard, 12));
        return t;
    }

    private void toast(String m) {
        android.widget.Toast.makeText(this, m, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void loadShot(final String url, final java.util.function.Consumer<android.graphics.Bitmap> cb) {
        final File dir = new File(getCacheDir(), "shots");
        if (!dir.exists()) dir.mkdirs();
        final File f = new File(dir, Integer.toHexString(url.hashCode()) + ".img");
        new Thread(() -> {
            android.graphics.Bitmap bmp = null;
            try {
                if (f.isFile() && f.length() > 0) {
                    bmp = android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath());
                }
                if (bmp == null) {
                    java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(20000);
                    c.setInstanceFollowRedirects(true);
                    c.setRequestProperty("User-Agent", "PenguinStore/2.6");
                    if (c.getResponseCode() == 200) {
                        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
                        java.io.InputStream in = c.getInputStream();
                        byte[] buf = new byte[16 * 1024];
                        int n;
                        while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
                        in.close();
                        c.disconnect();
                        byte[] data = bos.toByteArray();
                        bmp = android.graphics.BitmapFactory.decodeByteArray(data, 0, data.length);
                        if (bmp != null) {
                            try (java.io.FileOutputStream os = new java.io.FileOutputStream(f)) {
                                os.write(data);
                            } catch (Exception ignored) {
                            }
                        }
                    }
                }
            } catch (Exception ignored) {
            }
            final android.graphics.Bitmap result = bmp;
            runOnUiThread(() -> cb.accept(result));
        }).start();
    }

    /** 截图卡片：圆角裁切的位图，没加载出来时画圆角占位。 */
    class ShotView extends android.view.View {
        private android.graphics.Bitmap bmp;
        private String url;
        private final android.graphics.Paint img = new android.graphics.Paint(
                android.graphics.Paint.ANTI_ALIAS_FLAG | android.graphics.Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.Paint ph = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

        ShotView(android.content.Context c) {
            super(c);
        }

        void setBitmap(android.graphics.Bitmap b, String u) {
            bmp = b;
            url = u;
            invalidate();
        }

        @Override
        protected void onDraw(android.graphics.Canvas canvas) {
            android.graphics.RectF r = new android.graphics.RectF(0, 0, getWidth(), getHeight());
            float rad = dp(14);
            if (bmp == null) {
                ph.setColor(cCard);
                canvas.drawRoundRect(r, rad, rad, ph);
                ph.setStyle(android.graphics.Paint.Style.STROKE);
                ph.setStrokeWidth(Math.max(1, dp(1) / 2));
                ph.setColor(cStroke);
                canvas.drawRoundRect(r, rad, rad, ph);
                ph.setStyle(android.graphics.Paint.Style.FILL);
            } else {
                img.setShader(new android.graphics.BitmapShader(bmp,
                        android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP));
                canvas.drawRoundRect(r, rad, rad, img);
            }
        }
    }

    /** 卸载：ACTION_DELETE → ACTION_UNINSTALL_PACKAGE → 应用详情页，一路兜底，失败要说话。 */
    private void doUninstall(String pkg) {
        android.net.Uri uri = android.net.Uri.parse("package:" + pkg);

        android.content.Intent del = new android.content.Intent(
                android.content.Intent.ACTION_DELETE, uri);
        del.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        if (tryStart(del)) return;

        android.content.Intent legacy = new android.content.Intent(
                android.content.Intent.ACTION_UNINSTALL_PACKAGE, uri);
        legacy.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        if (tryStart(legacy)) return;

        android.content.Intent detail = new android.content.Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri);
        detail.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        if (tryStart(detail)) {
            toast("系统没有卸载界面，已跳到应用详情页");
            return;
        }
        toast("无法调起卸载：系统没有可用的卸载入口");
    }

    private boolean tryStart(android.content.Intent it) {
        try {
            if (getPackageManager().resolveActivity(it, 0) == null) return false;
            startActivity(it);
            return true;
        } catch (Exception ex) {
            return false;
        }
    }

    /** 从系统界面回来（装完/卸完）重新读一遍本机版本，状态不对就整页重建。 */
    @Override
    protected void onResume() {
        super.onResume();
        Entry e = current;
        if (e == null) return;
        int now = -1;
        String nowName = null;
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(e.pkg, 0);
            now = pi.versionCode;
            nowName = pi.versionName;
        } catch (Exception ignored) {
        }
        if (now == e.installedVersionCode) return;
        e.installedVersionCode = now;
        e.installedVersionName = nowName;
        e.installedSigner = null;
        try {
            recreate();
        } catch (Exception ignored) {
        }
    }

    /** 点历史版本：降级先讲清楚后果，再交给主界面去下载安装。 */
    private void confirmInstallVersion(final Entry e, final Entry.Ver v) {
        final boolean downgrade = e.installedVersionCode > 0 && v.code < e.installedVersionCode;
        String msg = downgrade
                ? "要装的是 " + v.name + "，比现在装的 " + e.installedVersionName
                  + " 旧。系统默认不允许覆盖降级，装的时候可能会被拦下；被拦的话先卸载再装。"
                : "要安装 " + v.name + "（" + UiKit.humanSize(v.size) + "）。";
        new android.app.AlertDialog.Builder(this)
                .setTitle(downgrade ? "降级到 " + v.name : "安装 " + v.name)
                .setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton("继续", (d, w) -> {
                    MainActivity host = MainActivity.getInstance();
                    if (host == null) {
                        toast("主界面不在，回列表再试");
                        return;
                    }
                    host.startInstall(e.forVersion(v));
                    finish();
                })
                .show();
    }

    private long patchSizeFor(Entry e) {
        if (e.patches == null || e.installedVersionCode <= 0) return 0;
        JSONObject p = e.patches.optJSONObject(String.valueOf(e.installedVersionCode));
        return p == null ? 0 : p.optLong("size", 0);
    }

    private TextView sectionLabel(String text, int topMargin) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11);
        t.setTextColor(cSub);
        t.setLetterSpacing(0.06f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = topMargin;
        t.setLayoutParams(lp);
        return t;
    }

    private void addRow(LinearLayout box, String label, String value) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(9), 0, dp(9));

        TextView l = new TextView(this);
        l.setText(label);
        l.setTextSize(12);
        l.setTextColor(cSub);
        l.setWidth(dp(74));
        row.addView(l);

        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(12);
        v.setTextColor(cText);
        row.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        box.addView(row);
    }

    private GradientDrawable card() {
        return UiKit.round(this, cCard, cStroke, 16);
    }

    private int dp(int v) {
        return UiKit.dp(this, v);
    }
}