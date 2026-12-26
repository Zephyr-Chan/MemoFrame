package com.memoframe.app;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteConstraintException;
import android.database.sqlite.SQLiteDatabase;
import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.Test;
import static org.junit.Assert.*;

public class MemoryDbTest {
    @Test public void enforcesReferencesAndReopensWithoutLosingData() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "m0-" + java.util.UUID.randomUUID() + ".db";
        try {
            long event;
            try (com.memoframe.app.data.MemoryDb helper = new com.memoframe.app.data.MemoryDb(context, name)) {
                SQLiteDatabase db = helper.getWritableDatabase();
                db.execSQL("INSERT INTO media_asset(source_uri,source_kind,display_name,mime_type,captured_at,time_source,created_at,updated_at) VALUES('content://test/1','PICKER','fixture','image/png',1,'USER',1,1)");
                ContentValues values = new ContentValues();
                values.put("title", "Fixture");
                values.put("start_at", 1);
                values.put("end_at", 1);
                values.put("created_at", 1);
                values.put("updated_at", 1);
                event = db.insertOrThrow("memory_event", null, values);
                db.execSQL("INSERT INTO event_asset(event_id,asset_id) VALUES(?,1)", new Object[]{event});
                try {
                    db.delete("media_asset", "id=1", null);
                    fail("Referenced source must be protected by a foreign key");
                } catch (SQLiteConstraintException expected) { }
                try (Cursor check = db.rawQuery("PRAGMA integrity_check", null)) {
                    assertTrue(check.moveToFirst());
                    assertEquals("ok", check.getString(0));
                }
                assertEquals(14, db.getVersion());
                try (Cursor tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'"
                        + " AND name NOT IN ('sqlite_sequence','android_metadata')", null)) {
                    var names = new java.util.HashSet<String>();
                    while (tables.moveToNext()) names.add(tables.getString(0));
                    assertEquals(39, names.size());
                    assertTrue(names.containsAll(java.util.List.of("media_asset", "event_asset", "video_asset",
                            "memory_collection", "social_post", "review_activity", "ai_photo_analysis",
                            "photo_gps_scan", "trip_stop", "trip_photo")));
                    assertFalse(names.contains("trip_photo_v13"));
                }
            }
            try (com.memoframe.app.data.MemoryDb helper = new com.memoframe.app.data.MemoryDb(context, name)) {
                SQLiteDatabase db = helper.getWritableDatabase();
                assertEquals(1, db.delete("memory_event", "id=?", new String[]{Long.toString(event)}));
                try (Cursor check = db.rawQuery("SELECT (SELECT count(*) FROM event_asset),(SELECT count(*) FROM media_asset)", null)) {
                    assertTrue(check.moveToFirst());
                    assertEquals(0, check.getInt(0));
                    assertEquals(1, check.getInt(1));
                }
            }
        } finally {
            context.deleteDatabase(name);
        }
    }
}
