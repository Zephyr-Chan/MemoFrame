package com.memoframe.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.CancellationSignal;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import com.memoframe.app.story.Story;
import com.memoframe.app.story.StoryExport;
import com.memoframe.app.story.StoryRenderer;
import com.memoframe.app.story.StoryStore;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class StoryStoreTest {
    @Test public void reopensRecipesAndExportsTwoTemplatesWithoutChangingSources() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String database = "m3-" + UUID.randomUUID() + ".db";
        List<File> files = new ArrayList<>();
        List<Uri> outputs = new ArrayList<>();
        byte[] original;
        long draft;
        try {
            try (MemoryDb db = new MemoryDb(context, database)) {
                var assets = new AssetStore(context);
                var media = new MediaLibrary(context, db);
                var stories = new StoryStore(db, assets, media);
                List<Photo> chosen = new ArrayList<>();
                for (int i = 0; i < 2; i++) {
                    File file = assets.newImageFile();
                    files.add(file);
                    Bitmap bitmap = Bitmap.createBitmap(120, 85, Bitmap.Config.ARGB_8888);
                    bitmap.eraseColor(i == 0 ? Color.GREEN : Color.BLUE);
                    try (FileOutputStream out = new FileOutputStream(file)) {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out));
                    } finally { bitmap.recycle(); }
                    var row = MediaLibrary.asset(null, "CAPTURE", "合成素材", "image/jpeg", file.length(), 1000 + i, "USER");
                    row.put("private_path", assets.relative(file));
                    row.put("created_at", 1000);
                    chosen.add(media.photo(db.getWritableDatabase().insertOrThrow("media_asset", null, row)));
                }
                original = Files.readAllBytes(files.get(0).toPath());
                draft = stories.create(0, "双图测试", "PAIR", chosen);
                var item = new Story.Item(chosen.get(0), "一段说明", new Story.Edit(90, .1f, .1f, .9f, .9f));
                stories.save(new Story(draft, 0, "双图测试", "PAIR", List.of(item, stories.get(draft).items().get(1))));
            }
            try (MemoryDb db = new MemoryDb(context, database)) {
                var stories = new StoryStore(db, new AssetStore(context), new MediaLibrary(context, db));
                Story saved = stories.get(draft);
                assertEquals(90, saved.items().get(0).edit().rotation());
                assertEquals("一段说明", saved.items().get(0).caption());
                var pair = new StoryRenderer(context).render(saved, 1280, new CancellationSignal());
                assertTrue(pair.getWidth() > pair.getHeight());
                pair.recycle();
                var jpeg = StoryExport.save(context, stories, saved, false, new CancellationSignal());
                outputs.add(jpeg.uri());
                assertTrue(jpeg.indexed());
                assertEquals("image/jpeg", context.getContentResolver().getType(jpeg.uri()));
                stories.save(new Story(draft, 0, "时间轴测试", "TIMELINE", saved.items()));
                Story timeline = stories.get(draft);
                var img = new StoryRenderer(context).render(timeline, 1280, new CancellationSignal());
                assertTrue(img.getHeight() > img.getWidth());
                img.recycle();
                var png = StoryExport.save(context, stories, timeline, true, new CancellationSignal());
                outputs.add(png.uri());
                assertEquals("image/png", context.getContentResolver().getType(png.uri()));
                assertEquals(2, stories.exports().size());
                assertArrayEquals(original, Files.readAllBytes(files.get(0).toPath()));
                var canceled = new CancellationSignal();
                canceled.cancel();
                try {
                    StoryExport.save(context, stories, timeline, true, canceled);
                    fail("Cancelled rendering must stop");
                } catch (android.os.OperationCanceledException expected) {
                    assertEquals(2, stories.exports().size());
                }
            }
        } finally {
            for (Uri output : outputs) context.getContentResolver().delete(output, null, null); // Generated test outputs only.
            for (File file : files) Files.deleteIfExists(file.toPath());
            context.deleteDatabase(database);
        }
    }
}
