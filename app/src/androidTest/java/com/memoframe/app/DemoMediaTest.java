package com.memoframe.app;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.DemoMedia;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.memory.MemoryStore;
import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.Test;
import static org.junit.Assert.*;

public class DemoMediaTest {
    @Test public void bundledSamplesLoadOnceAndProvideTwoDateGroups() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "demo-test-" + UUID.randomUUID() + ".db";
        File files = Files.createTempDirectory(context.getCacheDir().toPath(), "demo-test-").toFile();
        LocalDate today = LocalDate.of(2026, 12, 9);
        try (MemoryDb db = new MemoryDb(context, name)) {
            var demo = new DemoMedia(context, db, files);
            var media = new MediaLibrary(context, db);
            assertEquals(0, demo.count());
            assertEquals(6, demo.load(today));
            var before = media.page(DemoMedia.FILTER, null, 0);
            assertEquals(6, before.size());
            assertEquals(3, media.page(DemoMedia.FILTER, today.minusYears(1), 0).size());
            assertEquals(3, media.page(DemoMedia.FILTER, today.minusYears(1).minusDays(2), 0).size());
            assertTrue(before.stream().allMatch(photo -> photo.source() == null && DemoMedia.ALBUM.equals(photo.bucket())));
            media.favorite(before.get(0).id(), true);
            assertEquals(0, demo.load(today.plusDays(1)));
            var after = media.page(DemoMedia.FILTER, null, 0);
            assertEquals(6, demo.count());
            assertEquals(before.get(0).id(), after.get(0).id());
            assertEquals(before.get(0).date(), after.get(0).date());
            assertTrue(after.get(0).favorite());
            assertNotNull(media.cleanupBlock(after.get(0)));
            var groups = new MemoryStore(db, media, new AssetStore(context)).candidates(false);
            assertEquals(2, groups.size());
            assertTrue(groups.stream().allMatch(group -> group.size() == 3));
            for (var photo : after) {
                var image = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(files), 128);
                try { assertTrue(image.getWidth() > 0); }
                finally { image.recycle(); }
            }
        } finally {
            try (var paths = Files.walk(files.toPath())) {
                for (var path : paths.sorted(Comparator.reverseOrder()).collect(Collectors.toList())) Files.delete(path);
            }
            context.deleteDatabase(name);
        }
    }
}
