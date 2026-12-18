package com.memoframe.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoAccess;
import com.memoframe.app.media.SimilarPhotos;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class MediaLibraryTest {
    @Test public void scansSyntheticImageTwiceAndProtectsReferences() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        String database = "m1-" + UUID.randomUUID() + ".db";
        String name = "MemoFrame-fixture-" + UUID.randomUUID() + ".png";
        String permission = PhotoAccess.permissions()[0];
        String packageName = context.getPackageName();
        boolean hadFull = PhotoAccess.scope(context) == PhotoAccess.Scope.FULL;
        if (!hadFull) instrumentation.getUiAutomation().grantRuntimePermission(packageName, permission);
        var resolver = context.getContentResolver();
        var values = new android.content.ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MemoFrameTest");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        var fixture = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        assertNotNull(fixture);
        try (MemoryDb db = new MemoryDb(context, database)) {
            Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.rgb(48, 124, 101));
            try (var stream = resolver.openOutputStream(fixture)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
            } finally {
                bitmap.recycle();
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(fixture, values, null, null);

            MediaLibrary library = new MediaLibrary(context, db);
            library.scan(new CancellationSignal(), count -> {});
            Photo photo = library.read("SELECT * FROM media_asset WHERE source_uri=?", fixture.toString()).get(0);
            var previous = library.review(photo.id(), "trash");
            assertEquals(1, library.eligibleTrash(java.util.Set.of(photo.id())).size());
            library.undo(previous);
            assertTrue(library.queued().isEmpty());
            library.favorite(photo.id(), true);
            library.scan(new CancellationSignal(), count -> {});
            var after = library.read("SELECT * FROM media_asset WHERE source_uri=?", fixture.toString());
            assertEquals(1, after.size());
            assertEquals(photo.id(), after.get(0).id());
            assertTrue(after.get(0).favorite());
            assertNotNull(library.cleanupBlock(after.get(0)));
            assertTrue(new SimilarPhotos(context, db, library).analyze(0, new CancellationSignal(), count -> {}).read() >= 1);
            try (var stream = resolver.openInputStream(fixture)) { assertTrue(stream.read() >= 0); }
        } finally {
            resolver.delete(fixture, null, null); // Test-owned, generated fixture only.
            context.deleteDatabase(database);
        }
    }
}
