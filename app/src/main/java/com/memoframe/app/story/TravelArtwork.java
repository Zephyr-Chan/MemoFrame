package com.memoframe.app.story;

import static com.memoframe.app.story.PageDrawing.text;
import android.content.ClipData;
import com.memoframe.app.media.MediaOutput;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.provider.MediaStore;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.trip.TripStore;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

/** 用行程内容和沿途照片绘制旅行作品。
 * Renders a locally composed postcard or travel poster without a remote image service. */
public final class TravelArtwork {
    public record Result(Uri uri, String mime) {}
    private static final int PAPER = 0xfff1ecdf, INK = 0xff273932, ACCENT = 0xffb77548;
    private final Context context;
    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    /** 从传入的页面取得应用上下文，供 TravelArtwork 后续访问系统资源。 */
    public TravelArtwork(Context context) { this.context = context.getApplicationContext(); }

    /** 依据本次选择的旅行版式生成成品，并将结果交给系统相册输出入口。绘制结束后在 finally 中释放本次生成的中间位图。 */
    public Result save(TripStore.Card trip, List<Photo> photos, boolean poster) throws IOException {
        if (photos.isEmpty()) throw new IllegalArgumentException("请先挑选旅行照片");
        int width = poster ? 1400 : 1600, height = poster ? 1900 : 1100;
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(bitmap);
            canvas.drawColor(PAPER);
            if (poster) poster(canvas, trip, photos, width, height);
            else postcard(canvas, trip, photos, width, height);
            String mime = "image/jpeg";
            String name = "MemoFrame-旅行作品-" + UUID.randomUUID() + ".jpg";
            Uri collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
            Uri uri = MediaOutput.publish(context, collection, "Pictures/MemoFrame/Trips", name, mime, null, stream -> {
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 94, stream)) throw new IOException("作品图片写入失败");
            });
            return new Result(uri, mime);
        } finally {
            bitmap.recycle();
        }
    }

    /** 由站点信息生成明信片文案，在主图旁绘制日期、地点和手写区。 */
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

    /** 分配路线、主照片和标题的位置，把行程重点排成竖版成品。 */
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

    /** 按成品版面的尺寸取图，比较目标框和原片比例，计算应落在图框中的范围。 */
    private void photo(Canvas canvas, Photo photo, RectF box) throws IOException {
        Bitmap image = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 1600);
        canvas.save();
        try {
            android.graphics.Path path = new android.graphics.Path();
            path.addRoundRect(box, 18, 18, android.graphics.Path.Direction.CW);
            canvas.clipPath(path);
            PageDrawing.centerCrop(canvas, image, box, imagePaint);
        } finally {
            canvas.restore();
            image.recycle();
        }
    }

    /** 以刚生成的图片 URI 为附件，设置文件类型和临时读权限，让系统展示可以接收图片的应用。 */
    public static Intent shareIntent(Context context, Result result) {
        Intent share = new Intent(Intent.ACTION_SEND).setType(result.mime())
                .putExtra(Intent.EXTRA_STREAM, result.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        share.setClipData(ClipData.newUri(context.getContentResolver(), "MemoFrame 旅行作品", result.uri()));
        return Intent.createChooser(share, "分享旅行作品");
    }

    /** 把行程的时间值转换成画面中使用的日期标签，标题区和页面说明沿用相同格式。 */
    private static String date(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(java.time.ZoneId.systemDefault())
                .toLocalDate().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE);
    }
}
