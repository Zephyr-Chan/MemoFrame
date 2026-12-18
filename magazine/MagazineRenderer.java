package com.memoframe.app.magazine;

import android.content.ContentValues;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.provider.MediaStore;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import java.io.IOException;
import java.util.UUID;

/** Produces either a swipe-friendly long JPEG or a multipage PDF from the saved magazine pages. */
public final class MagazineRenderer {
    public record Result(Uri uri, String mime) {}
    private static final int PAPER = 0xfff4f0e7, INK = 0xff202a27, GREEN = 0xff375b4d, GOLD = 0xffb17c4d;
    private static final int WIDTH = 1080, PAGE_HEIGHT = 1350;
    private final Context context;
    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    public MagazineRenderer(Context context) { this.context = context.getApplicationContext(); }

    public Bitmap preview(Magazine issue,Magazine.Page page,int width) throws IOException {
        Bitmap bitmap=Bitmap.createBitmap(width,Math.round(width*PAGE_HEIGHT/(float)WIDTH),Bitmap.Config.RGB_565);
        try{Canvas canvas=new Canvas(bitmap);canvas.scale(width/(float)WIDTH,width/(float)WIDTH);
            drawPage(canvas,issue,page,page.order(),issue.pages().size());return bitmap;
        }catch(IOException|RuntimeException error){bitmap.recycle();throw error;}
    }

    public Result export(Magazine issue, boolean pdf) throws IOException {
        if (issue.pages().isEmpty()) throw new IllegalArgumentException("杂志里还没有页面");
        String mime = pdf ? "application/pdf" : "image/jpeg";
        String name = "MemoFrame-" + issue.title().replaceAll("[\\\\/:*?\"<>|]", "_")
                + (pdf ? ".pdf" : "-朋友圈长图.jpg");
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
        values.put(MediaStore.MediaColumns.MIME_TYPE, mime);
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, pdf ? "Documents/MemoFrame/Magazines" : "Pictures/MemoFrame/Magazines");
        values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri collection = pdf ? MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        Uri output = context.getContentResolver().insert(collection, values);
        if (output == null) throw new IOException("无法在系统存储中创建杂志成品");
        boolean published = false;
        try {
            try (var stream = context.getContentResolver().openOutputStream(output)) {
                if (stream == null) throw new IOException("无法写入杂志成品");
                if (pdf) writePdf(stream, issue);
                else writeLongImage(stream, issue);
            }
            ContentValues publish = new ContentValues();
            publish.put(MediaStore.MediaColumns.IS_PENDING, 0);
            if (context.getContentResolver().update(output, publish, null, null) != 1) throw new IOException("无法发布杂志成品");
            published = true;
            return new Result(output, mime);
        } finally {
            if (!published) context.getContentResolver().delete(output, null, null);
        }
    }

    private void writeLongImage(java.io.OutputStream stream, Magazine issue) throws IOException {
        int height = PAGE_HEIGHT * issue.pages().size();
        Bitmap bitmap = Bitmap.createBitmap(WIDTH, height, Bitmap.Config.RGB_565);
        try {
            Canvas canvas = new Canvas(bitmap);
            for (int i = 0; i < issue.pages().size(); i++) {
                canvas.save();
                canvas.translate(0, PAGE_HEIGHT * i);
                drawPage(canvas, issue, issue.pages().get(i), i, issue.pages().size());
                canvas.restore();
            }
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 91, stream)) throw new IOException("长图编码失败");
        } finally {
            bitmap.recycle();
        }
    }

    private void writePdf(java.io.OutputStream stream, Magazine issue) throws IOException {
        PdfDocument document = new PdfDocument();
        try {
            for (int i = 0; i < issue.pages().size(); i++) {
                PdfDocument.Page page = document.startPage(new PdfDocument.PageInfo.Builder(WIDTH, PAGE_HEIGHT, i + 1).create());
                drawPage(page.getCanvas(), issue, issue.pages().get(i), i, issue.pages().size());
                document.finishPage(page);
            }
            document.writeTo(stream);
        } finally {
            document.close();
        }
    }

    private void drawPage(Canvas canvas, Magazine issue, Magazine.Page page, int index, int total) throws IOException {
        canvas.drawColor(PAPER);
        if ("COVER".equals(page.type())) {
            CoverStyle style=CoverStyle.valueOf(issue.coverStyle());
            if(style==CoverStyle.EDITORIAL){
                text(canvas,"MEMOFRAME",58,58,964,112,INK,1,Typeface.SERIF);
                text(canvas,"VISUAL JOURNAL     /     "+(issue.startAt()>0?java.time.Instant.ofEpochMilli(issue.startAt()).atZone(java.time.ZoneId.systemDefault()).toLocalDate():"SELECTED WORK"),62,190,956,18,GREEN,1,Typeface.DEFAULT);
                text(canvas,page.title().isBlank()?issue.title():page.title(),58,236,964,46,INK,2,Typeface.SERIF);
                if(!page.photos().isEmpty())photo(canvas,page.photos().get(0),new RectF(58,365,1022,1125));
                text(canvas,page.story(),58,1160,964,25,INK,3,Typeface.SERIF);
                text(canvas,page.place(),58,1290,964,18,GREEN,1,Typeface.DEFAULT);return;
            }
            if(style==CoverStyle.PLATE){
                text(canvas,"MEMOFRAME   /   PORTFOLIO",68,70,944,22,GREEN,1,Typeface.SERIF);
                if(!page.photos().isEmpty())photoFit(canvas,page.photos().get(0),new RectF(94,210,986,1035));
                text(canvas,page.title().isBlank()?issue.title():page.title(),94,1080,892,49,INK,2,Typeface.SERIF);
                text(canvas,page.story(),94,1200,892,24,INK,2,Typeface.SERIF);
                text(canvas,page.place(),94,1290,892,17,GREEN,1,Typeface.DEFAULT);return;
            }
            if (!page.photos().isEmpty()) photo(canvas, page.photos().get(0), new RectF(42, 42, 1038, 1308));
            Paint shade = new Paint(Paint.ANTI_ALIAS_FLAG);
            shade.setShader(new android.graphics.LinearGradient(42, 760, 42, 1308,
                    new int[]{0x001b211e, 0xe51b211e}, null, android.graphics.Shader.TileMode.CLAMP));
            canvas.drawRect(42, 760, 1038, 1308, shade);
            text(canvas, "MEMOFRAME  /  VISUAL JOURNAL", 92, 970, 900, 24, Color.WHITE, 1, Typeface.DEFAULT_BOLD);
            text(canvas, page.title().isBlank() ? issue.title() : page.title(), 92, 1030, 900, 74, Color.WHITE, 2, Typeface.SERIF);
            text(canvas, page.story(), 92, 1170, 900, 23, 0xffe7e3db, 2, Typeface.DEFAULT);
            text(canvas, page.place().isBlank() ? page.title() : page.place(), 92, 1268, 900, 18, 0xffe7e3db, 1, Typeface.DEFAULT);
            return;
        }
        text(canvas, "MEMOFRAME   ·   " + String.format(java.util.Locale.ROOT, "%02d", index), 58, 42,
                WIDTH - 116, 18, GREEN, 1, Typeface.DEFAULT_BOLD);
        text(canvas, page.title(), 58, 92, WIDTH - 116, 46, INK, 2, Typeface.SERIF);
        if ("SPREAD".equals(page.type()) && page.photos().size() > 1) {
            photo(canvas, page.photos().get(0), new RectF(58, 218, 525, 1026));
            photo(canvas, page.photos().get(1), new RectF(555, 218, 1022, 1026));
            text(canvas, page.story(), 58, 1058, 930, 24, INK, 7, Typeface.SERIF);
            text(canvas, place(page.place(), page.photos().get(0)), 58, 1278, 930, 18, GREEN, 1, Typeface.DEFAULT);
        } else {
            Photo hero = page.photos().isEmpty() ? null : page.photos().get(0);
            if (hero != null) photo(canvas, hero, new RectF(58, 218, 638, 1104));
            text(canvas, page.story(), 684, 250, 338, 28, INK, 18, Typeface.SERIF);
            text(canvas, place(page.place(), hero), 684, 1100, 338, 18, GREEN, 2, Typeface.DEFAULT);
        }
        String footer = (index + 1) + " / " + total + "     ·     " + issue.title();
        text(canvas, footer, 58, 1312, WIDTH - 116, 16, 0xff7a817b, 1, Typeface.DEFAULT);
    }

    private void photoFit(Canvas canvas,Photo photo,RectF box)throws IOException{
        Bitmap bitmap=PhotoBitmaps.decode(context.getContentResolver(),photo.uri(context.getFilesDir()),1500);
        try{float scale=Math.min(box.width()/bitmap.getWidth(),box.height()/bitmap.getHeight());
            float w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale;
            canvas.drawBitmap(bitmap,null,new RectF(box.centerX()-w/2,box.centerY()-h/2,box.centerX()+w/2,box.centerY()+h/2),imagePaint);
        }finally{bitmap.recycle();}
    }

    private void photo(Canvas canvas, Photo photo, RectF box) throws IOException {
        Bitmap image = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 1500);
        float fit = Math.max(box.width() / image.getWidth(), box.height() / image.getHeight());
        float cropWidth = box.width() / fit, cropHeight = box.height() / fit;
        Rect source = new Rect(Math.max(0, (int) ((image.getWidth() - cropWidth) / 2)),
                Math.max(0, (int) ((image.getHeight() - cropHeight) / 2)),
                Math.min(image.getWidth(), (int) Math.ceil((image.getWidth() + cropWidth) / 2)),
                Math.min(image.getHeight(), (int) Math.ceil((image.getHeight() + cropHeight) / 2)));
        canvas.drawBitmap(image, source, box, imagePaint);
        image.recycle();
    }

    private static String place(String saved, Photo photo) {
        if (saved != null && !saved.isBlank()) return saved;
        return photo == null ? "" : photo.date().toString();
    }

    private static void text(Canvas canvas, String value, float x, float y, int width, float size,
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
