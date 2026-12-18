package com.memoframe.app.ui;

import android.animation.ValueAnimator;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import androidx.core.graphics.ColorUtils;

/** A low-contrast tonal background sampled from the current photograph. */
final class Mood {
    private final View root;
    private int current = 0xff426981;
    private ValueAnimator fade;

    Mood(View root) {
        this.root = root;
        apply(current);
    }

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

    private void apply(int color) {
        current = color;
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                ColorUtils.blendARGB(color, 0xff101722, .24f), color,
                ColorUtils.blendARGB(color, 0xff101722, .67f), 0xff0c111a}));
    }

    void stop() { if (fade != null) fade.cancel(); }
}
