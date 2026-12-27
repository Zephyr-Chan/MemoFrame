package com.memoframe.app.trip;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.Photo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 维护行程、站点、照片与游记，使用行程 ID 限定更新范围。 */
public final class TripStore {
    public record Card(long id, String title, long startAt, long endAt, String journal,
                       int photoCount, int pointCount, Photo cover) {}
    public record Preview(List<Photo> photos, String place) {}
    private final MemoryDb db;
    private final AssetStore assets;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public TripStore(MemoryDb db, AssetStore assets) {
        this.db = db;
        this.assets = assets;
    }

    /** 检查标题和起止日期，将用户这次确认的选择保存成手动行程。对照数据库中的 trip 表可以看到对应字段。 */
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

    public record Stop(long id,int day,String name,String note) {}
    /** 根据行程编号查询各天站点，按行程日和站内顺序返回用于展示的列表。 */
    public List<Stop> stops(long trip){
        List<Stop> result=new ArrayList<>();
        try(var c=db.getReadableDatabase().rawQuery("SELECT id,day_no,name,note FROM trip_stop WHERE trip_id=? ORDER BY day_no,id",id(trip))){
            while(c.moveToNext())result.add(new Stop(c.getLong(0),c.getInt(1),c.getString(2),c.getString(3)));
        }
        return result;
    }
    /** 先检查天数、名称和备注，站点 ID 为空时追加，否则把更新范围限制在当前行程和原站点。 */
    public void stop(long trip,long stop,int day,String name,String note){
        if(day<1||day>365||name.isBlank()||name.length()>80||note.length()>2000)throw new IllegalArgumentException("请检查天数、地点和攻略长度");
        ContentValues values=new ContentValues();
        values.put("trip_id",trip);values.put("day_no",day);values.put("name",name.trim());values.put("note",note.trim());
        var sql=db.getWritableDatabase();
        if(stop==0)sql.insertOrThrow("trip_stop",null,values);
        else sql.update("trip_stop",values,"id=? AND trip_id=?",new String[]{""+stop,""+trip});
    }
    /** 按站点标识解除行程中该站点的记录。 */
    public void removeStop(long stop){db.getWritableDatabase().delete("trip_stop","id=?",id(stop));}
    /** 读取项目到所属分类或站点的映射。涉及的数据表为 trip_photo，以占位参数限制查询范围。 */
    public Map<Long,Long> assignments(long trip){
        Map<Long,Long> result=new HashMap<>();
        try(var c=db.getReadableDatabase().rawQuery("SELECT asset_id,stop_id FROM trip_photo WHERE trip_id=? AND stop_id IS NOT NULL",id(trip))){
            while(c.moveToNext())result.put(c.getLong(0),c.getLong(1));
        }
        return result;
    }
    /** 清理首尾空白并按码点检查长度，再调用共用写入方法只修改游记字段。 */
    public void journal(long trip, String text) {
        String value = text == null ? "" : text.trim();
        if (value.codePointCount(0, value.length()) > 5000) throw new IllegalArgumentException("游记最多 5000 字");
        updateTripText(trip, "journal", value);
    }

    /** 校验行程名称后只修改标题列和更新时间，保留另一栏游记及行程日期。 */
    public void rename(long trip, String title) {
        String name = clean(title);
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80) throw new IllegalArgumentException("行程名称须包含 1–80 个字符");
        updateTripText(trip, "title", name);
    }

    // 标题和游记各自校验，只更新对应列和修改时间，保留行程日期及其他字段。
    /** 标题和游记分别校验后共用这里的数据库写入。只修改传入的列和时间，影响行数为零说明目标行程已不存在。 */
    private void updateTripText(long trip, String column, String value) {
        ContentValues values = new ContentValues();
        values.put(column, value);
        values.put("updated_at", System.currentTimeMillis());
        if (db.getWritableDatabase().update("trip", values, "id=?", id(trip)) == 0) {
            throw new IllegalArgumentException("行程已不存在");
        }
    }

    /** 把本次选中的照片与目标记录关联，保留后续展示所需的顺序。 */
    public void addPhotos(long trip,List<Photo> photos)throws IOException{addPhotos(trip,photos,0);}
    /**
     * 把本次选中的照片与目标记录关联，保留后续展示所需的顺序。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void addPhotos(long trip, List<Photo> photos,long stop) throws IOException {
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
                    if(stop>0)link.put("stop_id",stop);
                    link.put("sort_order", order++);
                    if (lat != null) { link.put("latitude", lat); link.put("longitude", lon); }
                    link.put("place_label", label);
                    try {
                        sql.insertOrThrow("trip_photo", null, link);
                    } catch (android.database.sqlite.SQLiteConstraintException alreadyLinked) {
                        throw new IllegalArgumentException("这张照片已在当前行程中");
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

    /** 只查询用户已创建或已接管的行程，按页面需要生成卡片。 */
    public List<Card> manual() { return cards("t.auto_key IS NULL", null); }
    /** 查询旧版本自动归组的行程，单独留给用户决定是否导入。 */
    public List<Card> legacy() { return cards("t.auto_key IS NOT NULL", null); }
    /** 将选中的旧自动行程转入用户维护的行程列表。 */
    public void adopt(long trip) {
        db.getWritableDatabase().execSQL("UPDATE trip SET auto_key=NULL WHERE id=?",new Object[]{trip});
    }
    /** 查询列表卡片所需的摘要和封面。联查 trip_photo、trip_track_point、trip。 */
    private List<Card> cards(String condition, String[] args) {
        String query = "SELECT t.id AS trip_id,t.title,t.start_at,t.end_at,t.journal,"
                + "(SELECT count(*) FROM trip_photo p WHERE p.trip_id=t.id),"
                + "(SELECT count(*) FROM trip_track_point q WHERE q.trip_id=t.id),a.*"
                + " FROM trip t LEFT JOIN trip_photo p ON p.trip_id=t.id AND p.sort_order=0"
                + " LEFT JOIN media_asset a ON a.id=p.asset_id WHERE " + condition + " ORDER BY t.start_at DESC,t.id DESC";
        List<Card> result = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery(query, args)) {
            while (c.moveToNext()) {
                int coverColumn = c.getColumnIndex("source_uri");
                Photo cover = coverColumn < 0 || c.isNull(coverColumn) ? null : Photo.read(c);
                result.add(new Card(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3), c.getString(4),
                        c.getInt(5), c.getInt(6), cover));
            }
        }
        return result;
    }

    /** 按标识读取记录。 */
    public Card get(long trip) {
        List<Card> result = cards("t.id=?", id(trip));
        if (!result.isEmpty()) return result.get(0);
        throw new IllegalArgumentException("行程已不存在");
    }

    /** 从当前照片集合读取列表展示所需的封面，减少逐项取图。联查 trip_photo、media_asset。 */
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

    /** 按当前行程限定关联查询范围，并按站点或拍摄顺序还原行程照片。 */
    public List<Photo> photos(long trip) {
        List<Photo> photos = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT a.* FROM trip_photo p JOIN media_asset a ON a.id=p.asset_id"
                + " WHERE p.trip_id=? ORDER BY p.sort_order,a.captured_at,a.id", id(trip))) {
            while (c.moveToNext()) photos.add(Photo.read(c));
        }
        return photos;
    }

    /**
     * 解析攻略中的天数和站点，按行程关联写入，避免仅导入一部分。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void importGuide(long trip,String guide){
        var sql=db.getWritableDatabase();sql.beginTransaction();
        try{
            int day=1,count=0;
            boolean advance=false;
            for(String line:guide.split("\r?\n")){
                if(line.isBlank()){advance=count>0;continue;}
                if(advance){day++;advance=false;}
                String[] parts=line.split("[|｜]",2);
                if(++count>150)throw new IllegalArgumentException("一次最多导入 150 站");
                stop(trip,0,day,parts[0],parts.length==2?parts[1]:"");
            }
            if(count==0)throw new IllegalArgumentException("攻略内容为空");
            sql.setTransactionSuccessful();
        }finally{sql.endTransaction();}
    }

    /** 查询该行程可以继续引用的照片，过滤这次已经加入的记录以避免重复选择。 */
    public List<Photo> availableFor(long trip){
        var photos=new ArrayList<Photo>();
        String query="SELECT a.* FROM media_asset a WHERE "+com.memoframe.app.media.MediaLibrary.VISIBLE+
            " AND NOT EXISTS(SELECT 1 FROM trip_photo p WHERE p.asset_id=a.id AND p.trip_id=?) ORDER BY a.captured_at DESC";
        try(var cursor=db.getReadableDatabase().rawQuery(query,id(trip))){
            while(cursor.moveToNext())photos.add(Photo.read(cursor));
        }
        return photos;
    }

    /**
     * 查询行程的原始轨迹点。
     * 联查 trip_photo、media_asset、trip_track_point，以占位参数限制查询范围。
     */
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

    /** 将新定位点写入指定行程的轨迹，保留采集顺序。 */
    public long recordPoint(long trip, double latitude, double longitude, float accuracy, long at) {
        ContentValues point = new ContentValues();
        point.put("trip_id", trip);
        point.put("latitude", latitude);
        point.put("longitude", longitude);
        point.put("accuracy", Math.max(0, accuracy));
        point.put("recorded_at", at);
        return db.getWritableDatabase().insertWithOnConflict("trip_track_point", null, point, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /** 按标识删除指定记录。 */
    public void delete(long trip) { db.getWritableDatabase().delete("trip", "id=?", id(trip)); }

    /** 将导出的旅行作品关联到当前行程。 */
    public void recordArtwork(long trip, android.net.Uri uri, String mime) {
        ContentValues values = new ContentValues();
        values.put("trip_id", trip);
        values.put("trip_title", get(trip).title());
        values.put("output_uri", uri.toString());
        values.put("mime_type", mime);
        values.put("created_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("trip_export", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /** 取得下一条记录的排序序号。 */
    private long nextOrder(SQLiteDatabase sql, long trip) {
        try (Cursor c = sql.rawQuery("SELECT coalesce(max(sort_order)+1,0) FROM trip_photo WHERE trip_id=?", id(trip))) {
            return c.moveToFirst() ? c.getLong(0) : 0;
        }
    }

    /** 用两点经纬度估算球面距离，统一按公里返回。 */
    public static double distanceKm(double aLat, double aLon, double bLat, double bLon) {
        double lat1 = Math.toRadians(aLat), lat2 = Math.toRadians(bLat);
        double dLat = lat2 - lat1, dLon = Math.toRadians(bLon - aLon);
        double h = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 6371 * 2 * Math.atan2(Math.sqrt(h), Math.sqrt(1 - h));
    }

    /** 整理首尾空格并处理空输入。 */
    private static String clean(String value) { return value == null ? "" : value.trim(); }
    /** 把一条记录的数值编号转换为 SQL 占位符需要的字符串参数。 */
    private static String[] id(long id) { return new String[]{Long.toString(id)}; }
}
