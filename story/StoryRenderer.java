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
        PosterLayout layout = PosterLayout.valueOf(story.posterLayout());
        VisualStyle style = VisualStyle.valueOf(story.visualStyle());
        int count = story.items().size();
        int height = switch (layout) {
            case HERO_GROUP -> count == 1 ? 920 : 990 + (int)Math.ceil((count - 1) / 2f) * 350;
            case HERO_COLLAGE -> 1110;
            case DOUBLE_COLUMN -> 190 + (int)Math.ceil(count / 2f) * 500;
        };
        int longest = Math.max(1000, height);
        float scale = Math.min((float) maxEdge / longest, 1.44f);
        Bitmap result = Bitmap.createBitmap(Math.round(1000 * scale), Math.round(height * scale), Bitmap.Config.ARGB_8888);
        boolean finished = false;
        try {
            Canvas canvas = new Canvas(result);
            canvas.drawColor(background(style));
            canvas.scale(scale, scale);
            int ink = ink(style), accent = accent(style);
            Typeface titleFont = style == VisualStyle.CINEMA
                    ? Typeface.create("sans-serif-light", Typeface.NORMAL) : Typeface.SERIF;
            text(canvas, story.title(), 48, 34, 904, 52, ink, 2, titleFont);
            text(canvas, style.title + "   ·   " + layout.title, 50, 96, 900, 20,
                    accent, 1, Typeface.create("sans-serif-medium", Typeface.NORMAL));
            switch (layout) {
                case HERO_GROUP -> heroGroup(canvas, story, scale, signal, style, ink, accent);
                case HERO_COLLAGE -> heroCollage(canvas, story, scale, signal, style, ink, accent);
                case DOUBLE_COLUMN -> doubleColumn(canvas, story, scale, signal, style, ink, accent);
            }
            signal.throwIfCanceled();
            finished = true;
            return result;
        } finally {
            if (!finished) result.recycle();
        }
    }

    private void heroGroup(Canvas canvas, Story story, float scale, CancellationSignal signal,
                           VisualStyle style, int ink, int accent) throws IOException {
        Story.Item hero = story.items().get(0);
        styledPhoto(canvas, hero, new RectF(48, 145, 952, 745), scale, style);
        caption(canvas, hero, 50, 766, 900, style, ink, accent, 2);
        for (int i = 1; i < story.items().size(); i++) {
            signal.throwIfCanceled();
            Story.Item item = story.items().get(i);
            float x = 48 + ((i - 1) % 2) * 462;
            float y = 900 + ((i - 1) / 2) * 350;
            styledPhoto(canvas, item, new RectF(x, y, x + 442, y + 220), scale, style);
            caption(canvas, item, x, y + 230, 442, style, ink, accent, 1);
        }
    }

    private void heroCollage(Canvas canvas, Story story, float scale, CancellationSignal signal,
                             VisualStyle style, int ink, int accent) throws IOException {
        Story.Item hero = story.items().get(0);
        styledPhoto(canvas, hero, new RectF(48, 145, 600, 960), scale, style);
        caption(canvas, hero, 50, 978, 550, style, ink, accent, 2);
        int rest = story.items().size() - 1;
        if (rest == 0) return;
        float step = 800f / rest;
        for (int i = 1; i < story.items().size(); i++) {
            signal.throwIfCanceled();
            Story.Item item = story.items().get(i);
            float top = 145 + (i - 1) * step;
            float bottom = i == story.items().size() - 1 ? 945 : 145 + i * step;
            styledPhoto(canvas, item, new RectF(620, top, 952, bottom - 8), scale, style);
            text(canvas, item.photo().date().toString(), 624, bottom - 3, 324, 16,
                    accent, 1, Typeface.create("sans-serif-medium", Typeface.NORMAL));
        }
    }

    private void doubleColumn(Canvas canvas, Story story, float scale, CancellationSignal signal,
                              VisualStyle style, int ink, int accent) throws IOException {
        for (int i = 0; i < story.items().size(); i++) {
            signal.throwIfCanceled();
            Story.Item item = story.items().get(i);
            float x = 48 + (i % 2) * 462;
            float y = 150 + (i / 2) * 500;
            styledPhoto(canvas, item, new RectF(x, y, x + 442, y + 320), scale, style);
            caption(canvas, item, x, y + 337, 442, style, ink, accent, 2);
        }
    }

    private void styledPhoto(Canvas canvas, Story.Item item, RectF box, float scale, VisualStyle style) throws IOException {
        RectF image = new RectF(box);
        if (style == VisualStyle.POLAROID) {
            Paint mount = new Paint(Paint.ANTI_ALIAS_FLAG);
            mount.setColor(Color.WHITE);
            mount.setShadowLayer(10, 0, 5, 0x26000000);
            canvas.drawRect(box.left - 9, box.top - 9, box.right + 9, box.bottom + 12, mount);
            image.inset(10, 10);
        } else if (style == VisualStyle.CINEMA) {
            Paint matte = new Paint(Paint.ANTI_ALIAS_FLAG);
            matte.setColor(Color.BLACK);
            canvas.drawRect(box, matte);
            image.inset(0, 14);
        }
        drawPhoto(canvas, item, image, scale);
        if (style == VisualStyle.CINEMA) {
            Paint rail = new Paint(Paint.ANTI_ALIAS_FLAG);
            rail.setColor(0xCCCAA56A);
            canvas.drawRect(box.left, box.top + 5, box.right, box.top + 8, rail);
        }
    }

    private static void caption(Canvas canvas, Story.Item item, float x, float y, int width,
                                VisualStyle style, int ink, int accent, int maxLines) {
        Typeface body = style == VisualStyle.POLAROID
                ? Typeface.create("serif", Typeface.NORMAL)
                : Typeface.create(style == VisualStyle.CINEMA ? "sans-serif-light" : "sans-serif", Typeface.NORMAL);
        text(canvas, item.photo().date().toString(), x, y, width, 18, accent, 1,
                Typeface.create("sans-serif-medium", Typeface.NORMAL));
        if (!item.caption().isBlank()) text(canvas, item.caption(), x, y + 24, width, 22, ink, maxLines, body);
    }

    private static int background(VisualStyle style) {
        return switch (style) {
            case PAPER -> PAPER;
            case POLAROID -> Color.rgb(239, 235, 225);
            case CINEMA -> Color.rgb(16, 19, 23);
        };
    }

    private static int ink(VisualStyle style) { return style == VisualStyle.CINEMA ? 0xFFF5F0E7 : INK; }
    private static int accent(VisualStyle style) { return style == VisualStyle.CINEMA ? 0xFFD8B878 : ACCENT; }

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
