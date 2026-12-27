package com.memoframe.app.revisit;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import com.memoframe.app.memory.MemoryStore;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONException;
import org.json.JSONObject;

/** 保存旧照回访记录及对齐参数，便于再次查看。 */
public final class RevisitStore {
    public record Alignment(float scale, float x, float y) {
        /** 取得原始照片的读取地址。 */
        public static Alignment original() { return new Alignment(1, 0, 0); }
        /** 把当前编辑参数序列化为 JSON。 */
        String json() {
            try { return new JSONObject().put("scale", scale).put("tx", x).put("ty", y).toString(); }
            catch (JSONException error) { throw new IllegalArgumentException("无效的对齐参数", error); }
        }
        /** 从 JSON 中取出 RevisitStore 的持久化字段，按保存时的结构重新建立对象。 */
        static Alignment read(String json) throws JSONException {
            JSONObject object = new JSONObject(json);
            return new Alignment((float) object.optDouble("scale", 1),
                    (float) object.optDouble("tx", 0), (float) object.optDouble("ty", 0));
        }
    }

    public record Revisit(long id, long event, Photo reference, Photo newer, Alignment alignment, long created) {}

    private final MemoryDb db;
    private final AssetStore assets;
    private final MediaLibrary media;
    private final MemoryStore memories;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public RevisitStore(MemoryDb db, AssetStore assets, MediaLibrary media, MemoryStore memories) {
        this.db = db;
        this.assets = assets;
        this.media = media;
        this.memories = memories;
    }

    /**
     * 核对原照是否还在当前事件中，为新拍结果准备本机副本并关联到原照。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public long save(long event, long reference, File captured, Alignment alignment) throws IOException {
        if (memories.photos(event).stream().noneMatch(photo -> photo.id() == reference)) {
            throw new IllegalArgumentException("参考照片已移出该事件");
        }
        File file = assets.newImageFile();
        boolean committed = false;
        try {
            Files.copy(captured.toPath(), file.toPath());
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            long result;
            try {
                long now = System.currentTimeMillis();
                ContentValues image = MediaLibrary.asset(null, "CAPTURE", "回访照片", "image/jpeg", file.length(), now, "TAKEN");
                image.put("created_at", now);
                image.put("private_path", assets.relative(file));
                long photo = sql.insertOrThrow("media_asset", null, image);
                memories.append(sql, event, List.of(media.photo(photo)));
                memories.refresh(sql, event);
                ContentValues row = new ContentValues();
                row.put("event_id", event);
                row.put("reference_asset_id", reference);
                row.put("new_asset_id", photo);
                row.put("transform_json", alignment.json());
                row.put("created_at", now);
                result = sql.insertOrThrow("revisit_record", null, row);
                sql.setTransactionSuccessful();
            } finally {
                sql.endTransaction();
            }
            committed = true;
            return result;
        } finally {
            if (!committed) Files.deleteIfExists(file.toPath());
        }
    }

    /**
     * 按编号从数据库还原 Revisit 所需字段，供详情或编辑页面重新打开。
     * 涉及的数据表为 revisit_record，以占位参数限制查询范围。
     */
    public Revisit get(long id) throws JSONException {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id,event_id,reference_asset_id,new_asset_id,"
                + "transform_json,created_at FROM revisit_record WHERE id=?", new String[]{Long.toString(id)})) {
            if (!c.moveToFirst()) throw new IllegalArgumentException("此回访记录已不存在");
            return read(c);
        }
    }

    /** 按记忆编号关联读取过去保存的对照照片，原图与复拍照在同一条回访记录中配对。 */
    public List<Revisit> forEvent(long event) throws JSONException {
        List<Revisit> rows = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id,event_id,reference_asset_id,new_asset_id,"
                + "transform_json,created_at FROM revisit_record WHERE event_id=? ORDER BY created_at DESC,id DESC",
                new String[]{Long.toString(event)})) {
            while (c.moveToNext()) rows.add(read(c));
        }
        return rows;
    }

    /** 把游标当前行的列值转换成 Revisit，游标移动和关闭由查询方管理。 */
    private Revisit read(Cursor c) throws JSONException {
        return new Revisit(c.getLong(0), c.getLong(1), media.photo(c.getLong(2)), media.photo(c.getLong(3)),
                Alignment.read(c.getString(4)), c.getLong(5));
    }

    /** 按回访记录标识解除已保存的旧照对比关联。 */
    public void remove(long id) {
        db.getWritableDatabase().delete("revisit_record", "id=?", new String[]{Long.toString(id)});
    }
}
