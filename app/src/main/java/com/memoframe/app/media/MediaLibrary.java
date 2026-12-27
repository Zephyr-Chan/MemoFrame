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

/** 通过系统媒体库查询设备照片，处理拍摄时间与访问范围。 */
public final class MediaLibrary {
    public static final int PAGE_SIZE = 60;
    public static final String VISIBLE = "((a.private_path IS NOT NULL OR a.source_access='AVAILABLE')"
            +" AND NOT EXISTS(SELECT 1 FROM album_exclusion excluded WHERE excluded.album_key=a.album_key))";
    private static final String[] COLUMNS = {_ID, DISPLAY_NAME, MIME_TYPE, SIZE, DATE_TAKEN,
            DATE_ADDED, DATE_MODIFIED, WIDTH, HEIGHT, BUCKET_DISPLAY_NAME,RELATIVE_PATH,BUCKET_ID};
    private final Context context;
    private final ContentResolver resolver;
    private final MemoryDb db;

    /** 保存数据库入口，查询和写入时复用这个连接管理器。 */
    public MediaLibrary(Context context, MemoryDb db) {
        this.context = context;
        this.db = db;
        resolver = context.getContentResolver();
    }

    static final String NOT_QUEUED = VISIBLE
            + " AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)";
    static final String ACTIVE = NOT_QUEUED + " AND a.source_access<>'TRASHED'";

    /** 组合回顾候选使用的基础表和过滤条件，使不同抽片入口遵守一致的相册范围。
     *  Common review and reminder criteria. The caller applies its own date window. */
    public String reviewSource() {
        String where = ACTIVE;
        if (PhotoAccess.scope(context) == PhotoAccess.Scope.NONE) {
            where += " AND (a.private_path IS NOT NULL OR a.source_kind='PICKER')";
        }
        return " FROM media_asset a WHERE " + where
                + " AND NOT EXISTS(SELECT 1 FROM event_asset ea JOIN memory_event e ON ea.event_id=e.id"
                + " WHERE ea.asset_id=a.id AND e.hidden=1)";
    }

    /** 读取手账日期范围内可用的照片。 */
    public List<Photo> journalPhotos() {
        return read("SELECT a.* FROM media_asset a WHERE " + NOT_QUEUED + " ORDER BY a.captured_at DESC,a.id DESC");
    }

    /** 选择创作入口可以使用的封面。 */
    public List<Photo> creationCovers() {
        return read("SELECT a.* FROM media_asset a WHERE " + NOT_QUEUED + " ORDER BY a.favorite DESC,a.captured_at DESC LIMIT 2");
    }

    /** 筛出可以参与画面分析的照片。 */
    public List<Photo> adviceCandidates() {
        return read("SELECT a.* FROM media_asset a WHERE " + ACTIVE + " ORDER BY a.captured_at DESC,a.id DESC LIMIT 36");
    }

    /** 从授权范围和排除规则确定本轮可以扫描的照片，按批次保存索引并报告进度。核对旧条目时要区分部分授权和完整相册，防止把暂时看不到当成原片已经消失。 */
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

    /**
     * 在同一批次里记录已扫描照片，减少逐张提交的开销。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /**
     * 根据本轮扫描见过的标识更新索引可见性，保留其他表中的引用。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /** 读取用户在系统选择器中授权的项目，记录来源和拍摄时间。涉及的数据表为 media_asset，以占位参数限制查询范围。 */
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

    /** 从选择器返回的内容地址读取原始拍摄信息，缺失时按可用的日期字段回退。 */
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
    /** 重新确认系统选择器给出的媒体地址是否仍可读取。涉及的数据表为 media_asset。 */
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

    /** 用默认参数调用 page 的完整重载，直接把执行结果传回上层。 */
    public List<Photo> page(String filter, LocalDate date, int offset) {
        return page(filter, date, "", offset, PAGE_SIZE);
    }

    /** 用默认参数调用 page 的完整重载，直接把执行结果传回上层。 */
    public List<Photo> page(String filter, LocalDate date, String query, int offset, int limit) {
        return page(filter, date, query, offset, limit, false);
    }

    /** 按当前筛选条件和查询位置读取一页照片，为图库滚动追加提供数据。 */
    public List<Photo> page(String filter, LocalDate date, String query, int offset, int limit, boolean pendingOnly) {
        List<String> args = new ArrayList<>();
        String where = VISIBLE + filters(filter, date, query, pendingOnly, args);
        args.add(Integer.toString(limit));
        args.add(Integer.toString(offset));
        return read("SELECT a.* FROM media_asset a WHERE " + where
                + " ORDER BY a.captured_at DESC,a.id DESC LIMIT ? OFFSET ?", args.toArray(new String[0]));
    }

    /** 从当前入口选择对应的 SQL 条件，组合相册和日期参数，查询结果供当前图库复用。
     *  Additional bound conditions shared by the gallery and the randomized viewer. */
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

    /** 生成用于识别截屏来源的 SQL 条件。 */
    private static String screenshotCondition() {
        String source = "lower(coalesce(a.bucket_name,'')||'/'||a.display_name)";
        return "(" + source + " LIKE '%screenshot%' OR " + source + " LIKE '%截屏%' OR "
                + source + " LIKE '%截图%')";
    }

    /** 按当前图库排序取回照片标识。涉及的数据表为 media_asset。
     *  Freeze just the matching IDs so changing a favorite cannot shift adjacent pages mid-swipe. */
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

    /** 取得指定位置的照片。 */
    public Photo photo(long id) {
        List<Photo> photos = read("SELECT * FROM media_asset WHERE id=?", id(id));
        return photos.isEmpty() ? null : photos.get(0);
    }

    public record Album(String name, int count, long bytes) {}

    /** 读取可选相册。 */
    public List<String> albums() {
        List<String> result = new ArrayList<>();
        for (Album album : albumSummary()) result.add(album.name());
        return result;
    }

    /**
     * 按设备提供的相册身份组织可见照片统计，向筛选页提供各组的数量和代表图。
     * 涉及的数据表为 media_asset、cleanup_queue。
     */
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

    /** 比对相册的名称、相对目录与分组标识，判断当前媒体是否落入选定范围。 */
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

    /** 从当前类型和日期范围构造查询条件，参数与占位符保持相同顺序，供数量查询与照片列表复用。 */
    public List<Photo> selection(long[] ids) {
        List<Photo> result = new ArrayList<>(ids.length);
        for (long id : ids) {
            Photo photo = photo(id);
            if (photo == null || !photo.available()) throw new IllegalArgumentException("部分照片已不可访问，请重新选取");
            result.add(photo);
        }
        return result;
    }

    /**
     * 在一个事务内按标识逐项改变收藏值，让多选收藏操作整体生效。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /** 读取持久化记录的各个字段，将它们还原为本机数据对象。 */
    public List<Photo> read(String query, String... args) {
        List<Photo> photos = new ArrayList<>();
        try (Cursor cursor = db.getReadableDatabase().rawQuery(query, args)) {
            while (cursor.moveToNext()) photos.add(Photo.read(cursor));
        }
        return photos;
    }

    /** 把收藏值传给共用的整理更新入口，其余复核字段保持原状。 */
    public void favorite(long id, boolean value) {
        setReview(id, value, null);
    }

    public record ReviewState(long id, boolean favorite, boolean reviewed, Long queuedAt) {}

    /**
     * 逐项展示推断的相片位置，用户确认后才应用该建议。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /**
     * 从最近一次可撤销记录中恢复条目，同步画面和本轮计数。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /** 给目标照片写入待清理标记与时间，原片留给用户在清理页复核。 */
    private void stage(long id, long time) {
        ContentValues values = new ContentValues();
        values.put("asset_id", id);
        values.put("staged_at", time);
        db.getWritableDatabase().insertWithOnConflict("cleanup_queue", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /**
     * 根据回顾中用户确认的决定更新待整理队列，供最终清理动作核对。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /** 读取仍待确认的媒体记录。 */
    public List<Photo> queued() {
        return read("SELECT a.* FROM cleanup_queue q JOIN media_asset a ON a.id=q.asset_id ORDER BY q.staged_at DESC");
    }

    /** 从待清理记录撤下指定照片，使它重新出现在可用列表中。 */
    public void unstage(long id) {
        db.getWritableDatabase().delete("cleanup_queue", "asset_id=?", new String[]{id(id)});
    }

    /**
     * 查询阻止清理的引用或访问条件，返回页面可显示的原因。
     * 涉及的数据表为 event_asset、creation_item、revisit_record，以占位参数限制查询范围。
     */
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

    /** 从候选项中筛出当前仍可清理的照片。 */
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

    /**
     * 发起系统删除确认前重新检查这批照片的可访问性与业务引用，避免按旧勾选状态直接操作。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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

    /** 把系统确认移除的项目同步回本机索引。相册授权可能在两次访问之间被收回，因此读取时仍要处理权限异常。 */
    private Boolean trashed(Uri uri) {
        Bundle options = new Bundle();
        options.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        try (Cursor c = resolver.query(uri, new String[]{IS_TRASHED}, options, null)) {
            return c != null && c.moveToFirst() ? c.getInt(0) != 0 : null;
        } catch (SecurityException revoked) {
            return null;
        }
    }

    /** 查询项目加入整理队列的时间。 */
    private Long queuedAt(long id) {
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT staged_at FROM cleanup_queue WHERE asset_id=?", new String[]{id(id)})) {
            return c.moveToFirst() ? c.getLong(0) : null;
        }
    }

    /** 读取媒体当前的访问状态。 */
    private void access(String id, String state) {
        ContentValues values = new ContentValues();
        values.put("source_access", state);
        db.getWritableDatabase().update("media_asset", values, "id=?", new String[]{id});
    }

    /** 仅写入调用方这次指定的整理字段，其他状态沿用原记录。文本与修改时间使用同一次写入，避免二者显示不同步。 */
    private void setReview(long id, boolean favorite, Boolean reviewed) {
        ContentValues values = new ContentValues();
        values.put("favorite", favorite);
        if (reviewed != null) values.put("reviewed", reviewed);
        values.put("updated_at", System.currentTimeMillis());
        db.getWritableDatabase().update("media_asset", values, "id=?", new String[]{id(id)});
    }

    /** 按照片标识查出媒体记录，还原系统地址或已有本地副本，供封面与详情加载。 */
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

    /** 把一条记录的数值编号转换为 SQL 占位符需要的字符串参数。 */
    private static String id(long id) { return Long.toString(id); }
}
