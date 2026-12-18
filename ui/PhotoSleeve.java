package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.memoframe.app.media.Photo;
import java.util.List;

/** Three landscape previews tucked inside a translucent colored sleeve. */
final class PhotoSleeve extends LinearLayout {
    private final FrameLayout scene;
    private final ImageView[] images = new ImageView[3];
    private final TextView title, detail, action;
    private final android.view.View glass;
    PhotoSleeve(Context context) {
        super(context);
        setOrientation(VERTICAL);
        setPadding(dp(6), dp(18), dp(6), dp(12));
        scene = new FrameLayout(context);
        scene.setBackground(shape(0xffdcd7ee, 26));
        scene.setClipToOutline(true);
        addView(scene, new LayoutParams(-1, dp(176)));
        for (int i = 0; i < 3; i++) {
            ImageView image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(shape(Color.WHITE, 20));
            image.setClipToOutline(true);
            image.setForeground(context.getDrawable(com.memoframe.app.R.drawable.fan_rim));
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            images[i] = image;
            scene.addView(image);
        }
        glass = new android.view.View(context);
        FrameLayout.LayoutParams sleeve = new FrameLayout.LayoutParams(-1, dp(61), Gravity.BOTTOM);
        scene.addView(glass, sleeve);
        action = new TextView(context);
        action.setText("＋"); action.setTextSize(26); action.setTextColor(0xff24252c);
        action.setGravity(Gravity.CENTER); action.setBackground(shape(0xfaffffff, 24));
        FrameLayout.LayoutParams ap = new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.BOTTOM | Gravity.END);
        ap.setMargins(0, 0, dp(14), dp(10)); scene.addView(action, ap);
        title = new TextView(context); title.setTextSize(19); title.setTextColor(0xff20232c);
        title.setGravity(Gravity.CENTER); title.setTypeface(null, 1);
        LayoutParams tp = new LayoutParams(-1, -2); tp.topMargin = dp(16); addView(title, tp);
        detail = new TextView(context); detail.setTextSize(12); detail.setGravity(Gravity.CENTER);
        detail.setTextColor(0xff7b7e88); LayoutParams mp = new LayoutParams(-1, -2); mp.topMargin = dp(5);
        addView(detail, mp);
    }
    void bind(String name, List<Photo> photos, boolean expanded) {
        int[] colors = {0xffdcd7ee, 0xffeaccca, 0xffccdfe1, 0xffe5dcc7};
        int tint = colors[Math.floorMod(name.hashCode(), colors.length)];
        scene.setBackground(shape(tint, 26));
        glass.setBackground(shape((tint & 0xffffff) | 0xc6000000, 24));
        title.setText(name); detail.setText(photos.size() + " 张照片 · " + (expanded ? "轻触收起" : "轻触展开，长按选择"));
        action.setText(expanded ? "−" : "＋");
        for (int i = 0; i < images.length; i++) {
            Glide.with(images[i]).clear(images[i]);
            images[i].setVisibility(i < photos.size() ? VISIBLE : INVISIBLE);
            if (i < photos.size()) PhotoGrid.show(images[i], photos.get(i));
        }
        setContentDescription(name + "，" + photos.size() + " 张照片，" + (expanded ? "收起" : "展开"));
    }
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        int width = w - getPaddingLeft() - getPaddingRight();
        for (int i = 0; i < 3; i++) {
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams((width-dp(22))/3 + dp(6), dp(153));
            p.leftMargin = dp(9) + i*(width-dp(22))/3; p.topMargin = dp(9);
            images[i].setLayoutParams(p);
        }
    }
    void clear() { for (ImageView image: images) Glide.with(image).clear(image); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), 0xcfffffff); return d;
    }
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
