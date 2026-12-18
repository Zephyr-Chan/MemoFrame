package com.memoframe.app.trip;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.Photo;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class TripStore {
    public record Card(long id, String title, long startAt, long endAt, String journal,
                       int photoCount, int pointCount, Photo cover) {}
    public record Preview(List<Photo> photos, String place) {}
    private record Located(Photo photo, double latitude, double longitude, String label) {}

    private final MemoryDb db;
    private final AssetStore assets;

    public TripStore(MemoryDb db, AssetStore assets) {
        this.db = db;
        this.assets = assets;
    }

    public long create(String title, long startAt, long endAt) {
        String name = clean(title);
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80 || endAt < startAt) {
            throw new IllegalArgumentException("请输入行程名称并检查日期");
        }
        ContentValues values = new ContentValues();
        values.put("title", name);
        values.put("start_at", startAt);
        values.put("end_at", endAt);
        values.put("created_at", System.currentTimeMillis());
        values.put("updated_at", System.currentTimeMillis());
        return db.getWritableDatabase().insertOrThrow("trip", null, values);
    }

    public void journal(long trip, String text) {
        String value = text == null ? "" : text.trim();
        if (value.codePointCount(0, value.length()) > 5000) throw new IllegalArgumentException("游记最多 5000 字");
        ContentValues values = new ContentValues();
        values.put("journal", value);
        values.put("updated_at", System.currentTimeMillis());
        if (db.getWritableDatabase().update("trip", values, "id=?", id(trip)) == 0) {
            throw new IllegalArgumentException("行程已不存在");
        }
    }

    public void rename(long trip, String title) {
        String name = clean(title);
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80) throw new IllegalArgumentException("行程名称须包含 1–80 个字符");
        ContentValues values = new ContentValues();
        values.put("title", name);
        values.put("updated_at", System.currentTimeMillis());
        if (db.getWritableDatabase().update("trip", values, "id=?", id(trip)) == 0) {
            throw new IllegalArgumentException("行程已不存在");
        }
    }

    public void addPhotos(long trip, List<Photo> photos) throws IOException {
        if (photos.isEmpty()) return;
        try (AssetStore.Prepared copies = assets.prepare(photos)) {
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            try {
                copies.bind(sql);
                long order = nextOrder(sql, trip);
                long first = Long.MAX_VALUE, last = 0;
                for (Photo photo : photos) {
                    Double lat = null, lon = null;
                    String label = "";
                    try (Cursor place = sql.rawQuery("SELECT latitude,longitude,label FROM photo_place WHERE asset_id=?",
                            id(photo.id()))) {
                        if (place.moveToFirst()) {
                            lat = place.getDouble(0);
                            lon = place.getDouble(1);
                            label = place.getString(2);
                        }
                    }
                    ContentValues link = new ContentValues();
                    link.put("trip_id", trip);
                    link.put("asset_id", photo.id());
                    link.put("sort_order", order++);
                    if (lat != null) { link.put("latitude", lat); link.put("longitude", lon); }
                    link.put("place_label", label);
                    try {
                        sql.insertOrThrow("trip_photo", null, link);
                    } catch (android.database.sqlite.SQLiteConstraintException alreadyLinked) {
                        throw new IllegalArgumentException("这张照片已经加入其他行程");
                    }
                    first = Math.min(first, photo.taken());
                    last = Math.max(last, photo.taken());
                }
                sql.execSQL("UPDATE trip SET start_at=min(start_at,?),end_at=max(end_at,?),updated_at=? WHERE id=?",
                        new Object[]{first, last, System.currentTimeMillis(), trip});
                sql.setTransactionSuccessful();
                copies.committed();
            } finally {
                sql.endTransaction();
            }
        }
    }

    public List<Card> cards() {
        String query = "SELECT t.id AS trip_id,t.title,t.start_at,t.end_at,t.journal,"
                + "(SELECT count(*) FROM trip_photo p WHERE p.trip_id=t.id),"
                + "(SELECT count(*) FROM trip_track_point q WHERE q.trip_id=t.id),a.*"
                + " FROM trip t LEFT JOIN trip_photo p ON p.trip_id=t.id AND p.sort_order=0"
                + " LEFT JOIN media_asset a ON a.id=p.asset_id ORDER BY t.start_at DESC,t.id DESC";
        List<Card> result = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery(query, null)) {
            while (c.moveToNext()) {
                int coverColumn = c.getColumnIndex("source_uri");
                Photo cover = coverColumn < 0 || c.isNull(coverColumn) ? null : Photo.read(c);
                result.add(new Card(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4),
                        c.getInt(5), c.getInt(6), cover));
            }
        }
        return result;
    }

    public Card get(long trip) {
        for (Card card : cards()) if (card.id() == trip) return card;
        throw new IllegalArgumentException("行程已不存在");
    }

    public Map<Long, Preview> previews() {
        Map<Long, List<Photo>> photos = new HashMap<>();
        Map<Long, String> places = new HashMap<>();
        String sql = "SELECT a.*,ranked.trip_id AS preview_trip,ranked.place_label FROM ("
                + "SELECT p.trip_id,p.asset_id,p.place_label,row_number() OVER (PARTITION BY p.trip_id ORDER BY p.sort_order,p.asset_id) AS position"
                + " FROM trip_photo p JOIN media_asset a ON a.id=p.asset_id WHERE " + com.memoframe.app.media.MediaLibrary.VISIBLE
                + ") ranked JOIN media_asset a ON a.id=ranked.asset_id WHERE ranked.position<=3"
                + " ORDER BY ranked.trip_id,ranked.position";
        try (Cursor c = db.getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) {
                long trip = c.getLong(c.getColumnIndexOrThrow("preview_trip"));
                photos.computeIfAbsent(trip, ignored -> new ArrayList<>()).add(Photo.read(c));
                String place = c.getString(c.getColumnIndexOrThrow("place_label"));
                if (place != null && !place.isBlank()) places.putIfAbsent(trip, place);
            }
        }
        Map<Long, Preview> result = new HashMap<>();
        photos.forEach((trip, list) -> result.put(trip, new Preview(List.copyOf(list), places.getOrDefault(trip, ""))));
        return result;
    }

    public List<Photo> photos(long trip) {
        List<Photo> photos = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT a.* FROM trip_photo p JOIN media_asset a ON a.id=p.asset_id"
                + " WHERE p.trip_id=? ORDER BY p.sort_order,a.captured_at,a.id", id(trip))) {
            while (c.moveToNext()) photos.add(Photo.read(c));
        }
        return photos;
    }

    public List<Photo> unassignedPhotos() {
        List<Photo> photos = new ArrayList<>();
        String sql = "SELECT a.* FROM media_asset a WHERE " + com.memoframe.app.media.MediaLibrary.VISIBLE
                + " AND NOT EXISTS(SELECT 1 FROM trip_photo p WHERE p.asset_id=a.id)"
                + " ORDER BY a.captured_at DESC,a.id DESC";
        try (Cursor c = db.getReadableDatabase().rawQuery(sql, null)) {
            while (c.moveToNext()) photos.add(Photo.read(c));
        }
        return photos;
    }

    public void refreshPlaces(long trip) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.execSQL("UPDATE trip_photo SET latitude=(SELECT latitude FROM photo_place WHERE asset_id=trip_photo.asset_id),"
                + "longitude=(SELECT longitude FROM photo_place WHERE asset_id=trip_photo.asset_id),"
                + "place_label=coalesce((SELECT label FROM photo_place WHERE asset_id=trip_photo.asset_id),place_label)"
                + " WHERE trip_id=? AND EXISTS(SELECT 1 FROM photo_place WHERE asset_id=trip_photo.asset_id)", id(trip));
    }

    public List<TripPoint> points(long trip) {
        List<TripPoint> points = new ArrayList<>();
        String sql = "SELECT latitude,longitude,recorded_at,asset_id,place_label FROM ("
                + "SELECT p.latitude,p.longitude,a.captured_at AS recorded_at,a.id AS asset_id,p.place_label"
                + " FROM trip_photo p JOIN media_asset a ON a.id=p.asset_id WHERE p.trip_id=? AND p.latitude IS NOT NULL"
                + " UNION ALL SELECT latitude,longitude,recorded_at,0,'路线记录' FROM trip_track_point WHERE trip_id=?)"
                + " ORDER BY recorded_at,asset_id";
        try (Cursor c = db.getReadableDatabase().rawQuery(sql,
                new String[]{Long.toString(trip), Long.toString(trip)})) {
            while (c.moveToNext()) points.add(new TripPoint(c.getDouble(0), c.getDouble(1), c.getLong(2), c.getLong(3), c.getString(4)));
        }
        return points;
    }

    public long recordPoint(long trip, double latitude, double longitude, float accuracy, long at) {
        ContentValues point = new ContentValues();
        point.put("trip_id", trip);
        point.put("latitude", latitude);
        point.put("longitude", longitude);
        point.put("accuracy", Math.max(0, accuracy));
        point.put("recorded_at", at);
        return db.getWritableDatabase().insertWithOnConflict("trip_track_point", null, point, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public int createAutomatic() {
        SQLiteDatabase sql = db.getWritableDatabase();
        for (Card card : cards()) refreshPlaces(card.id());
        List<Located> available = new ArrayList<>();
        String query = "SELECT a.*,p.latitude AS place_lat,p.longitude AS place_lon,p.label AS place_label"
                + " FROM photo_place p JOIN media_asset a ON a.id=p.asset_id WHERE "
                + com.memoframe.app.media.MediaLibrary.VISIBLE
                + " AND NOT EXISTS(SELECT 1 FROM trip_photo t WHERE t.asset_id=a.id)"
                + " ORDER BY a.captured_at,a.id";
        try (Cursor c = sql.rawQuery(query, null)) {
            while (c.moveToNext()) available.add(new Located(Photo.read(c), c.getDouble(c.getColumnIndexOrThrow("place_lat")),
                    c.getDouble(c.getColumnIndexOrThrow("place_lon")), c.getString(c.getColumnIndexOrThrow("place_label"))));
        }
        if (available.size() < 2) return 0;
        List<List<Located>> groups = new ArrayList<>();
        List<Located> group = new ArrayList<>();
        for (Located item : available) {
            if (!group.isEmpty()) {
                Located previous = group.get(group.size() - 1);
                long elapsed = item.photo().taken() - previous.photo().taken();
                if (elapsed > 36L * 60 * 60 * 1000 || distanceKm(previous.latitude(), previous.longitude(), item.latitude(), item.longitude()) > 150) {
                    if (group.size() > 1) groups.add(group);
                    group = new ArrayList<>();
                }
            }
            group.add(item);
        }
        if (group.size() > 1) groups.add(group);

        int made = 0;
        sql.beginTransaction();
        try {
            for (List<Located> trip : groups) {
                String key = trip.stream().map(v -> Long.toString(v.photo().id())).sorted().reduce((a, b) -> a + "," + b).orElse("");
                long start = trip.stream().mapToLong(v -> v.photo().taken()).min().orElse(0);
                long end = trip.stream().mapToLong(v -> v.photo().taken()).max().orElse(start);
                ContentValues header = new ContentValues();
                header.put("title", titleFor(start));
                header.put("start_at", start);
                header.put("end_at", end);
                header.put("auto_key", key);
                header.put("created_at", System.currentTimeMillis());
                header.put("updated_at", System.currentTimeMillis());
                long id = sql.insertWithOnConflict("trip", null, header, SQLiteDatabase.CONFLICT_IGNORE);
                if (id < 0) continue;
                int order = 0;
                for (Located item : trip) {
                    ContentValues photo = new ContentValues();
                    photo.put("trip_id", id);
                    photo.put("asset_id", item.photo().id());
                    photo.put("sort_order", order++);
                    photo.put("latitude", item.latitude());
                    photo.put("longitude", item.longitude());
                    photo.put("place_label", item.label());
                    sql.insertWithOnConflict("trip_photo", null, photo, SQLiteDatabase.CONFLICT_IGNORE);
                }
                made++;
            }
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
        return made;
    }

    public void delete(long trip) { db.getWritableDatabase().delete("trip", "id=?", id(trip)); }

    public void recordArtwork(long trip, android.net.Uri uri, String mime) {
        ContentValues values = new ContentValues();
        values.put("trip_id", trip);
        values.put("trip_title", get(trip).title());
        values.put("output_uri", uri.toString());
        values.put("mime_type", mime);
        values.put("created_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("trip_export", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    private long nextOrder(SQLiteDatabase sql, long trip) {
        try (Cursor c = sql.rawQuery("SELECT coalesce(max(sort_order)+1,0) FROM trip_photo WHERE trip_id=?", id(trip))) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    private static String titleFor(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyy年M月行程", Locale.CHINA));
    }

    public static double distanceKm(double aLat, double aLon, double bLat, double bLon) {
        double lat1 = Math.toRadians(aLat), lat2 = Math.toRadians(bLat);
        double dLat = lat2 - lat1, dLon = Math.toRadians(bLon - aLon);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    private static String clean(String value) { return value == null ? "" : value.trim(); }
    private static String[] id(long id) { return new String[]{Long.toString(id)}; }
}
