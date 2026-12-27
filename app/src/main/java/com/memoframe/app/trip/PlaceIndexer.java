package com.memoframe.app.trip;

import android.content.ContentValues;
import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.provider.MediaStore;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.memory.MemoryStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 从可访问的相片提取地点，分批记录扫描进度与识别结果。
 * Reads embedded GPS tags after the user starts a location scan. */
public final class PlaceIndexer {
    private record Anchor(Photo photo, double latitude, double longitude) {}
    public record Suggestion(Photo photo, Photo anchor, double latitude, double longitude, long deltaMs, float confidence) {}
    private final Context context;
    private final MemoryDb db;
    private final MemoryStore memories;

    /** 保存数据库入口，查询和写入时复用这个连接管理器。 */
    public PlaceIndexer(Context context, MemoryDb db, MemoryStore memories) {
        this.context = context.getApplicationContext();
        this.db = db;
        this.memories = memories;
    }

    public record Progress(int examined, int total, int found, int unreadable) {}

    /** 用默认参数调用 scan 的完整重载，直接把执行结果传回上层。 */
    public int scan() {
        return scan(new android.os.CancellationSignal(), ignored -> {}, false).found();
    }

    /** 读取含拍摄位置的候选，按进度保存扫描结果，便于暂停后继续。只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     *  Persist checkpoints as each photo finishes, including files without GPS. */
    public synchronized Progress scan(android.os.CancellationSignal cancel,
                                      java.util.function.Consumer<Progress> progress, boolean retry) {
        List<Photo> photos = new ArrayList<>();
        String recent = retry ? "0" : "(g.result<>'UNREADABLE' OR g.checked_at>" + (System.currentTimeMillis()-3600000L) + ")";
        String query = "SELECT a.* FROM media_asset a LEFT JOIN photo_gps_scan g ON g.asset_id=a.id"
                + " WHERE " + MediaLibrary.VISIBLE + " AND a.source_access<>'TRASHED'"
                + " AND NOT EXISTS(SELECT 1 FROM photo_place p WHERE p.asset_id=a.id)"
                + " AND (g.asset_id IS NULL OR g.source_modified_at<>a.modified_at OR g.source_size<>a.size_bytes OR NOT " + recent + ")"
                + " ORDER BY a.captured_at DESC,a.id DESC";
        try (var cursor = db.getReadableDatabase().rawQuery(query, null)) {
            while (cursor.moveToNext()) photos.add(Photo.read(cursor));
        }
        int examined=0, found=0, unreadable=0;
        progress.accept(new Progress(0,photos.size(),0,0));
        for (Photo photo : photos) {
            cancel.throwIfCanceled();
            String result="NONE";
            double[] point=null;
            try (var descriptor=context.getContentResolver().openFileDescriptor(original(photo), "r", cancel)) {
                if(descriptor==null) throw new IOException("No original descriptor");
                var exif=new androidx.exifinterface.media.ExifInterface(descriptor.getFileDescriptor());
                point=exif.getLatLong();
                if(point!=null && Double.isFinite(point[0]) && Double.isFinite(point[1])
                        && Math.abs(point[0])<=90 && Math.abs(point[1])<=180) result="GPS";
            } catch(IOException | RuntimeException error) {
                cancel.throwIfCanceled(); result="UNREADABLE"; unreadable++;
            }
            cancel.throwIfCanceled();
            SQLiteDatabase sql=db.getWritableDatabase();
            sql.beginTransaction();
            try {
                if ("GPS".equals(result)) {
                    ContentValues place=new ContentValues();place.put("asset_id",photo.id());
                    place.put("latitude",point[0]);place.put("longitude",point[1]);
                    place.put("source","EXIF");place.put("updated_at",System.currentTimeMillis());
                    sql.insertWithOnConflict("photo_place",null,place,SQLiteDatabase.CONFLICT_IGNORE);
                    found++;
                }
                ContentValues checkpoint=new ContentValues();checkpoint.put("asset_id",photo.id());
                checkpoint.put("source_modified_at",photo.modified());checkpoint.put("source_size",photo.size());
                checkpoint.put("checked_at",System.currentTimeMillis());checkpoint.put("result",result);
                sql.insertWithOnConflict("photo_gps_scan",null,checkpoint,SQLiteDatabase.CONFLICT_REPLACE);
                sql.setTransactionSuccessful();
            } finally {sql.endTransaction();}
            examined++;
            if(examined==1 || examined%10==0 || examined==photos.size()) progress.accept(new Progress(examined,photos.size(),found,unreadable));
        }
        return new Progress(examined,photos.size(),found,unreadable);
    }

    /** 按时间和相邻定位照片生成待复核建议，由用户决定是否应用。只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     *  Creates review-only guesses from a nearby GPS-tagged photo. Nothing is applied automatically. */
    public int suggestNearby() {
        List<Anchor> anchors = new ArrayList<>();
        String anchorQuery = "SELECT a.*,p.latitude AS place_lat,p.longitude AS place_lon"
                + " FROM photo_place p JOIN media_asset a ON a.id=p.asset_id WHERE "
                + MediaLibrary.VISIBLE + " ORDER BY a.captured_at,a.id";
        try (var c = db.getReadableDatabase().rawQuery(anchorQuery, null)) {
            while (c.moveToNext()) anchors.add(new Anchor(Photo.read(c), c.getDouble(c.getColumnIndexOrThrow("place_lat")),
                    c.getDouble(c.getColumnIndexOrThrow("place_lon"))));
        }
        if (anchors.isEmpty()) return 0;
        Map<String, List<Anchor>> byAlbum = new HashMap<>();
        for (Anchor anchor : anchors) byAlbum.computeIfAbsent(albumKey(anchor.photo()), ignored -> new ArrayList<>()).add(anchor);
        String targetsSql = "SELECT a.* FROM media_asset a WHERE " + MediaLibrary.VISIBLE
                + " AND a.captured_at>0 AND NOT EXISTS(SELECT 1 FROM photo_place p WHERE p.asset_id=a.id)"
                + " AND NOT EXISTS(SELECT 1 FROM photo_place_suggestion s WHERE s.asset_id=a.id)"
                + " ORDER BY a.captured_at,a.id LIMIT 8000";
        List<Photo> targets = new ArrayList<>();
        try (var c = db.getReadableDatabase().rawQuery(targetsSql, null)) {
            while (c.moveToNext()) targets.add(Photo.read(c));
        }
        List<Suggestion> suggestions = new ArrayList<>();
        for (Photo photo : targets) {
            List<Anchor> candidates = byAlbum.getOrDefault(albumKey(photo), anchors);
            if (candidates.isEmpty()) candidates = anchors;
            int at = lowerBound(candidates, photo.taken());
            Anchor before = at > 0 ? candidates.get(at - 1) : null;
            Anchor after = at < candidates.size() ? candidates.get(at) : null;
            long beforeGap = before == null ? Long.MAX_VALUE : Math.abs(photo.taken() - before.photo().taken());
            long afterGap = after == null ? Long.MAX_VALUE : Math.abs(after.photo().taken() - photo.taken());
            long nearestGap = Math.min(beforeGap, afterGap);
            if (nearestGap > 15 * 60_000L) continue;
            Anchor nearest = beforeGap <= afterGap ? before : after;
            double latitude = nearest.latitude(), longitude = nearest.longitude();
            float confidence = nearestGap <= 5 * 60_000L ? .65f : .45f;
            if (before != null && after != null && before != after) {
                long span = after.photo().taken() - before.photo().taken();
                double distance = TripStore.distanceKm(before.latitude(), before.longitude(), after.latitude(), after.longitude());
                if (span > 0 && span <= 30 * 60_000L && beforeGap + afterGap <= 30 * 60_000L && distance <= 10) {
                    double fraction = (double) beforeGap / span;
                    latitude = before.latitude() + (after.latitude() - before.latitude()) * fraction;
                    longitude = before.longitude() + (after.longitude() - before.longitude()) * fraction;
                    nearest = beforeGap <= afterGap ? before : after;
                    confidence = span <= 10 * 60_000L && distance <= 2 ? .92f : .78f;
                }
            }
            suggestions.add(new Suggestion(photo, nearest.photo(), latitude, longitude, nearestGap, confidence));
        }
        if (suggestions.isEmpty()) return 0;
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            int created = 0;
            for (Suggestion suggestion : suggestions) {
                ContentValues row = new ContentValues();
                row.put("asset_id", suggestion.photo().id());
                row.put("latitude", suggestion.latitude());
                row.put("longitude", suggestion.longitude());
                row.put("anchor_asset_id", suggestion.anchor().id());
                row.put("anchor_delta_ms", suggestion.deltaMs());
                row.put("confidence", suggestion.confidence());
                row.put("created_at", System.currentTimeMillis());
                if (sql.insertWithOnConflict("photo_place_suggestion", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1) created++;
            }
            sql.setTransactionSuccessful();
            return created;
        } finally {
            sql.endTransaction();
        }
    }

    /** 统计尚未确认的位置建议。 */
    public int pendingCount() {
        try (var c = db.getReadableDatabase().rawQuery("SELECT count(*) FROM photo_place_suggestion WHERE review_status='PENDING'", null)) {
            return c.moveToFirst() ? c.getInt(0) : 0;
        }
    }

    /** 查询待确认的照片和推断地点，让用户看到建议来源再决定是否写入。 */
    public List<Suggestion> pending() {
        List<Suggestion> result = new ArrayList<>();
        String query = "SELECT a.*,s.latitude AS suggested_lat,s.longitude AS suggested_lon,s.anchor_asset_id,"
                + "s.anchor_delta_ms,s.confidence FROM photo_place_suggestion s"
                + " JOIN media_asset a ON a.id=s.asset_id WHERE s.review_status='PENDING' ORDER BY a.captured_at";
        try (var c = db.getReadableDatabase().rawQuery(query, null)) {
            while (c.moveToNext()) {
                Photo photo = Photo.read(c);
                Photo anchor = storesPhoto(c.getLong(c.getColumnIndexOrThrow("anchor_asset_id")));
                result.add(new Suggestion(photo, anchor, c.getDouble(c.getColumnIndexOrThrow("suggested_lat")),
                        c.getDouble(c.getColumnIndexOrThrow("suggested_lon")),
                        c.getLong(c.getColumnIndexOrThrow("anchor_delta_ms")),
                        c.getFloat(c.getColumnIndexOrThrow("confidence"))));
            }
        }
        return result;
    }

    /**
     * 逐项展示推断的相片位置，用户确认后才应用该建议。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void review(long asset, boolean accept) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            double lat, lon;
            try (var c = sql.rawQuery("SELECT latitude,longitude FROM photo_place_suggestion WHERE asset_id=? AND review_status='PENDING'",
                    new String[]{Long.toString(asset)})) {
                if (!c.moveToFirst()) throw new IllegalArgumentException("这条推算位置已处理");
                lat = c.getDouble(0); lon = c.getDouble(1);
            }
            ContentValues state = new ContentValues();
            state.put("review_status", accept ? "ACCEPTED" : "REJECTED");
            state.put("reviewed_at", System.currentTimeMillis());
            sql.update("photo_place_suggestion", state, "asset_id=?", new String[]{Long.toString(asset)});
            if (accept) {
                ContentValues place = new ContentValues();
                place.put("asset_id", asset);
                place.put("latitude", lat);
                place.put("longitude", lon);
                place.put("label", "邻近照片推算（已确认）");
                place.put("source", "USER");
                place.put("updated_at", System.currentTimeMillis());
                sql.insertWithOnConflict("photo_place", null, place, SQLiteDatabase.CONFLICT_IGNORE);
                sql.execSQL("UPDATE trip_photo SET latitude=?,longitude=?,place_label='邻近照片推算（已确认）' WHERE asset_id=?",
                        new Object[]{lat, lon, asset});
            }
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    /** 判断该来源是否应保留照片位置记录。 */
    private Photo storesPhoto(long id) {
        try (var c = db.getReadableDatabase().rawQuery("SELECT * FROM media_asset WHERE id=?", new String[]{Long.toString(id)})) {
            return c.moveToFirst() ? Photo.read(c) : null;
        }
    }

    /** 将候选按时间二分定位到第一个达到目标的位置，供附近照片推断继续查找。 */
    private static int lowerBound(List<Anchor> anchors, long taken) {
        int low = 0, high = anchors.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (anchors.get(middle).photo().taken() < taken) low = middle + 1;
            else high = middle;
        }
        return low;
    }

    /** 从媒体来源取得相册分组键。 */
    private static String albumKey(Photo photo) { return photo.bucket() == null ? "" : photo.bucket(); }

    /** 取得原始照片的读取地址。请求原始媒体地址是为了读取未经系统脱敏的 EXIF，前提是设备已授权。 */
    private Uri original(Photo photo) {
        return "MEDIASTORE".equals(photo.kind())
                ? MediaStore.setRequireOriginal(Uri.parse(photo.source())) : photo.uri(context.getFilesDir());
    }
}
