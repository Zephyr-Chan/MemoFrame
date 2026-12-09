package com.memoframe.app.story;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.CancellationSignal;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import com.memoframe.app.media.PhotoBitmaps;
import java.io.IOException;

public final class StoryRenderer {
    private static final int PAPER = Color.rgb(248, 246, 240);
    private static final int INK = Color.rgb(35, 43, 36);
    private static final int ACCENT = Color.rgb(53, 95, 76);
    private final Context context;
    private final Paint photoPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public StoryRenderer(Context context) { this.context = context.getApplicationContext(); }

    public Bitmap render(Story story, int maxEdge, CancellationSignal signal) throws IOException {
        boolean pair = "PAIR".equals(story.template());
        int height = pair ? 850 : 180 + story.items().size() * 650;
        int longest = Math.max(1000, height);
        float scale = Math.min((float) maxEdge / longest, 1.44f);
        Bitmap result = Bitmap.createBitmap(Math.round(1000 * scale), Math.round(height * scale), Bitmap.Config.ARGB_8888);
        boolean finished = false;
        try {
            Canvas canvas = new Canvas(result);
            canvas.drawColor(PAPER);
            canvas.scale(scale, scale);
            text(canvas, story.title(), 48, 38, 904, 50, INK, 2, Typeface.SERIF);
            for (int i = 0; i < story.items().size(); i++) {
                signal.throwIfCanceled();
                Story.Item item = story.items().get(i);
                if (pair) {
                    float x = i == 0 ? 48 : 510;
                    drawPhoto(canvas, item, new RectF(x, 174, x + 442, 624), scale);
                    text(canvas, item.photo().date().toString(), x, 646, 442, 23, ACCENT, 1, Typeface.DEFAULT);
                    text(canvas, item.caption(), x, 683, 442, 27, INK, 3, Typeface.DEFAULT);
                } else {
                    float y = 160 + i * 650;
                    text(canvas, item.photo().date().toString(), 48, y, 904, 26, ACCENT, 1, Typeface.DEFAULT);
                    drawPhoto(canvas, item, new RectF(48, y + 46, 952, y + 485), scale);
                    text(canvas, item.caption(), 48, y + 511, 904, 28, INK, 3, Typeface.DEFAULT);
                }
            }
            signal.throwIfCanceled();
            finished = true;
            return result;
        } finally {
            if (!finished) result.recycle();
        }
    }

    private void drawPhoto(Canvas canvas, Story.Item item, RectF box, float scale) throws IOException {
        Bitmap source = PhotoBitmaps.decode(context.getContentResolver(), item.photo().uri(context.getFilesDir()),
                Math.max(256, Math.min(1800, Math.round(Math.max(box.width(), box.height()) * scale * 1.3f))));
        Bitmap rotated = source;
        try {
            Story.Edit edit = item.edit();
            if (edit.rotation() != 0) {
                Matrix matrix = new Matrix();
                matrix.postRotate(edit.rotation());
                rotated = Bitmap.createBitmap(source, 0, 0, source.getWidth(), source.getHeight(), matrix, true);
            }
            float width = rotated.getWidth(), height = rotated.getHeight();
            RectF crop = new RectF(edit.left() * width, edit.top() * height, edit.right() * width, edit.bottom() * height);
            float fit = Math.max(box.width() / crop.width(), box.height() / crop.height());
            float srcWidth = box.width() / fit, srcHeight = box.height() / fit;
            Rect src = new Rect(Math.max(0, (int)(crop.centerX() - srcWidth / 2)),
                    Math.max(0, (int)(crop.centerY() - srcHeight / 2)),
                    Math.min((int) width, (int)Math.ceil(crop.centerX() + srcWidth / 2)),
                    Math.min((int) height, (int)Math.ceil(crop.centerY() + srcHeight / 2)));
            canvas.drawBitmap(rotated, src, box, photoPaint);
        } finally {
            if (rotated != source) rotated.recycle();
            source.recycle();
        }
    }

    private static void text(Canvas canvas, String value, float x, float y, int width,
                             float size, int color, int lines, Typeface font) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(font);
        StaticLayout layout = StaticLayout.Builder.obtain(value, 0, value.length(), paint, width)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).setMaxLines(lines)
                .setEllipsize(TextUtils.TruncateAt.END).build();
        canvas.save();
        canvas.translate(x, y);
        layout.draw(canvas);
        canvas.restore();
    }
}
