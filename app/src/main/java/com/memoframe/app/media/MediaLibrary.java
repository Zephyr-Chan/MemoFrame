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
    public static final String VISIBLE = "((a.private_path IS NOT NULL OR a.source_access='AVAILABLE')"
            +" AND NOT EXISTS(SELECT 1 FROM album_exclusion excluded WHERE excluded.album_key=a.album_key))";
    private static final String[] COLUMNS = {_ID, DISPLAY_NAME, MIME_TYPE, SIZE, DATE_TAKEN,
            DATE_ADDED, DATE_MODIFIED, WIDTH, HEIGHT, BUCKET_DISPLAY_NAME,RELATIVE_PATH,BUCKET_ID};
    private final Context context;
    private final ContentResolver resolver;
    private final MemoryDb db;

    public MediaLibrary(Context context, MemoryDb db) {
        this.context = context;
        this.db = db;
        resolver = context.getContentResolver();
    }

    static final String NOT_QUEUED = VISIBLE
            + " AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)";
    static final String ACTIVE = NOT_QUEUED + " AND a.source_access<>'TRASHED'";

    /** Common review and reminder criteria. The caller applies its own date window. */
    public String reviewSource() {
        String where = ACTIVE;
        if (PhotoAccess.scope(context) == PhotoAccess.Scope.NONE) {
            where += " AND (a.private_path IS NOT NULL OR a.source_kind='PICKER')";
        }
        return " FROM media_asset a WHERE " + where
                + " AND NOT EXISTS(SELECT 1 FROM event_asset ea JOIN memory_event e ON ea.event_id=e.id"
                + " WHERE ea.asset_id=a.id AND e.hidden=1)";
    }

    public List<Photo> journalPhotos() {
        return read("SELECT a.* FROM media_asset a WHERE " + NOT_QUEUED + " ORDER BY a.captured_at DESC,a.id DESC");
    }

    public List<Photo> creationCovers() {
        return read("SELECT a.* FROM media_asset a WHERE " + NOT_QUEUED + " ORDER BY a.favorite DESC,a.captured_at DESC LIMIT 2");
    }

    public List<Photo> adviceCandidates() {
        return read("SELECT a.* FROM media_asset a WHERE " + ACTIVE + " ORDER BY a.captured_at DESC,a.id DESC LIMIT 36");
    }

    public int scan(CancellationSignal cancel, IntConsumer progress) {
        PhotoAccess.Scope scope = PhotoAccess.scope(context);
        Set<String> seen = new HashSet<>();
        List<ContentValues> batch = new ArrayList<>(200);
        Set<String> excluded=new AlbumRules(context,db).excluded();
        if (scope != PhotoAccess.Scope.NONE) {
            for (String volume : MediaStore.getExternalVolumeNames(context)) {
                Uri collection = getContentUri(volume);
                try (Cursor c = resolver.query(collection, COLUMNS, (Bundle) null, cancel)) {
                    if (c == null) throw new IllegalStateException("MediaStore returned no cursor");
                    while (c.moveToNext()) {
                        cancel.throwIfCanceled();
                        String albumKey=AlbumRules.key(volume,c.getString(10),c.getString(11));
                        if(excluded.contains(albumKey))continue;
                        String source = ContentUris.withAppendedId(collection, c.getLong(0)).toString();
                        if (!seen.add(source)) continue;
                        long taken = c.getLong(4);
                        ContentValues values = asset(source, "MEDIASTORE", c.getString(1), c.getString(2),
                                c.getLong(3), taken > 0 ? taken : c.getLong(5) * 1000, taken > 0 ? "TAKEN" : "ADDED");
                        values.put("modified_at", c.getLong(6) * 1000);
                        values.put("width", c.getInt(7));
                        values.put("height", c.getInt(8));
                        values.put("bucket_name", c.getString(9));
                        values.put("album_key",albumKey);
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
        return page(filter, date, "", offset, PAGE_SIZE);
    }

    public List<Photo> page(String filter, LocalDate date, String query, int offset, int limit) {
        return page(filter, date, query, offset, limit, false);
    }

    public List<Photo> page(String filter, LocalDate date, String query, int offset, int limit, boolean pendingOnly) {
        List<String> args = new ArrayList<>();
        String where = VISIBLE + filters(filter, date, query, pendingOnly, args);
        args.add(Integer.toString(limit));
        args.add(Integer.toString(offset));
        return read("SELECT a.* FROM media_asset a WHERE " + where
                + " ORDER BY a.captured_at DESC,a.id DESC LIMIT ? OFFSET ?", args.toArray(new String[0]));
    }

    /** Additional bound conditions shared by the gallery and the randomized viewer. */
    public static String filters(String filter, LocalDate date, String query, boolean pendingOnly, List<String> args) {
        String where = "";
        if ("favorites".equals(filter)) where += " AND a.favorite=1";
        if (DemoMedia.FILTER.equals(filter)) {
            where += " AND a.private_path LIKE ?";
            args.add(DemoMedia.FOLDER + "%");
        }
        if ("screenshots".equals(filter)) {
            where += " AND " + screenshotCondition();
        } else if (filter != null && (filter.startsWith("album:in:") || filter.startsWith("album:out:"))) {
            boolean exclude = filter.startsWith("album:out:");
            String payload = filter.substring(exclude ? "album:out:".length() : "album:in:".length());
            List<String> albums = new ArrayList<>();
            boolean screenshots = false;
            try {
                org.json.JSONArray values = new org.json.JSONArray(payload);
                for (int i = 0; i < values.length(); i++) {
                    String value = values.optString(i, "");
                    if ("@screenshots".equals(value)) screenshots = true;
                    else if (!value.isBlank()) albums.add(value);
                }
            } catch (org.json.JSONException ignored) { }
            List<String> terms = new ArrayList<>();
            if (!albums.isEmpty()) {
                StringBuilder placeholders = new StringBuilder();
                for (int i = 0; i < albums.size(); i++) {
                    if (i > 0) placeholders.append(',');
                    placeholders.append('?');
                }
                terms.add("coalesce(nullif(trim(a.bucket_name),''),'未分类') "
                        + (exclude ? "NOT IN (" : "IN (") + placeholders + ")");
            }
            if (screenshots) terms.add(exclude ? "NOT " + screenshotCondition() : screenshotCondition());
            if (terms.isEmpty()) where += exclude ? "" : " AND 0";
            else {
                where += " AND " + (exclude ? "(" + String.join(" AND ", terms) + ")"
                        : "(" + String.join(" OR ", terms) + ")");
                args.addAll(albums);
            }
        } else if (filter != null && filter.startsWith("album:not:")) {
            where += " AND coalesce(nullif(trim(a.bucket_name),''),'未分类')<>?";
            args.add(filter.substring("album:not:".length()));
        } else if (filter != null && filter.startsWith("album:")) {
            where += " AND coalesce(nullif(trim(a.bucket_name),''),'未分类')=?";
            args.add(filter.substring("album:".length()));
        }
        if (pendingOnly || "unreviewed".equals(filter)) {
            where += " AND a.reviewed=0 AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)";
        }
        if (date != null) {
            ZoneId zone = ZoneId.systemDefault();
            where += " AND a.captured_at>=? AND a.captured_at<?";
            args.add(Long.toString(date.atStartOfDay(zone).toInstant().toEpochMilli()));
            args.add(Long.toString(date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()));
        }
        // Substring matching keeps %, _ and backslashes literal. EXISTS avoids duplicate
        // thumbnails when the same photo belongs to several matching events.
        String term = query == null ? "" : query.trim();
        if (!term.isEmpty()) {
            where += " AND (instr(lower(a.display_name),lower(?))>0 OR instr(lower(a.bucket_name),lower(?))>0"
                    + " OR EXISTS(SELECT 1 FROM event_asset ea JOIN memory_event e ON e.id=ea.event_id"
                    + " WHERE ea.asset_id=a.id AND (instr(lower(e.title),lower(?))>0"
                    + " OR instr(lower(e.tags),lower(?))>0 OR instr(lower(e.description),lower(?))>0))"
                    + " OR EXISTS(SELECT 1 FROM photo_place p WHERE p.asset_id=a.id AND instr(lower(p.label),lower(?))>0)"
                    + " OR instr(strftime('%Y-%m-%d',a.captured_at/1000,'unixepoch','localtime'),?)>0"
                    + " OR instr(strftime('%Y',a.captured_at/1000,'unixepoch','localtime')||'年'||"
                    + " cast(strftime('%m',a.captured_at/1000,'unixepoch','localtime') AS INTEGER)||'月'||"
                    + " cast(strftime('%d',a.captured_at/1000,'unixepoch','localtime') AS INTEGER)||'日',?)>0)";
            args.addAll(List.of(term, term, term, term, term, term, term, term));
            String season = switch (term) {
                case "春", "春天", "春季" -> "IN (3,4,5)";
                case "夏", "夏天", "夏季" -> "IN (6,7,8)";
                case "秋", "秋天", "秋季" -> "IN (9,10,11)";
                case "冬", "冬天", "冬季" -> "IN (12,1,2)";
                default -> "";
            };
            if (!season.isEmpty()) {
                // Season matches are added to the text conditions above.
                int end = where.length() - 1;
                where = where.substring(0, end) + " OR cast(strftime('%m',a.captured_at/1000,'unixepoch','localtime') AS INTEGER) "
                        + season + ")";
            }
        }
        return where;
    }

    private static String screenshotCondition() {
        String source = "lower(coalesce(a.bucket_name,'')||'/'||a.display_name)";
        return "(" + source + " LIKE '%screenshot%' OR " + source + " LIKE '%截屏%' OR "
                + source + " LIKE '%截图%')";
    }

    /** Freeze just the matching IDs so changing a favorite cannot shift adjacent pages mid-swipe. */
    public long[] galleryIds(String filter, LocalDate date, String query) {
        List<String> args = new ArrayList<>();
        String where = VISIBLE + filters(filter, date, query == null ? "" : query, false, args);
        String sql = "SELECT a.id FROM media_asset a WHERE " + where + " ORDER BY a.captured_at DESC,a.id DESC";
        try (Cursor cursor = db.getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            long[] order = new long[cursor.getCount()];
            while (cursor.moveToNext()) order[cursor.getPosition()] = cursor.getLong(0);
            return order;
        }
    }

    public Photo photo(long id) {
        List<Photo> photos = read("SELECT * FROM media_asset WHERE id=?", id(id));
        return photos.isEmpty() ? null : photos.get(0);
    }

    public record Album(String name, int count, long bytes) {}

    public List<String> albums() {
        List<String> result = new ArrayList<>();
        for (Album album : albumSummary()) result.add(album.name());
        return result;
    }

    public List<Album> albumSummary() {
        List<Album> result = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT coalesce(nullif(trim(a.bucket_name),''),'未分类'),"
                + "count(*),coalesce(sum(a.size_bytes),0) FROM media_asset a WHERE " + VISIBLE
                + " AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)"
                + " GROUP BY 1 ORDER BY 1 COLLATE NOCASE", null)) {
            while (c.moveToNext()) result.add(new Album(c.getString(0), c.getInt(1), c.getLong(2)));
        }
        return result;
    }

    public List<Photo> inAlbumRange(String album, long startAt, long endAt) {
        if (endAt < startAt) throw new IllegalArgumentException("日期范围不正确");
        String where = VISIBLE + " AND a.captured_at>=? AND a.captured_at<=?"
                + " AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)";
        List<Photo> result;
        if (album == null || album.isEmpty() || "全部相册".equals(album)) {
            result = read("SELECT a.* FROM media_asset a WHERE " + where
                    + " ORDER BY a.captured_at,a.id LIMIT 5000", Long.toString(startAt), Long.toString(endAt));
        } else if ("未分类".equals(album)) {
            result = read("SELECT a.* FROM media_asset a WHERE " + where
                    + " AND (a.bucket_name IS NULL OR trim(a.bucket_name)='')"
                    + " ORDER BY a.captured_at,a.id LIMIT 5000", Long.toString(startAt), Long.toString(endAt));
        } else {
            result = read("SELECT a.* FROM media_asset a WHERE " + where + " AND a.bucket_name=?"
                    + " ORDER BY a.captured_at,a.id LIMIT 5000", Long.toString(startAt), Long.toString(endAt), album);
        }
        return result;
    }

    public List<Photo> selection(long[] ids) {
        List<Photo> result = new ArrayList<>(ids.length);
        for (long id : ids) {
            Photo photo = photo(id);
            if (photo == null || !photo.available()) throw new IllegalArgumentException("部分照片已不可访问，请重新选取");
            result.add(photo);
        }
        return result;
    }

    public void favoriteAll(long[] ids, boolean value) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            for (long id : ids) favorite(id, value);
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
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
            if (!"skip".equals(action)) com.memoframe.app.revisit.ActivityHistory.record(sql,"PHOTO",id);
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

    public void stageReviewed(long[] ids) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            for (long id : ids) review(id, "trash");
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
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
