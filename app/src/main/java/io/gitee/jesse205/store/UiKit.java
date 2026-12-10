package io.gitee.jesse205.store;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.text.DecimalFormat;

/** 尺寸换算、圆角底板、工具图标、可读体积——到处都要用的零碎，集中一处。 */
final class UiKit {

    private UiKit() {
    }

    static int dp(Context c, int v) {
        return (int) (v * c.getResources().getDisplayMetrics().density);
    }

    static float dpF(Context c, float v) {
        return v * c.getResources().getDisplayMetrics().density;
    }

    static GradientDrawable round(Context c, int fill, int stroke, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(Math.max(1, dp(c, 1) / 2), stroke);
        return d;
    }

    static GradientDrawable roundSolid(Context c, int fill, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    /** 40dp 点击区、内缩 8dp 的矢量图标按钮。 */
    static ImageView iconButton(Context c, int res, int tint) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(tint);
        // CENTER 而不是 CENTER_INSIDE：小图不会被放大，16dp 的返回箭头就按 16dp 画
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, 40), dp(c, 40)));
        return v;
    }

    /** 方图标圆角化，半径取短边的 22%。 */
    static Bitmap roundIcon(Bitmap src) {
        if (src == null) return null;
        int w = src.getWidth(), h = src.getHeight();
        Bitmap out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        p.setShader(new BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        float r = Math.min(w, h) * 0.22f;
        c.drawRoundRect(new RectF(0, 0, w, h), r, r, p);
        return out;
    }

    static String humanSize(long bytes) {
        if (bytes <= 0) return "未知";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return new DecimalFormat("0.0").format(bytes / 1024.0 / 1024.0) + " MB";
    }
}