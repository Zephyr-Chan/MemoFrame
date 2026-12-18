package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import com.memoframe.app.revisit.RevisitStore.Alignment;

public final class AlignmentView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final ScaleGestureDetector gestures;
    private Bitmap reference, newer;
    private Alignment transform = Alignment.original();
    private float opacity = .45f, split = .5f, previousX, previousY;
    private boolean grid = true;

    public AlignmentView(Context context, AttributeSet attrs) {
        super(context, attrs);
        gestures = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override public boolean onScale(ScaleGestureDetector detector) {
                transform = new Alignment(clamp(transform.scale() * detector.getScaleFactor(), .55f, 4f), transform.x(), transform.y());
                invalidate();
                return true;
            }
        });
    }

    public void images(Bitmap reference, Bitmap newer) {
        this.reference = reference;
        this.newer = newer;
        setContentDescription(newer == null ? "参考影像叠加层，拖动或双指缩放" : "今昔照片对比，拖动或双指缩放新照片");
        invalidate();
    }

    public void align(Alignment value) { transform = value; invalidate(); }
    public Alignment alignment() { return transform; }
    public void opacity(float value) { opacity = value; invalidate(); }
    public void split(float value) { split = value; invalidate(); }
    public void toggleGrid() { grid = !grid; invalidate(); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (newer == null) {
            if (reference != null) drawPhoto(canvas, reference, transform, Math.round(opacity * 255), false);
            if (grid) drawGrid(canvas);
        } else {
            canvas.drawColor(Color.rgb(29, 40, 32));
            drawPhoto(canvas, reference, Alignment.original(), 255, false);
            float divider = getWidth() * split;
            canvas.save();
            canvas.clipRect(divider, 0, getWidth(), getHeight());
            drawPhoto(canvas, newer, transform, 255, false);
            canvas.restore();
            paint.setColor(Color.WHITE);
            paint.setAlpha(255);
            paint.setStrokeWidth(4);
            canvas.drawLine(divider, 0, divider, getHeight(), paint);
        }
    }

    private void drawPhoto(Canvas canvas, Bitmap image, Alignment position, int alpha, boolean fill) {
        float xRatio = (float) getWidth() / image.getWidth(), yRatio = (float) getHeight() / image.getHeight();
        float ratio = (fill ? Math.max(xRatio, yRatio) : Math.min(xRatio, yRatio)) * position.scale();
        float width = image.getWidth() * ratio, height = image.getHeight() * ratio;
        float x = (getWidth() - width) / 2 + position.x() * getWidth();
        float y = (getHeight() - height) / 2 + position.y() * getHeight();
        paint.setAlpha(alpha);
        canvas.drawBitmap(image, null, new RectF(x, y, x + width, y + height), paint);
    }

    private void drawGrid(Canvas canvas) {
        paint.setColor(Color.WHITE);
        paint.setAlpha(82);
        paint.setStrokeWidth(1);
        for (int i = 1; i <= 2; i++) {
            canvas.drawLine(getWidth() * i / 3f, 0, getWidth() * i / 3f, getHeight(), paint);
            canvas.drawLine(0, getHeight() * i / 3f, getWidth(), getHeight() * i / 3f, paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        gestures.onTouchEvent(event);
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_UP -> {
                int index = event.getActionMasked() == MotionEvent.ACTION_POINTER_UP && event.getActionIndex() == 0 ? 1 : 0;
                previousX = event.getX(index);
                previousY = event.getY(index);
            }
            case MotionEvent.ACTION_MOVE -> {
                float x = event.getX(), y = event.getY();
                if (!gestures.isInProgress() && event.getPointerCount() == 1) {
                    transform = new Alignment(transform.scale(), clamp(transform.x() + (x - previousX) / getWidth(), -1f, 1f),
                            clamp(transform.y() + (y - previousY) / getHeight(), -1f, 1f));
                    invalidate();
                }
                previousX = x;
                previousY = y;
            }
            case MotionEvent.ACTION_UP -> performClick();
            default -> { }
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }

    private static float clamp(float value, float min, float max) { return Math.max(min, Math.min(max, value)); }
}
