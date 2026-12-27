package com.memoframe.app.story;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

/** 复用画布的居中裁切与文字绘制逻辑。
 * Shared page primitives. Each renderer still owns its typography, coordinates and image resolution. */
public final class PageDrawing {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private PageDrawing() {}

    /** 比较原图和目标框的比例，等比放大后从中心裁去框外内容。 */
    public static void centerCrop(Canvas canvas, Bitmap image, RectF box, Paint imagePaint) {
        float fit = Math.max(box.width() / image.getWidth(), box.height() / image.getHeight());
        float cropWidth = box.width() / fit, cropHeight = box.height() / fit;
        Rect source = new Rect(Math.max(0, (int) ((image.getWidth() - cropWidth) / 2)),
                Math.max(0, (int) ((image.getHeight() - cropHeight) / 2)),
                Math.min(image.getWidth(), (int) Math.ceil((image.getWidth() + cropWidth) / 2)),
                Math.min(image.getHeight(), (int) Math.ceil((image.getHeight() + cropHeight) / 2)));
        canvas.drawBitmap(image, source, box, imagePaint);
    }

    /** 依据字体测量值和可用宽度处理成行，把文字放到当前纸面指定的位置。 */
    public static void text(Canvas canvas, String value, float x, float y, int width, float size,
                             int color, int lines, Typeface typeface) {
        String content = value == null ? "" : value;
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(typeface);
        StaticLayout layout = StaticLayout.Builder.obtain(content, 0, content.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
                .setEllipsize(TextUtils.TruncateAt.END).setMaxLines(lines).build();
        canvas.save();
        canvas.translate(x, y);
        layout.draw(canvas);
        canvas.restore();
    }
}
