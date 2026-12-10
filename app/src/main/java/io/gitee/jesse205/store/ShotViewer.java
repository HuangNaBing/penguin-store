package io.gitee.jesse205.store;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 详情页截图看大图：整屏黑底，左右滑翻页（跟手 + 惯性 + 吸附），下拖关闭。
 * 不用 ViewPager，也不引 androidx。
 */
class ShotViewer {

    interface Loader {
        void load(String url, java.util.function.Consumer<Bitmap> cb);
    }

    static void show(final Activity act, final String[] urls, int start, final Loader loader) {
        if (act == null || act.isFinishing() || urls == null || urls.length == 0) return;

        final Dialog d = new Dialog(act, android.R.style.Theme_Black_NoTitleBar);
        final FrameLayout box = new FrameLayout(act);
        box.setBackgroundColor(Color.BLACK);

        final int begin = Math.max(0, Math.min(start, urls.length - 1));
        final Pager pager = new Pager(act, urls, begin, loader);
        box.addView(pager, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        final TextView counter = new TextView(act);
        counter.setTextColor(0xCCFFFFFF);
        counter.setTextSize(12);
        counter.setGravity(Gravity.CENTER);
        counter.setPadding(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6));
        counter.setBackground(UiKit.roundSolid(act, 0x66000000, 14));
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        clp.bottomMargin = dp(act, 34);
        box.addView(counter, clp);

        TextView close = new TextView(act);
        close.setText("×");
        close.setTextSize(22);
        close.setTextColor(0xCCFFFFFF);
        close.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams xlp = new FrameLayout.LayoutParams(dp(act, 44), dp(act, 44),
                Gravity.TOP | Gravity.END);
        xlp.topMargin = dp(act, 8);
        xlp.rightMargin = dp(act, 8);
        box.addView(close, xlp);

        final Runnable dismiss = new Runnable() {
            @Override
            public void run() {
                // 关的时候整屏缩一点淡出，别硬切
                box.animate().alpha(0f).scaleX(0.92f).scaleY(0.92f)
                        .setDuration(150).withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    d.dismiss();
                                } catch (Exception ignored) {
                                }
                            }
                        }).start();
            }
        };
        close.setOnClickListener(v -> dismiss.run());
        pager.onClose = new Runnable() {
            @Override
            public void run() {
                pager.animate().translationY(pager.getHeight()).alpha(0f)
                        .setDuration(180).withEndAction(dismiss).start();
            }
        };
        pager.onPage = new Pager.OnPage() {
            @Override
            public void at(int i) {
                counter.animate().alpha(0f).setDuration(80).withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        counter.setText(label(i, urls.length));
                        counter.animate().alpha(1f).setDuration(120).start();
                    }
                }).start();
            }
        };
        counter.setText(label(begin, urls.length));

        d.setContentView(box, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        d.setCanceledOnTouchOutside(true);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.BLACK));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        }
        // 打开时轻微放大淡入
        box.setAlpha(0f);
        box.setScaleX(0.94f);
        box.setScaleY(0.94f);
        box.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(170).setInterpolator(new DecelerateInterpolator(1.4f)).start();
    }

    private static String label(int i, int n) {
        return (i + 1) + " / " + n + "   ·   左右滑翻页，下拉关闭";
    }

    private static int dp(Context c, int v) {
        return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
    }

    /** 跟着手指走的翻页容器：offset 就是当前页相对屏幕的位移。 */
    static class Pager extends View {
        interface OnPage {
            void at(int index);
        }

        private final String[] urls;
        private final Bitmap[] bmps;
        private final Loader loader;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint bg = new Paint();
        private final Paint hint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private int idx;
        private float offset;
        private float downX, downY, dy;
        private boolean decided, horizontal;
        private VelocityTracker vt;
        private ValueAnimator anim;

        OnPage onPage;
        Runnable onClose;

        Pager(Context c, String[] urls, int start, Loader loader) {
            super(c);
            this.urls = urls;
            this.loader = loader;
            this.idx = start;
            this.bmps = new Bitmap[urls.length];
            setBackgroundColor(Color.BLACK);
            hint.setColor(0x88FFFFFF);
            hint.setTextSize(dp(c, 13));
            hint.setTextAlign(Paint.Align.CENTER);
            loadAround();
        }

        private static int dp(Context c, float v) {
            return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f);
        }

        private int dp(float v) {
            return dp(getContext(), v);
        }

        private void loadAt(int i) {
            if (i < 0 || i >= urls.length || bmps[i] != null) return;
            loader.load(urls[i], b -> {
                if (b == null) return;
                bmps[i] = b;
                invalidate();
            });
        }

        private void loadAround() {
            loadAt(idx);
            loadAt(idx + 1);
            loadAt(idx - 1);
        }

        private void cancelAnim() {
            if (anim != null && anim.isRunning()) anim.cancel();
        }

        private void animateOffsetTo(final float target, final int newIdx, long dur) {
            cancelAnim();
            anim = ValueAnimator.ofFloat(offset, target);
            anim.setDuration(dur);
            anim.setInterpolator(new DecelerateInterpolator(1.6f));
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    offset = (Float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.addListener(new AnimatorListenerAdapter() {
                boolean cancelled;

                @Override
                public void onAnimationCancel(Animator a) {
                    cancelled = true;
                }

                @Override
                public void onAnimationEnd(Animator a) {
                    if (cancelled) return;
                    if (newIdx >= 0) {
                        idx = newIdx;
                        offset = 0;
                        loadAround();
                        if (onPage != null) onPage.at(idx);
                    }
                    invalidate();
                }
            });
            anim.start();
        }

        @Override
        public boolean onTouchEvent(MotionEvent ev) {
            if (vt == null) vt = VelocityTracker.obtain();
            vt.addMovement(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    cancelAnim();
                    downX = ev.getX();
                    downY = ev.getY();
                    dy = 0;
                    decided = false;
                    horizontal = false;
                    return true;
                case MotionEvent.ACTION_MOVE: {
                    float dx = ev.getX() - downX;
                    dy = ev.getY() - downY;
                    if (!decided && (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6))) {
                        decided = true;
                        horizontal = Math.abs(dx) > Math.abs(dy) * 1.15f;
                    }
                    if (!decided) return true;
                    if (horizontal) {
                        offset = rubber(dx);
                        invalidate();
                    } else {
                        setTranslationY(dy);
                        setAlpha(Math.max(0.3f, 1f - Math.abs(dy) / (getHeight() * 1.2f)));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL: {
                    float vx = 0, vy = 0;
                    if (vt != null) {
                        vt.computeCurrentVelocity(1000);
                        vx = vt.getXVelocity();
                        vy = vt.getYVelocity();
                        vt.recycle();
                        vt = null;
                    }
                    if (decided && !horizontal) {
                        boolean out = Math.abs(dy) > dp(110) || Math.abs(vy) > 950;
                        if (out && onClose != null) {
                            onClose.run();
                        } else {
                            animate().translationY(0).alpha(1f).setDuration(160).start();
                        }
                        return true;
                    }
                    if (decided && horizontal) {
                        boolean forward = offset < 0;
                        boolean fast = (!forward && vx > 750) || (forward && vx < -750);
                        boolean far = Math.abs(offset) > getWidth() * 0.24f;
                        int target = -1;
                        if (forward && (far || fast)) {
                            if (idx + 1 < urls.length) target = idx + 1;
                        } else if (!forward && (far || fast)) {
                            if (idx - 1 >= 0) target = idx - 1;
                        }
                        if (target >= 0) {
                            loadAt(target);
                            float edge = forward ? -getWidth() : getWidth();
                            animateOffsetTo(edge, target, 210);
                        } else {
                            animateOffsetTo(0, -1, 190);
                        }
                    }
                    return true;
                }
            }
            return true;
        }

        /** 到头了给点阻尼，别硬顶。 */
        private float rubber(float dx) {
            if (idx == 0 && dx > 0) return dx * 0.32f;
            if (idx == urls.length - 1 && dx < 0) return dx * 0.32f;
            return dx;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            bg.setColor(Color.BLACK);
            canvas.drawRect(0, 0, getWidth(), getHeight(), bg);

            if (offset > 0 && idx - 1 >= 0) drawPage(canvas, bmps[idx - 1], offset - getWidth());
            if (offset < 0 && idx + 1 < urls.length) drawPage(canvas, bmps[idx + 1], offset + getWidth());
            drawPage(canvas, bmps[idx], offset);

            if (bmps[idx] == null) {
                canvas.drawText("加载中…", getWidth() / 2f, getHeight() / 2f, hint);
            }
        }

        private void drawPage(Canvas canvas, Bitmap b, float ox) {
            if (b == null) return;
            int w = getWidth(), h = getHeight();
            float scale = Math.min(w / (float) b.getWidth(), h / (float) b.getHeight());
            float dw = b.getWidth() * scale, dh = b.getHeight() * scale;
            float left = (w - dw) / 2f + ox;
            float top = (h - dh) / 2f;
            canvas.drawBitmap(b, null, new RectF(left, top, left + dw, top + dh), paint);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            loadAround();
        }
    }
}