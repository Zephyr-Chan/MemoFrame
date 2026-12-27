package com.memoframe.app.media;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import java.util.ArrayList;
import java.util.List;

/** 保存照片的地点关联与地名，供地图按地点查询。
 * Owns confirmed photo coordinates and the map album's location gaps. */
public final class PhotoPlaceStore {
    public record Located(Photo photo, double latitude, double longitude, String label) {}
    public record Album(List<Located> located, List<Photo> missing) {}

    private final MemoryDb db;
    private final MediaLibrary media;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public PhotoPlaceStore(MemoryDb db, MediaLibrary media) { this.db = db; this.media = media; }

    /** 查找指定相册的关联信息。联查 media_asset、photo_place。 */
    public Album album() {
        String visible = MediaLibrary.ACTIVE;
        List<Located> located = new ArrayList<>();
        String withPlace = "SELECT a.*,p.latitude AS place_lat,p.longitude AS place_lon,p.label AS place_label"
                + " FROM media_asset a JOIN photo_place p ON p.asset_id=a.id WHERE " + visible
                + " ORDER BY a.captured_at DESC,a.id DESC";
        try (Cursor rows = db.getReadableDatabase().rawQuery(withPlace, null)) {
            while (rows.moveToNext()) located.add(new Located(Photo.read(rows),
                    rows.getDouble(rows.getColumnIndexOrThrow("place_lat")),
                    rows.getDouble(rows.getColumnIndexOrThrow("place_lon")),
                    rows.getString(rows.getColumnIndexOrThrow("place_label"))));
        }
        List<Photo> missing = media.read("SELECT a.* FROM media_asset a WHERE " + visible
                + " AND NOT EXISTS(SELECT 1 FROM photo_place p WHERE p.asset_id=a.id)"
                + " ORDER BY a.captured_at DESC,a.id DESC");
        return new Album(List.copyOf(located), List.copyOf(missing));
    }

    /** 生成页面需要显示的标签。涉及的数据表为 photo_place、trip_photo，以占位参数限制查询范围。
     *  A confirmed photo location takes precedence over a legacy trip location. */
    public String label(long asset, PlaceNames names) {
        String id = Long.toString(asset);
        String query = "SELECT label,latitude,longitude FROM photo_place WHERE asset_id=?"
                + " UNION ALL SELECT place_label,latitude,longitude FROM trip_photo"
                + " WHERE asset_id=? AND latitude IS NOT NULL LIMIT 1";
        try (Cursor c = db.getReadableDatabase().rawQuery(query, new String[]{id, id})) {
            return c.moveToFirst() ? names.resolve(c.getDouble(1), c.getDouble(2), c.getString(0)) : null;
        }
    }

    /**
     * 校验经纬度是否有效，再保存本次定位及关联的照片标识。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void save(long photo, double latitude, double longitude, String label) {
        if (!Double.isFinite(latitude) || latitude < -90 || latitude > 90
                || !Double.isFinite(longitude) || longitude < -180 || longitude > 180) {
            throw new IllegalArgumentException("纬度须在 -90 到 90，经度须在 -180 到 180");
        }
        String name = label == null ? "" : label.trim();
        if (name.codePointCount(0, name.length()) > 100) throw new IllegalArgumentException("地点名称最多 100 个字符");
        if (name.isBlank()) name = String.format(java.util.Locale.ROOT, "%.5f, %.5f", latitude, longitude);
        ContentValues values = new ContentValues();
        values.put("asset_id", photo);
        values.put("latitude", latitude);
        values.put("longitude", longitude);
        values.put("label", name);
        values.put("source", "USER");
        values.put("updated_at", System.currentTimeMillis());
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            sql.insertWithOnConflict("photo_place", null, values, SQLiteDatabase.CONFLICT_REPLACE);
            sql.execSQL("UPDATE trip_photo SET latitude=?,longitude=?,place_label=? WHERE asset_id=?",
                    new Object[]{latitude, longitude, name, photo});
            ContentValues reviewed = new ContentValues();
            reviewed.put("review_status", "REJECTED");
            reviewed.put("reviewed_at", System.currentTimeMillis());
            sql.update("photo_place_suggestion", reviewed, "asset_id=? AND review_status='PENDING'",
                    new String[]{Long.toString(photo)});
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }
}
