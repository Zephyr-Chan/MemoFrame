package com.memoframe.app;

import android.content.Context;
import android.graphics.Bitmap;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import com.memoframe.app.memory.MemoryStore;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.RevisitStore;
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

public class RecallsTest {
    @Test public void respectsLeapDayAndHiddenEventsAndPersistsARevisitPair() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "m4-" + UUID.randomUUID() + ".db";
        List<File> files = new ArrayList<>();
        try (MemoryDb db = new MemoryDb(context, name)) {
            var assets = new AssetStore(context);
            var media = new MediaLibrary(context, db);
            var memories = new MemoryStore(db, media, assets);
            var recalls = new Recalls(context, db, media);
            var revisits = new RevisitStore(db, assets, media, memories);
            File source = assets.newImageFile();
            files.add(source);
            Bitmap fixture = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888);
            try (FileOutputStream out = new FileOutputStream(source)) {
                assertTrue(fixture.compress(Bitmap.CompressFormat.JPEG, 100, out));
            } finally { fixture.recycle(); }
            LocalDate leap = LocalDate.of(2020, 2, 29);
            long taken = leap.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            var row = MediaLibrary.asset(null, "CAPTURE", "fixture", "image/jpeg", source.length(), taken, "TAKEN");
            row.put("created_at", taken);
            row.put("private_path", assets.relative(source));
            Photo photo = media.photo(db.getWritableDatabase().insertOrThrow("media_asset", null, row));
            assertTrue(recalls.today(LocalDate.of(2023, 2, 28)).isEmpty());
            assertEquals(1, recalls.today(LocalDate.of(2024, 2, 29)).size());
            recalls.hide(leap);
            assertTrue(recalls.random().isEmpty());
            recalls.unhide(leap);
            long event = memories.create("测试事件", "", "", List.of(photo));
            long hidden = memories.create("私密事件", "", "", List.of(photo));
            memories.hidden(hidden, true);
            assertTrue(recalls.random().isEmpty());
            memories.hidden(hidden, false);
            assertEquals(1, recalls.random().size());
            var align = new RevisitStore.Alignment(1.1f, .05f, -.1f);
            long id = revisits.save(event, photo.id(), source, align);
            var revisit = revisits.get(id);
            File capture = new File(context.getFilesDir(), revisit.newer().privatePath());
            files.add(capture);
            assertArrayEquals(Files.readAllBytes(source.toPath()), Files.readAllBytes(capture.toPath()));
            assertEquals(align, revisit.alignment());
            assertEquals(2, memories.photos(event).size());
            try {
                memories.remove(event, photo.id());
                fail("Cannot unlink a reference used by a revisit");
            } catch (IllegalArgumentException expected) { assertEquals(2, memories.photos(event).size()); }
            revisits.remove(id);
            memories.remove(event, photo.id());
            assertEquals(1, memories.photos(event).size());
        } finally {
            for (File file : files) Files.deleteIfExists(file.toPath());
            context.deleteDatabase(name);
        }
    }
}
