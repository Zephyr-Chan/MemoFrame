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

/** The same normalized point stays centered in both comparison panes, even at different resolutions. */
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

    void onRemove(Runnable remove) { onRemove = remove; }

    public InspectPhoto(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        setClickable(true);
        pinch = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector d) {
                zoom(focus.zoom * d.getScaleFactor(), d.getFocusX(), d.getFocusY());
                return true;
            }
        });
        pinch.setQuickScaleEnabled(false);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) { return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { return performClick(); }
            @Override public boolean onDoubleTap(MotionEvent e) {
                zoom(focus.zoom > 1 ? 1 : 2.5f, e.getX(), e.getY());
                return true;
            }
            @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                if (focus.zoom <= 1 || scaling || fitWidth <= 0 || fitHeight <= 0) return false;
                change(new Focus(focus.zoom, focus.x + dx / (fitWidth * focus.zoom),
                        focus.y + dy / (fitHeight * focus.zoom)));
                return true;
            }
        });
    }

    @Override public boolean performClick() { return super.performClick(); }

    // The single-tap callback above dispatches performClick after double-tap recognition.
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

    private void zoom(float requested, float x, float y) {
        if (fitWidth <= 0 || fitHeight <= 0) return;
        float z = Math.max(1, Math.min(5, requested));
        float diff = 1 / focus.zoom - 1 / z;
        change(new Focus(z, focus.x + (x - getWidth() / 2f) * diff / fitWidth,
                focus.y + (y - getHeight() / 2f) * diff / fitHeight));
    }

    void onChange(Consumer<Focus> listener) { changed = listener; }
    Focus focus() { return focus; }
    private void change(Focus point) {
        show(point);
        if (changed != null) changed.accept(focus);
    }
    void show(Focus point) { focus = point; fit(); }

    @Override public void setImageDrawable(Drawable image) {
        super.setImageDrawable(image);
        if (transform != null) fit();
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        fit();
    }

    private static float bound(float value, float size, float space) {
        float min = Math.min(.5f, space / (2 * size));
        return Math.max(min, Math.min(1 - min, value));
    }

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
