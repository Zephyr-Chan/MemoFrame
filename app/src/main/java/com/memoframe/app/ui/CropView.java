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

/** 将手势换算为图像的缩放和偏移，预览裁切范围。 */
final class CropView extends View {
    private final Bitmap bitmap;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF image = new RectF();
    private final RectF crop;
    private float startX, startY;
    private final int rotation;

    /** 调用父类初始化视图，再设置本控件显示或接收手势所需的初始状态。 */
    CropView(Context context, Bitmap bitmap, Story.Edit current) {
        super(context);
        this.bitmap = bitmap;
        rotation = current.rotation();
        crop = new RectF(current.left(), current.top(), current.right(), current.bottom());
        setMinimumHeight(Math.round(330 * getResources().getDisplayMetrics().density));
        setContentDescription("预览裁剪范围，拖动绘制矩形");
    }

    /** 在画布上按先后次序绘制底色、位图、矩形。 */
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

    /** 区分按下、移动和抬起事件，按当前手势决定是否继续消费触摸。 */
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

    /** 通过标准 View 点击入口分发操作，让触摸和辅助功能触发同一行为。 */
    @Override public boolean performClick() { super.performClick(); return true; }
    /** 打开当前内容的编辑界面。 */
    Story.Edit edit() { return new Story.Edit(rotation, crop.left, crop.top, crop.right, crop.bottom); }
}
