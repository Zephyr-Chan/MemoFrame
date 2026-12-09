package com.memoframe.app.media;

import static android.provider.MediaStore.Images.Media.*;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import com.memoframe.app.data.MemoryDb;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntConsumer;

public final class MediaLibrary {
    public static final int PAGE_SIZE = 60;
    public static final String VISIBLE = "(a.private_path IS NOT NULL OR a.source_access='AVAILABLE')";
    private static final String[] COLUMNS = {_ID, DISPLAY_NAME, MIME_TYPE, SIZE, DATE_TAKEN,
            DATE_ADDED, DATE_MODIFIED, WIDTH, HEIGHT, BUCKET_DISPLAY_NAME};
    private final Context context;
    private final ContentResolver resolver;
    private final MemoryDb db;

    public MediaLibrary(Context context, MemoryDb db) {
        this.context = context;
        this.db = db;
        resolver = context.getContentResolver();
    }

    public int scan(CancellationSignal cancel, IntConsumer progress) {
        PhotoAccess.Scope scope = PhotoAccess.scope(context);
        Set<String> seen = new HashSet<>();
        List<ContentValues> batch = new ArrayList<>(200);
        if (scope != PhotoAccess.Scope.NONE) {
            for (String volume : MediaStore.getExternalVolumeNames(context)) {
                Uri collection = getContentUri(volume);
                try (Cursor c = resolver.query(collection, COLUMNS, (Bundle) null, cancel)) {
                    if (c == null) throw new IllegalStateException("MediaStore returned no cursor");
                    while (c.moveToNext()) {
                        cancel.throwIfCanceled();
                        String source = ContentUris.withAppendedId(collection, c.getLong(0)).toString();
                        if (!seen.add(source)) continue;
                        long taken = c.getLong(4);
                        ContentValues values = asset(source, "MEDIASTORE", c.getString(1), c.getString(2),
                                c.getLong(3), taken > 0 ? taken : c.getLong(5) * 1000, taken > 0 ? "TAKEN" : "ADDED");
                        values.put("modified_at", c.getLong(6) * 1000);
                        values.put("width", c.getInt(7));
                        values.put("height", c.getInt(8));
                        values.put("bucket_name", c.getString(9));
                        batch.add(values);
                        if (batch.size() == 200) {
                            saveBatch(batch);
                            progress.accept(seen.size());
                        }
                    }
                }
            }
        }
        cancel.throwIfCanceled();
        if (PhotoAccess.scope(context) != scope) {
            hideUnseen(Set.of());
            throw new SecurityException("Photo access changed during scan");
        }
        saveBatch(batch);
        hideUnseen(seen);
        return seen.size();
    }

    private void saveBatch(List<ContentValues> batch) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            for (ContentValues values : batch) {
                String[] key = {values.getAsString("source_uri")};
                if (sql.update("media_asset", values, "source_uri=?", key) == 0) {
                    values.put("created_at", values.getAsLong("updated_at"));
                    sql.insertOrThrow("media_asset", null, values);
                }
            }
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
        batch.clear();
    }

    private void hideUnseen(Set<String> seen) {
        List<String> stale = new ArrayList<>();
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try (Cursor rows = sql.rawQuery("SELECT id,source_uri FROM media_asset WHERE source_kind='MEDIASTORE'"
                + " AND source_access='AVAILABLE'", null)) {
            while (rows.moveToNext()) if (!seen.contains(rows.getString(1))) stale.add(rows.getString(0));
            for (String id : stale) access(id, "UNKNOWN");
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    public int importPicked(List<Uri> uris) {
        List<ContentValues> batch = new ArrayList<>();
        for (Uri uri : uris) {
            try (var descriptor = resolver.openFileDescriptor(uri, "r")) {
                if (descriptor == null) continue;
                String name = "照片";
                try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst() && c.getString(0) != null) name = c.getString(0);
                }
                try {
                    resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException sessionOnly) {
                    // A provider can offer a session grant. Event and draft references use private copies.
                }
                String source = uri.toString();
                long imported = System.currentTimeMillis();
                try (Cursor c = db.getReadableDatabase().rawQuery(
                        "SELECT captured_at,source_kind FROM media_asset WHERE source_uri=?", new String[]{source})) {
                    if (c.moveToFirst()) {
                        if (!"PICKER".equals(c.getString(1))) continue;
                        imported = c.getLong(0);
                    }
                }
                long taken = pickerTaken(resolver, uri);
                batch.add(asset(source, "PICKER", name, resolver.getType(uri), descriptor.getStatSize(),
                        taken == 0 ? imported : taken, taken == 0 ? "ADDED" : "TAKEN"));
            } catch (IOException | SecurityException inaccessible) {
                // No index entry is created without read access.
            }
        }
        int count = batch.size();
        saveBatch(batch);
        return count;
    }

    private static long pickerTaken(ContentResolver resolver, Uri uri) {
        try (var stream = resolver.openInputStream(uri)) {
            if (stream == null) return 0;
            var exif = new android.media.ExifInterface(stream);
            String value = exif.getAttribute(android.media.ExifInterface.TAG_DATETIME_ORIGINAL);
            if (value == null) return 0;
            var format = java.time.format.DateTimeFormatter.ofPattern("yyyy:MM:dd HH:mm:ss", java.util.Locale.ROOT);
            var date = java.time.LocalDateTime.parse(value, format);
            String offset = exif.getAttribute(android.media.ExifInterface.TAG_OFFSET_TIME_ORIGINAL);
            return (offset == null ? date.atZone(ZoneId.systemDefault()).toInstant()
                    : date.toInstant(java.time.ZoneOffset.of(offset))).toEpochMilli();
        } catch (IOException | java.time.DateTimeException unsupportedMetadata) {
            return 0;
        }
    }
    public void checkPickerAccess() {
        List<String> unavailable = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id,source_uri FROM media_asset WHERE source_kind='PICKER'"
                + " AND source_access='AVAILABLE' AND private_path IS NULL", null)) {
            while (c.moveToNext()) {
                try (var descriptor = resolver.openAssetFileDescriptor(Uri.parse(c.getString(1)), "r")) {
                    if (descriptor == null) unavailable.add(c.getString(0));
                } catch (IOException | SecurityException gone) {
                    unavailable.add(c.getString(0));
                }
            }
        }
        for (String id : unavailable) access(id, "UNAVAILABLE");
    }

    public List<Photo> page(String filter, LocalDate date, int offset) {
        List<String> args = new ArrayList<>();
        String where = VISIBLE;
        if ("favorites".equals(filter)) where += " AND a.favorite=1";
        if (DemoMedia.FILTER.equals(filter)) {
            where += " AND a.private_path LIKE ?";
            args.add(DemoMedia.FOLDER + "%");
        }
        if ("unreviewed".equals(filter)) {
            where += " AND a.reviewed=0 AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)";
        }
        if (date != null) {
            ZoneId zone = ZoneId.systemDefault();
            where += " AND a.captured_at>=? AND a.captured_at<?";
            args.add(Long.toString(date.atStartOfDay(zone).toInstant().toEpochMilli()));
            args.add(Long.toString(date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()));
        }
        args.add(Integer.toString(PAGE_SIZE));
        args.add(Integer.toString(offset));
        return read("SELECT a.* FROM media_asset a WHERE " + where
                + " ORDER BY a.captured_at DESC,a.id DESC LIMIT ? OFFSET ?", args.toArray(new String[0]));
    }

    public Photo photo(long id) {
        List<Photo> photos = read("SELECT * FROM media_asset WHERE id=?", id(id));
        return photos.isEmpty() ? null : photos.get(0);
    }

    public List<Photo> read(String query, String... args) {
        List<Photo> photos = new ArrayList<>();
        try (Cursor cursor = db.getReadableDatabase().rawQuery(query, args)) {
            while (cursor.moveToNext()) photos.add(Photo.read(cursor));
        }
        return photos;
    }

    public void favorite(long id, boolean value) {
        setReview(id, value, null);
    }

    public record ReviewState(long id, boolean favorite, boolean reviewed, Long queuedAt) {}

    public ReviewState review(long id, String action) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            Photo photo = photo(id);
            if (photo == null) throw new IllegalArgumentException("照片索引不存在");
            ReviewState state = new ReviewState(id, photo.favorite(), photo.reviewed(), queuedAt(id));
            if ("trash".equals(action)) {
                String reason = cleanupBlock(photo);
                if (reason != null) throw new IllegalArgumentException(reason);
                stage(id, System.currentTimeMillis());
            }
            if (!"skip".equals(action)) setReview(id, photo.favorite() || "favorite".equals(action), true);
            sql.setTransactionSuccessful();
            return state;
        } finally {
            sql.endTransaction();
        }
    }

    public void undo(ReviewState previous) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            setReview(previous.id(), previous.favorite(), previous.reviewed());
            if (previous.queuedAt() == null) unstage(previous.id());
            else stage(previous.id(), previous.queuedAt());
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    private void stage(long id, long time) {
        ContentValues values = new ContentValues();
        values.put("asset_id", id);
        values.put("staged_at", time);
        db.getWritableDatabase().insertWithOnConflict("cleanup_queue", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public List<Photo> queued() {
        return read("SELECT a.* FROM cleanup_queue q JOIN media_asset a ON a.id=q.asset_id ORDER BY q.staged_at DESC");
    }

    public void unstage(long id) {
        db.getWritableDatabase().delete("cleanup_queue", "asset_id=?", new String[]{id(id)});
    }

    public String cleanupBlock(Photo photo) {
        if (photo.favorite()) return "珍藏照片受保护";
        String id = id(photo.id());
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT EXISTS(SELECT 1 FROM event_asset WHERE asset_id=?)"
                + " OR EXISTS(SELECT 1 FROM creation_item WHERE asset_id=?)"
                + " OR EXISTS(SELECT 1 FROM revisit_record WHERE reference_asset_id=? OR new_asset_id=?)",
                new String[]{id, id, id, id})) {
            if (c.moveToFirst() && c.getInt(0) != 0) return "这张照片已用于记忆、草稿或回访";
        }
        if (!"MEDIASTORE".equals(photo.kind())) return "仅系统相册中的照片可移入系统回收站";
        if (!"AVAILABLE".equals(photo.access())) return "照片当前不可访问";
        return null;
    }

    public List<Photo> eligibleTrash(Set<Long> selected) {
        List<Photo> result = new ArrayList<>();
        for (Photo photo : queued()) {
            if (selected.contains(photo.id()) && cleanupBlock(photo) == null
                    && Boolean.FALSE.equals(trashed(Uri.parse(photo.source())))) {
                result.add(photo);
                if (result.size() == 100) break;
            }
        }
        return result;
    }

    public int verifyTrash(long[] ids) {
        int confirmed = 0;
        for (long id : ids) {
            Photo photo = photo(id);
            if (photo == null || !Boolean.TRUE.equals(trashed(Uri.parse(photo.source())))) continue;
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            try {
                access(id(id), "TRASHED");
                unstage(id);
                sql.setTransactionSuccessful();
                confirmed++;
            } finally {
                sql.endTransaction();
            }
        }
        return confirmed;
    }

    private Boolean trashed(Uri uri) {
        Bundle options = new Bundle();
        options.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        try (Cursor c = resolver.query(uri, new String[]{IS_TRASHED}, options, null)) {
            return c != null && c.moveToFirst() ? c.getInt(0) != 0 : null;
        } catch (SecurityException revoked) {
            return null;
        }
    }

    private Long queuedAt(long id) {
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT staged_at FROM cleanup_queue WHERE asset_id=?", new String[]{id(id)})) {
            return c.moveToFirst() ? c.getLong(0) : null;
        }
    }

    private void access(String id, String state) {
        ContentValues values = new ContentValues();
        values.put("source_access", state);
        db.getWritableDatabase().update("media_asset", values, "id=?", new String[]{id});
    }

    private void setReview(long id, boolean favorite, Boolean reviewed) {
        ContentValues values = new ContentValues();
        values.put("favorite", favorite);
        if (reviewed != null) values.put("reviewed", reviewed);
        values.put("updated_at", System.currentTimeMillis());
        db.getWritableDatabase().update("media_asset", values, "id=?", new String[]{id(id)});
    }

    public static ContentValues asset(String source, String kind, String name, String mime,
                                      long size, long time, String timeSource) {
        ContentValues values = new ContentValues();
        values.put("source_uri", source);
        values.put("source_kind", kind);
        values.put("display_name", name == null ? "照片" : name);
        values.put("mime_type", mime == null ? "image/*" : mime);
        values.put("size_bytes", Math.max(0, size));
        values.put("captured_at", time);
        values.put("time_source", timeSource);
        values.put("source_access", "AVAILABLE");
        values.put("updated_at", System.currentTimeMillis());
        return values;
    }

    private static String id(long id) { return Long.toString(id); }
}
