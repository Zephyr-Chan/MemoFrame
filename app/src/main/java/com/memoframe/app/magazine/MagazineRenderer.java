package com.memoframe.app.magazine;

import static com.memoframe.app.story.PageDrawing.text;
import com.memoframe.app.media.MediaOutput;
import android.content.Context;
import com.memoframe.app.story.PageDrawing;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.net.Uri;
import android.provider.MediaStore;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import java.io.IOException;

/** 按版式在 Canvas 绘制杂志页，协调图片区域与标题留白。
 * Produces either a swipe-friendly long JPEG or a multipage PDF from the saved magazine pages. */
public final class MagazineRenderer {
    public record Result(Uri uri, String mime) {}
    private static final int PAPER = 0xfff4f0e7, INK = 0xff202a27, GREEN = 0xff375b4d, GOLD = 0xffb17c4d;
    private static final int WIDTH = 1080, PAGE_HEIGHT = 1350;
    private final Context context;
    private final Paint imagePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    /** 从传入的页面取得应用上下文，供 MagazineRenderer 后续访问系统资源。 */
    public MagazineRenderer(Context context) { this.context = context.getApplicationContext(); }

    /** 在预览尺寸下绘制当前内容，供用户确认后再导出大图。 */
    public Bitmap preview(Magazine issue,Magazine.Page page,int width) throws IOException {
        Bitmap bitmap=Bitmap.createBitmap(width,Math.round(width*PAGE_HEIGHT/(float)WIDTH),Bitmap.Config.RGB_565);
        try{Canvas canvas=new Canvas(bitmap);canvas.scale(width/(float)WIDTH,width/(float)WIDTH);
            drawPage(canvas,issue,page,page.order(),issue.pages().size());return bitmap;
        }catch(IOException|RuntimeException error){bitmap.recycle();throw error;}
    }

    /** 先检查期刊是否有内容，再按所选输出类型决定是绘制连续长图还是逐页生成 PDF。 */
    public Result export(Magazine issue, boolean pdf) throws IOException {
        if (issue.pages().isEmpty()) throw new IllegalArgumentException("杂志里还没有页面");
        String mime = pdf ? "application/pdf" : "image/jpeg";
        String name = "MemoFrame-" + issue.title().replaceAll("[\\\\/:*?\"<>|]", "_")
                + (pdf ? ".pdf" : "-朋友圈长图.jpg");
        Uri collection = pdf ? MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                : MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY);
        String directory = pdf ? "Documents/MemoFrame/Magazines" : "Pictures/MemoFrame/Magazines";
        Uri output = MediaOutput.publish(context, collection, directory, name, mime, null, stream -> {
            if (pdf) writePdf(stream, issue);
            else writeLongImage(stream, issue);
        });
        return new Result(output, mime);
    }

    /** 按页面顺序在同一长画布上绘制，导出为连续图片。绘制结束后在 finally 中释放本次生成的中间位图。 */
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

    /** 逐页建立 PDF 画布并绘制当页照片和标题，完成后写入目标文件。 */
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

    /** 用页面类型区分封面与内页，按对应的图片框和文字留白绘制单页。 */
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

    /** 用目标框和原图宽高求出能放下整张照片的比例，计算左右或上下的留白。 */
    private void photoFit(Canvas canvas,Photo photo,RectF box)throws IOException{
        Bitmap bitmap=PhotoBitmaps.decode(context.getContentResolver(),photo.uri(context.getFilesDir()),1500);
        try{float scale=Math.min(box.width()/bitmap.getWidth(),box.height()/bitmap.getHeight());
            float w=bitmap.getWidth()*scale,h=bitmap.getHeight()*scale;
            canvas.drawBitmap(bitmap,null,new RectF(box.centerX()-w/2,box.centerY()-h/2,box.centerX()+w/2,box.centerY()+h/2),imagePaint);
        }finally{bitmap.recycle();}
    }

    /** 取得指定位置的照片。 */
    private void photo(Canvas canvas, Photo photo, RectF box) throws IOException {
        Bitmap image = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 1500);
        try {
            PageDrawing.centerCrop(canvas, image, box, imagePaint);
        } finally {
            image.recycle();
        }
    }

    /** 排定图片或文字的位置。 */
    private static String place(String saved, Photo photo) {
        if (saved != null && !saved.isBlank()) return saved;
        return photo == null ? "" : photo.date().toString();
    }
}
