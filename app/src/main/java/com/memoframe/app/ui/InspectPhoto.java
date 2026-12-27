package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Matrix;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import androidx.appcompat.widget.AppCompatImageView;
import java.util.function.Consumer;

/** 为查看页面提供当前照片的详情与检查操作。
 * The same normalized point stays centered in both comparison panes, even at different resolutions. */
public final class InspectPhoto extends AppCompatImageView {
    record Focus(float zoom, float x, float y) {}
    static final Focus FIT = new Focus(1, .5f, .5f);
    private Focus focus = FIT;
    private Consumer<Focus> changed;
    private final Matrix transform = new Matrix();
    private final GestureDetector gestures;
    private final ScaleGestureDetector pinch;
    private float fitWidth, fitHeight;
    private boolean scaling;
    private final SwipeAway swipe = new SwipeAway();
    private Runnable onRemove;

    /** 按当前条目标识通知宿主移出列表。 */
    void onRemove(Runnable remove) { onRemove = remove; }

    /** 先初始化父控件，再为当前视图绑定手势识别与点击回调。 */
    public InspectPhoto(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        setClickable(true);
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            /** 读取本次捏合的缩放变化量，围绕手势焦点更新画面。 */
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom(focus.zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            /** 告诉手势识别器本次按下已接管，后续移动事件才会继续传来。 */
            @Override public boolean onDown(MotionEvent e) { return true; }
            /** 等系统排除双击后处理单击，防止一次双击还触发单击操作。 */
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { return performClick(); }
            /** 在识别为双击后按当前画面状态切换显示范围。 */
            @Override public boolean onDoubleTap(MotionEvent e) {
                zoom(focus.zoom > 1 ? 1 : 2.5f, e.getX(), e.getY());
                return true;
            }
            /** 读取本次手势的两个方向位移，用于调整当前内容的位置。 */
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (focus.zoom <= 1 || scaling || fitWidth <= 0 || fitHeight <= 0) return false;
                change(new Focus(focus.zoom, focus.x + dx / (fitWidth * focus.zoom),
                        focus.y + dy / (fitHeight * focus.zoom)));
                return true;
            }
        });
    }

    /** 沿用父类对此回调的处理，并把系统返回值原样传回。 */
    @Override public boolean performClick() { return super.performClick(); }

    // The single-tap callback above dispatches performClick after double-tap recognition.
    /** 把触摸事件分发给手势识别器，并按是否已接管决定后续事件归属。 */
    @android.annotation.SuppressLint("ClickableViewAccessibility")
    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) scaling = false;
        if (e.getPointerCount() > 1) scaling = true;
        if (scaling || focus.zoom > 1) getParent().requestDisallowInterceptTouchEvent(true);
        if (onRemove != null) swipe.onTouch(this, e, !scaling && focus.zoom <= 1, onRemove);
        pinch.onTouchEvent(e);
        gestures.onTouchEvent(e);
        return true;
    }

    /** 根据双击或缩放手势调整显示比例，限制平移范围让照片仍可见。 */
    private void zoom(float requested, float x, float y) {
        if (fitWidth <= 0 || fitHeight <= 0) return;
        float z = Math.max(1, Math.min(5, requested));
        float diff = 1 / focus.zoom - 1 / z;
        change(new Focus(z, focus.x + (x - getWidth() / 2f) * diff / fitWidth,
                focus.y + (y - getHeight() / 2f) * diff / fitHeight));
    }

    /** 系统媒体内容变化时通知上层重新检查索引。 */
    void onChange(Consumer<Focus> listener) { changed = listener; }
    /** 定位当前缩放中心。 */
    Focus focus() { return focus; }
    /** 应用本次变更并刷新对应内容。 */
    private void change(Focus point) {
        show(point);
        if (changed != null) changed.accept(focus);
    }
    /** 把目标点设为新的查看中心，再重新计算图像显示范围。 */
    void show(Focus point) { focus = point; fit(); }

    /** 替换当前图片并重新计算显示范围。 */
    @Override public void setImageDrawable(Drawable image) {
        super.setImageDrawable(image);
        if (transform != null) fit();
    }

    /** 视图宽高改变后重新换算内容范围，使绘制与点击使用同一坐标系。 */
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        fit();
    }

    /** 把图片的偏移限制在允许的边界内。 */
    private static float bound(float value, float size, float space) {
        float min = Math.min(.5f, space / (2 * size));
        return Math.max(min, Math.min(1 - min, value));
    }

    /** 使用图片尺寸和显示区宽高选择可完整显示的缩放值，并将图像中心对准查看区域。 */
    private void fit() {
        Drawable image = getDrawable();
        int width = getWidth(), height = getHeight();
        if (image == null || width == 0 || height == 0 || image.getIntrinsicWidth() < 1
                || image.getIntrinsicHeight() < 1) return;
        float fit = Math.min((float) width / image.getIntrinsicWidth(), (float) height / image.getIntrinsicHeight());
        fitWidth = fit * image.getIntrinsicWidth();
        fitHeight = fit * image.getIntrinsicHeight();
        float w = fitWidth * focus.zoom, h = fitHeight * focus.zoom;
        focus = new Focus(focus.zoom, bound(focus.x, w, width), bound(focus.y, h, height));
        transform.setScale(fit * focus.zoom, fit * focus.zoom);
        transform.postTranslate(width / 2f - focus.x * w, height / 2f - focus.y * h);
        setImageMatrix(transform);
    }
}
