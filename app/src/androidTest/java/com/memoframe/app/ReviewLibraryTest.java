package com.memoframe.app;

import android.content.Context;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.ReviewLibrary;
import com.memoframe.app.revisit.ReviewLibrary.Category;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReviewLibraryTest {
    @Test public void upgradesExistingFavoritesAndRestoresDeckOrder() throws Exception {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "viewer-" + UUID.randomUUID() + ".db";
        LocalDate now = LocalDate.of(2026, 6, 10);
        try {
            try (var legacy = context.openOrCreateDatabase(name, 0, null);
                 var input = context.getAssets().open("schema_v1.sql");
                 var reader = new java.io.BufferedReader(new java.io.InputStreamReader(input))) {
                String sql = reader.lines().collect(java.util.stream.Collectors.joining("\n"));
                for (String statement : sql.split(";")) if (!statement.isBlank()) legacy.execSQL(statement);
                for (int i = 0; i < 3; i++) {
                    LocalDate date = i == 0 ? now.minusYears(1) : now.minusDays(2 - i);
                    long time = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
                    var row = MediaLibrary.asset("content://fixture/" + i, "PICKER",
                            i == 1 ? "Screenshot.png" : "photo.png", "image/png", 40, time, "TAKEN");
                    row.put("favorite", i == 0 ? 1 : 0);
                    row.put("created_at", time);
                    legacy.insertOrThrow("media_asset", null, row);
                }
                legacy.setVersion(1);
            }
            try (MemoryDb db = new MemoryDb(context, name)) {
                var media = new MediaLibrary(context, db);
                var review = new ReviewLibrary(db, media);
                assertEquals(14, db.getReadableDatabase().getVersion());
                assertEquals(0, review.viewed());
                assertEquals(1, review.group(Category.FAVORITES, now, 10).get(0).id());
                assertEquals(1, review.group(Category.TODAY, now, 10).size());
                assertEquals(now.minusYears(1),review.anniversaries(now).get(0).date());
                assertEquals(1,review.group(Category.ALL,now,10,false,
                        new com.memoframe.app.revisit.ReviewRange(now.minusDays(1),now.minusDays(1))).size());
                assertEquals(2, review.group(Category.RECENT, now, 10).size());
                assertEquals(2, review.group(Category.SCREENSHOTS, now, 10).get(0).id());
                assertEquals(3, review.restore(new long[]{3, 1, 2}).get(0).id());
                var nearby = review.nearbyDays(media.photo(2));
                assertEquals(2, nearby.size());
                assertEquals(2, nearby.get(0).id());
                assertEquals(3, nearby.get(1).id());
                assertEquals(1, review.filtered("favorites", null, "photo", 5).size());
                assertEquals(2, review.filtered("", now.minusDays(1), "screen", 5).get(0).id());
                assertArrayEquals(new long[]{3, 2, 1}, media.galleryIds("", null, ""));
                assertArrayEquals(new long[]{1}, media.galleryIds("favorites", null, ""));
                assertArrayEquals(new long[]{2}, media.galleryIds("", now.minusDays(1), "screen"));
                review.seen(1);
                assertEquals(1, review.viewed());
                assertEquals(1, review.group(Category.ALL, now, 3).get(2).id());
                new Recalls(context, db, media).hide(now);
                assertEquals(2, review.restore(new long[]{3, 1, 2}).size());
                assertTrue(review.filtered("", now, "", 5).isEmpty());
                review.reset();
                assertEquals(0, review.viewed());
                assertTrue(media.photo(1).favorite());
            }
        } finally { context.deleteDatabase(name); }
    }
}
