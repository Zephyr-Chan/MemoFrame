package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import com.memoframe.app.story.Story;

final class CropView extends View {
    private final Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF image = new RectF();
    private final RectF crop;
    private float startX, startY;
    private final int rotation;

    CropView(Context context, Bitmap bitmap, Story.Edit current) {
        super(context);
        this.bitmap = bitmap;
        rotation = current.rotation();
        crop = new RectF(current.left(), current.top(), current.right(), current.bottom());
        setMinimumHeight(Math.round(330 * getResources().getDisplayMetrics().density));
        setContentDescription("预览裁剪范围，拖动绘制矩形");
    }

    @Override protected void onDraw(Canvas canvas) {
        float scale = Math.min((float) getWidth() / bitmap.getWidth(), (float) getHeight() / bitmap.getHeight());
        float width = bitmap.getWidth() * scale, height = bitmap.getHeight() * scale;
        image.set((getWidth() - width) / 2, (getHeight() - height) / 2, (getWidth() + width) / 2, (getHeight() + height) / 2);
        canvas.drawColor(Color.DKGRAY);
        canvas.drawBitmap(bitmap, null, image, paint);
        paint.setColor(Color.WHITE);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3);
        canvas.drawRect(image.left + crop.left * width, image.top + crop.top * height,
                image.left + crop.right * width, image.top + crop.bottom * height, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (image.isEmpty()) return false;
        float x = Math.max(0, Math.min(1, (event.getX() - image.left) / image.width()));
        float y = Math.max(0, Math.min(1, (event.getY() - image.top) / image.height()));
        if (event.getAction() == MotionEvent.ACTION_DOWN) {
            startX = x;
            startY = y;
            return true;
        }
        if (event.getAction() == MotionEvent.ACTION_MOVE || event.getAction() == MotionEvent.ACTION_UP) {
            if (Math.abs(x - startX) >= .025f && Math.abs(y - startY) >= .025f) {
                crop.set(Math.min(startX, x), Math.min(startY, y), Math.max(startX, x), Math.max(startY, y));
                invalidate();
            }
            if (event.getAction() == MotionEvent.ACTION_UP) performClick();
        }
        return true;
    }

    @Override public boolean performClick() { super.performClick(); return true; }
    Story.Edit edit() { return new Story.Edit(rotation, crop.left, crop.top, crop.right, crop.bottom); }
}
