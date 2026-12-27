package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.memoframe.app.media.Photo;
import java.util.List;

/** 将封面照片叠放在相册封套中，重绑时清理旧图片。
 * Three landscape previews tucked inside a translucent colored sleeve. */
final class PhotoSleeve extends LinearLayout {
    private final FrameLayout scene;
    private final ImageView[] images = new ImageView[3];
    private final TextView title, detail, action;
    private final android.view.View glass;
    /** 调用父类初始化视图，再设置本控件显示或接收手势所需的初始状态。 */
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
        title.setGravity(Gravity.CENTER); title.setTypeface(null, android.graphics.Typeface.BOLD);
        LayoutParams tp = new LayoutParams(-1, -2); tp.topMargin = dp(16); addView(title, tp);
        detail = new TextView(context); detail.setTextSize(12); detail.setGravity(Gravity.CENTER);
        detail.setTextColor(0xff7b7e88); LayoutParams mp = new LayoutParams(-1, -2); mp.topMargin = dp(5);
        addView(detail, mp);
    }
    /** 将比较的两张照片分别交给对应图片控件，按用户选择连接或独立控制缩放。 */
    void bind(String name, List<Photo> photos, boolean expanded) {
        int[] colors = {0xffdcd7ee, 0xffeaccca, 0xffccdfe1, 0xffe5dcc7};
        int tint = colors[Math.floorMod(name.hashCode(), colors.length)];
        scene.setBackground(shape(tint, 26));
        glass.setBackground(shape((tint & 0xffffff) | 0xc6000000, 24));
        title.setText(name); detail.setText(photos.size() + " 张照片 · " + (expanded ? "轻触收起" : "轻触展开，长按选择"));
        action.setText(expanded ? "−" : "＋");
        for (int i = 0; i < images.length; i++) {
            PhotoGrid.clear(images[i]);
            images[i].setVisibility(i < photos.size() ? VISIBLE : INVISIBLE);
            if (i < photos.size()) PhotoGrid.show(images[i], photos.get(i));
        }
        setContentDescription(name + "，" + photos.size() + " 张照片，" + (expanded ? "收起" : "展开"));
    }
    /** 视图宽高改变后重新换算内容范围，使绘制与点击使用同一坐标系。 */
    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        int width = w - getPaddingLeft() - getPaddingRight();
        for (int i = 0; i < 3; i++) {
            FrameLayout.LayoutParams p = new FrameLayout.LayoutParams((width-dp(22))/3 + dp(6), dp(153));
            p.leftMargin = dp(9) + i*(width-dp(22))/3; p.topMargin = dp(9);
            images[i].setLayoutParams(p);
        }
    }
    /** 清除旧图片请求和封套内容，防止复用时显示上个相册的照片。 */
    void clear() { for (ImageView image: images) PhotoGrid.clear(image); }
    /** 按照片在封套中的位置设置外观。 */
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius));
        d.setStroke(dp(1), 0xcfffffff); return d;
    }
    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private int dp(int value) { return Math.round(value*getResources().getDisplayMetrics().density); }
}
