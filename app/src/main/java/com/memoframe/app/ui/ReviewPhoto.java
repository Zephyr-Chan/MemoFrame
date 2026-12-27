package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import androidx.appcompat.widget.AppCompatImageView;

/** 显示单张回顾照片及其交互状态。
 * Fit the card to the image. A tall photo opens at screen width in the immersive view. */
public final class ReviewPhoto extends AppCompatImageView {
    private boolean fullscreen;
    private float overflow;
    private float offset;

    /** 将上下文和布局参数传给父控件，沿用 Android 默认的创建流程。 */
    public ReviewPhoto(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    /** 把所选照片与当前编辑状态展示到页面。 */
    void display(boolean fillWidth) {
        fullscreen = fillWidth;
        offset = 0;
        requestLayout();
    }

    /** 根据父容器给出的测量限制计算控件占用空间。 */
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        Drawable image = getDrawable();
        int width = MeasureSpec.getSize(widthSpec), height = MeasureSpec.getSize(heightSpec);
        if (image == null || image.getIntrinsicWidth() < 1 || image.getIntrinsicHeight() < 1 || height < 1) {
            super.onMeasure(widthSpec, heightSpec);
            return;
        }
        float ratio = (float) image.getIntrinsicHeight() / image.getIntrinsicWidth();
        int cardWidth = fullscreen ? width : Math.min(width, Math.round(height / ratio));
        int cardHeight = Math.max(1, Math.round(cardWidth * ratio));
        setMeasuredDimension(cardWidth, cardHeight);
        overflow = Math.max(0, cardHeight - height);
        pan(0);
    }

    /** 根据手指位移平移放大后的照片。 */
    boolean pan(float delta) {
        offset = Math.max(0, Math.min(overflow, offset + delta));
        setTranslationY(overflow / 2f - offset);
        return overflow > 0;
    }
}
