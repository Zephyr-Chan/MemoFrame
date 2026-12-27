package com.memoframe.app.ui;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** 从封面图取色，驱动背景色过渡并在离开时停止动画。
 * A low-contrast tonal background sampled from the current photograph. */
final class Mood {
    private final View root;
    private int current = 0xff426981;
    private ValueAnimator fade;

    /** 初始化 Mood，将根布局保存在实例中。 */
    Mood(View root) {
        this.root = root;
        apply(current);
    }

    /** 只从仍然有效的位图取样，以当前背景色作为渐变动画的起点。 */
    void update(Bitmap bitmap) {
        if (bitmap == null || bitmap.isRecycled()) return;
        int r = 0, g = 0, b = 0;
        for (int x = 1; x < 16; x += 2) for (int y = 1; y < 16; y += 2) {
            int c = bitmap.getPixel(x * bitmap.getWidth() / 16, y * bitmap.getHeight() / 16);
            r += Color.red(c);
            g += Color.green(c);
            b += Color.blue(c);
        }
        float[] hsv = new float[3];
        Color.RGBToHSV(r / 64, g / 64, b / 64, hsv);
        if (hsv[1] < .09f) hsv[0] = 206;
        hsv[1] = Math.min(.62f, hsv[1] + .22f);
        hsv[2] = .58f;
        if (fade != null) fade.cancel();
        fade = ValueAnimator.ofArgb(current, Color.HSVToColor(hsv));
        fade.setDuration(470);
        fade.addUpdateListener(value -> apply((int) value.getAnimatedValue()));
        fade.start();
    }

    /** 记录这帧的颜色并应用到背景渐变，让后续过渡从最新颜色继续。 */
    private void apply(int color) {
        current = color;
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                ColorUtils.blendARGB(color, 0xff101722, .24f), color,
                ColorUtils.blendARGB(color, 0xff101722, .67f), 0xff0c111a}));
    }

    /** 结束正在运行的操作。 */
    void stop() { if (fade != null) fade.cancel(); }
}
