package com.memoframe.app.story;

import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.trip.TripStore;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** Renders a locally composed postcard or travel poster without a remote image service. */
public final class TravelArtwork {
    public record Result(Uri uri, String mime) {}
    private static final int PAPER = 0xfff1ecdf, INK = 0xff273932, ACCENT = 0xffb77548;
    private final Context context;
    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public TravelArtwork(Context context) { this.context = context.getApplicationContext(); }

    public Result save(TripStore.Card trip, List<Photo> photos, boolean poster) throws IOException {
        if (photos.isEmpty()) throw new IllegalArgumentException("请先挑选旅行照片");
        int width = poster ? 1400 : 1600, height = poster ? 1900 : 1100;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Uri uri = null;
        boolean published = false;
        try {
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(PAPER);
            if (poster) poster(canvas, trip, photos, width, height);
            else postcard(canvas, trip, photos, width, height);
            ContentValues values = new ContentValues();
            String mime = "image/jpeg";
            values.put(MediaStore.Images.Media.DISPLAY_NAME, "MemoFrame-旅行作品-" + UUID.randomUUID() + ".jpg");
            values.put(MediaStore.Images.Media.MIME_TYPE, mime);
            values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MemoFrame/Trips");
            values.put(MediaStore.Images.Media.IS_PENDING, 1);
            uri = context.getContentResolver().insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
            if (uri == null) throw new IOException("无法在系统相册创建作品");
            try (var stream = context.getContentResolver().openOutputStream(uri)) {
                if (stream == null || !bitmap.compress(Bitmap.CompressFormat.JPEG, 94, stream)) throw new IOException("作品图片写入失败");
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            if (context.getContentResolver().update(uri, values, null, null) != 1) throw new IOException("作品发布失败");
            published = true;
            return new Result(uri, mime);
        } finally {
            bitmap.recycle();
            if (!published && uri != null) context.getContentResolver().delete(uri, null, null);
        }
    }

    private void postcard(Canvas canvas, TripStore.Card trip, List<Photo> photos, int width, int height) throws IOException {
        photo(canvas, photos.get(0), new RectF(56, 56, 1056, 1044));
        text(canvas, "A TRIP TO REMEMBER", 1110, 115, 430, 24, ACCENT, 1, Typeface.DEFAULT_BOLD);
        text(canvas, trip.title(), 1110, 186, 430, 68, INK, 3, Typeface.SERIF);
        text(canvas, date(trip.startAt()), 1110, 405, 430, 27, ACCENT, 1, Typeface.DEFAULT);
        text(canvas, "把路上的光景，寄给未来的自己。", 1110, 472, 410, 32, INK, 3, Typeface.DEFAULT);
        text(canvas, trip.journal().isBlank() ? "旅行是一段被认真记下的日常。" : trip.journal(),
                1110, 590, 420, 25, 0xff5d685f, 8, Typeface.DEFAULT);
        int stamp = Math.min(3, photos.size() - 1);
        for (int i = 0; i < stamp; i++) photo(canvas, photos.get(i + 1), new RectF(1110 + i * 140, 800, 1230 + i * 140, 920));
        text(canvas, "MEMOFRAME   ·   TRAVEL NOTES", 1110, 1000, 430, 19, 0xff738075, 1, Typeface.DEFAULT);
    }

    private void poster(Canvas canvas, TripStore.Card trip, List<Photo> photos, int width, int height) throws IOException {
        photo(canvas, photos.get(0), new RectF(0, 0, width, 1270));
        Paint fade = new Paint(Paint.ANTI_ALIAS_FLAG);
        fade.setShader(new android.graphics.LinearGradient(0, 780, 0, 1270,
                new int[]{0x00000000, 0xcc15201d}, null, android.graphics.Shader.TileMode.CLAMP));
        canvas.drawRect(0, 780, width, 1270, fade);
        text(canvas, "TRAVEL JOURNAL", 74, 1020, 1250, 25, Color.WHITE, 1, Typeface.DEFAULT_BOLD);
        text(canvas, trip.title(), 74, 1058, 1250, 74, Color.WHITE, 2, Typeface.SERIF);
        text(canvas, date(trip.startAt()), 74, 1222, 1240, 26, 0xffe5e1d7, 1, Typeface.DEFAULT);
        text(canvas, trip.journal().isBlank() ? "每一段路程，都值得留下一页。" : trip.journal(),
                74, 1330, 1250, 30, INK, 4, Typeface.DEFAULT);
        int count = Math.min(4, photos.size() - 1);
        int gap = 18, thumb = count == 0 ? 0 : (width - 148 - gap * (count - 1)) / count;
        for (int i = 0; i < count; i++) {
            float left = 74 + (thumb + gap) * i;
            photo(canvas, photos.get(i + 1), new RectF(left, 1538, left + thumb, 1818));
        }
        text(canvas, "MEMOFRAME     ·     " + trip.title(), 74, 1860, width - 148, 20, 0xff778079, 1, Typeface.DEFAULT);
    }

    private void photo(Canvas canvas, Photo photo, RectF box) throws IOException {
        Bitmap image = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 1600);
        canvas.save();
        PathClip.round(canvas, box, 18);
        float fit = Math.max(box.width() / image.getWidth(), box.height() / image.getHeight());
        float sourceWidth = box.width() / fit, sourceHeight = box.height() / fit;
        Rect source = new Rect(Math.max(0, (int) ((image.getWidth() - sourceWidth) / 2)),
                Math.max(0, (int) ((image.getHeight() - sourceHeight) / 2)),
                Math.min(image.getWidth(), (int) Math.ceil((image.getWidth() + sourceWidth) / 2)),
                Math.min(image.getHeight(), (int) Math.ceil((image.getHeight() + sourceHeight) / 2)));
        canvas.drawBitmap(image, source, box, imagePaint);
        canvas.restore();
        image.recycle();
    }

    private static void text(Canvas canvas, String value, float x, float y, int maxWidth, float size,
                             int color, int lines, Typeface family) {
        String content = value == null ? "" : value;
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        paint.setTextSize(size);
        paint.setTypeface(family);
        StaticLayout layout = StaticLayout.Builder.obtain(content, 0, content.length(), paint, maxWidth)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
                .setEllipsize(TextUtils.TruncateAt.END).setMaxLines(lines).build();
        canvas.save();
        canvas.translate(x, y);
        layout.draw(canvas);
        canvas.restore();
    }

    public static Intent shareIntent(Context context, Result result) {
        Intent share = new Intent(Intent.ACTION_SEND).setType(result.mime())
                .putExtra(Intent.EXTRA_STREAM, result.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(ClipData.newUri(context.getContentResolver(), "MemoFrame 旅行作品", result.uri()));
        return Intent.createChooser(share, "分享旅行作品");
    }

    private static String date(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault())
                .toLocalDate().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE);
    }

    private static final class PathClip {
        static void round(Canvas canvas, RectF rect, float radius) {
            android.graphics.Path path = new android.graphics.Path();
            path.addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW);
            canvas.clipPath(path);
        }
    }
}
