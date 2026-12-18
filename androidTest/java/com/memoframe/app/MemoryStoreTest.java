package com.memoframe.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import com.memoframe.app.memory.EventCandidates;
import com.memoframe.app.memory.MemoryStore;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class MemoryStoreTest {
    @Test public void copiesOnceAndSplitsMergesAndDeletesEvents() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "m2-" + UUID.randomUUID() + ".db";
        List<File> fixtureFiles = new ArrayList<>();
        try (MemoryDb db = new MemoryDb(context, name)) {
            var media = new MediaLibrary(context, db);
            var events = new MemoryStore(db, media, new AssetStore(context));
            List<Photo> photos = new ArrayList<>();
            long start = LocalDate.of(2023, 6, 10).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            var bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
            try {
                for (int i = 0; i < 3; i++) {
                    var file = File.createTempFile("m2-fixture-", ".png", context.getCacheDir());
                    fixtureFiles.add(file);
                    bitmap.eraseColor(i == 0 ? Color.CYAN : Color.MAGENTA);
                    try (FileOutputStream output = new FileOutputStream(file)) {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
                    }
                    var row = MediaLibrary.asset(Uri.fromFile(file).toString(), "PICKER",
                            file.getName(), "image/png", file.length(), start + i * 10_000L, "TAKEN");
                    row.put("created_at", start);
                    long id = db.getWritableDatabase().insertOrThrow("media_asset", null, row);
                    photos.add(media.photo(id));
                }
            } finally {
                bitmap.recycle();
            }
            assertEquals(1, EventCandidates.group(photos).size());
            assertEquals(1, events.candidates(false).size());
            long first = events.create("海边_%", "一次短途旅行", "旅行,夏天", photos);
            assertEquals(first, events.search("_%").get(0).id());
            assertTrue(events.search("无关").isEmpty());
            assertEquals(0, events.candidates(false).size());
            var stored = events.photos(first);
            for (Photo photo : stored) fixtureFiles.add(new File(context.getFilesDir(), photo.privatePath()));
            long another = events.create("也记了这张", "", "旅行", List.of(stored.get(0)));
            var card = events.cards("_%").get(0);
            assertEquals(first, card.event().id());
            assertEquals(events.get(first).cover(), card.cover().id());
            assertEquals(3, card.count());
            assertEquals(3, media.page("", null, "旅行", 0, 60).size());
            assertEquals(3, media.page("", null, "海边_%", 0, 60).size());
            assertEquals(1, media.page("", null, " 夏天 ", 2, 60).size());
            assertTrue(media.page("", null, "海边__", 0, 60).isEmpty());
            assertTrue(media.page("", null, "' OR 1=1 --", 0, 60).isEmpty());
            media.favoriteAll(new long[]{photos.get(2).id(), photos.get(0).id()}, true);
            assertEquals(2, media.page("favorites", photos.get(0).date(), "旅行", 0, 60).size());
            assertTrue(media.page("favorites", photos.get(0).date().plusDays(1), "旅行", 0, 60).isEmpty());
            media.favoriteAll(new long[]{photos.get(2).id(), photos.get(0).id()}, false);
            assertEquals(stored.get(0).privatePath(), events.photos(another).get(0).privatePath());
            assertNotNull(media.cleanupBlock(stored.get(0)));
            byte[] before = Files.readAllBytes(fixtureFiles.get(0).toPath());
            assertArrayEquals(before, Files.readAllBytes(fixtureFiles.get(3).toPath()));
            assertTrue(fixtureFiles.get(0).delete()); // Simulate loss of this test-owned external source.
            assertArrayEquals(before, Files.readAllBytes(fixtureFiles.get(3).toPath()));
            long split = events.split(first, "拆分", "", "", List.of(stored.get(0)));
            assertEquals(2, events.photos(first).size());
            assertNotEquals(stored.get(0).id(), events.get(first).cover());
            events.merge(split, first);
            assertEquals(3, events.photos(first).size());
            events.delete(first);
            assertEquals(1, media.page("", null, "旅行", 0, 60).size());
            assertEquals(1, events.photos(another).size());
            assertTrue(fixtureFiles.get(3).exists());
            assertTrue(fixtureFiles.get(1).exists());
        } finally {
            for (File fixture : fixtureFiles) Files.deleteIfExists(fixture.toPath());
            context.deleteDatabase(name);
        }
    }
}
