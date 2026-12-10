package io.gitee.jesse205.store;

import android.content.Context;
import android.content.res.Configuration;

/** 两套配色。索引顺序：背景、卡片、文字、次要文字、强调、描边。 */
final class Theme {

    private static final int[] DARK = {
            0xFF000000, 0xFF1A1A1A, 0xFFFFFFFF, 0x99FFFFFF, 0xFF317AF7, 0x33FFFFFF
    };

    private static final int[] LIGHT = {
            0xFFF1F3F5, 0xFFFFFFFF, 0xFF000000, 0x99000000, 0xFF0A59F7, 0x1A000000
    };

    private Theme() {
    }

    static boolean night(Context c) {
        int mode = c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    static int[] palette(Context c) {
        return night(c) ? DARK : LIGHT;
    }
}