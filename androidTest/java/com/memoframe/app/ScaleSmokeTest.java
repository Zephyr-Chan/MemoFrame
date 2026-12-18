package com.memoframe.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.CancellationSignal;
import android.os.Debug;
import android.os.SystemClock;
import android.util.Log;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.SimilarPhotos;
import com.memoframe.app.story.StoryRenderer;
import com.memoframe.app.story.StoryStore;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ScaleSmokeTest {
    @Test public void paginatesOneThousandComputesFiveHundredAndRendersLargeTimeline() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "scale-" + UUID.randomUUID() + ".db";
        List<File> files = new ArrayList<>();
        try (MemoryDb db = new MemoryDb(context, name)) {
            var assets = new AssetStore(context);
            var library = new MediaLibrary(context, db);
            long now = System.currentTimeMillis();
            byte[] small = image(192, 144);
            byte[] large = image(4096, 3072);
            var sql = db.getWritableDatabase();
            sql.beginTransaction();
            try {
                for (int i = 0; i < 1000; i++) {
                    File file = assets.newImageFile();
                    files.add(file);
                    Files.write(file.toPath(), i == 999 ? large : small);
                    var photo = MediaLibrary.asset(null, "CAPTURE", "合成压力素材 " + i,
                            "image/jpeg", file.length(), now - (999 - i) * 1000L, "TAKEN");
                    photo.put("private_path", assets.relative(file));
                    photo.put("bucket_name", "MemoFrameScale");
                    photo.put("created_at", now);
                    sql.insertOrThrow("media_asset", null, photo);
                }
                sql.setTransactionSuccessful();
            } finally { sql.endTransaction(); }

            var first = library.page("", null, 0);
            assertEquals(60, first.size());
            long before = SystemClock.elapsedRealtime();
            library.page("", null, 0);
            long warm = SystemClock.elapsedRealtime() - before;
            int total = 0;
            for (int offset = 0; offset < 1000; offset += MediaLibrary.PAGE_SIZE) {
                total += library.page("", null, offset).size();
            }
            assertEquals(1000, total);

            long pssBefore = Debug.getPss();
            before = SystemClock.elapsedRealtime();
            var analyzed = new SimilarPhotos(context, db, library).analyze(0, new CancellationSignal(), count -> {});
            long analysis = SystemClock.elapsedRealtime() - before;
            long pssAfterAnalysis = Debug.getPss();
            assertEquals(500, analyzed.read());
            assertFalse(analyzed.groups().isEmpty());

            var drafts = new StoryStore(db, assets, library);
            long id = drafts.create(0, "压力测试时间轴", "TIMELINE", first.subList(0, 6));
            before = SystemClock.elapsedRealtime();
            Bitmap rendered = new StoryRenderer(context).render(drafts.get(id), 4096, new CancellationSignal());
            long renderMillis = SystemClock.elapsedRealtime() - before;
            long pssAfterRender = Debug.getPss();
            assertEquals(6, drafts.get(id).items().size());
            assertTrue(rendered.getHeight() <= 4096);
            assertTrue((long) rendered.getHeight() * rendered.getWidth() <= 8_000_000L);
            rendered.recycle();
            Log.i("MemoFrameScale", "photos=1000 analyzed=500 warm_query_ms=" + warm + " analysis_ms=" + analysis
                    + " long_render_ms=" + renderMillis + " pss_kb_before=" + pssBefore
                    + " pss_kb_after_analysis=" + pssAfterAnalysis + " pss_kb_after_render=" + pssAfterRender);
        } finally {
            for (File file : files) Files.deleteIfExists(file.toPath());
            context.deleteDatabase(name);
        }
    }

    private static byte[] image(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        try {
            var canvas = new Canvas(bitmap);
            var paint = new Paint();
            canvas.drawColor(Color.rgb(79, 114, 103));
            paint.setColor(Color.rgb(225, 182, 135));
            canvas.drawCircle(width * .64f, height * .4f, height * .24f, paint);
            var buffer = new ByteArrayOutputStream();
            assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 88, buffer));
            return buffer.toByteArray();
        } finally {
            bitmap.recycle();
        }
    }
}
