package com.memoframe.app.memory;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;

/** 维护记忆文件夹与事件之间的归属关系。 */
public final class MemoryCollectionStore {
    public record Card(long id, String title, String category, String description, int eventCount, Photo cover) {}
    public record Item(MemoryEvent event, Photo cover, int photoCount) {}
    private final MemoryDb db;

    /** 保存数据库入口，查询和写入时复用这个连接管理器。 */
    public MemoryCollectionStore(MemoryDb db) { this.db = db; }

    /**
     * 清理文件夹名、分类和说明，保存文件夹记录并返回新编号。
     * 对照数据库中的 memory_collection 表可以看到对应字段。
     */
    public long create(String title, String category, String description) {
        String name = clean(title), kind = clean(category);
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80) throw new IllegalArgumentException("项目名称须为 1–80 个字符");
        if (kind.isEmpty() || kind.codePointCount(0, kind.length()) > 32) throw new IllegalArgumentException("主题名称须为 1–32 个字符");
        ContentValues row = new ContentValues();
        row.put("title", name);
        row.put("category", kind);
        row.put("description", clean(description));
        row.put("created_at", System.currentTimeMillis());
        row.put("updated_at", System.currentTimeMillis());
        return db.getWritableDatabase().insertOrThrow("memory_collection", null, row);
    }

    /**
     * 查询列表卡片所需的摘要和封面。
     * 联查 collection_event、memory_collection、memory_event。
     */
    public List<Card> cards() {
        List<Card> cards = new ArrayList<>();
        String query = "SELECT c.id AS collection_id,c.title,c.category,c.description,"
                + "(SELECT count(*) FROM collection_event x WHERE x.collection_id=c.id),a.*"
                + " FROM memory_collection c LEFT JOIN memory_event e ON e.id=(SELECT x.event_id FROM collection_event x"
                + " WHERE x.collection_id=c.id ORDER BY x.sort_order LIMIT 1)"
                + " LEFT JOIN media_asset a ON a.id=coalesce(c.cover_asset_id,e.cover_asset_id)"
                + " ORDER BY c.updated_at DESC,c.id DESC";
        try (Cursor c = db.getReadableDatabase().rawQuery(query, null)) {
            while (c.moveToNext()) cards.add(new Card(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getInt(4),
                    c.isNull(c.getColumnIndexOrThrow("id")) ? null : Photo.read(c)));
        }
        return cards;
    }

    /** 按标识读取记录。 */
    public Card get(long collection) {
        for (Card card : cards()) if (card.id() == collection) return card;
        throw new IllegalArgumentException("精选项目已不存在");
    }

    /**
     * 按事件日期取得当前文件夹的时间线。
     * 联查 event_asset、collection_event、memory_event，以占位参数限制查询范围。
     */
    public List<Item> timeline(long collection) {
        List<Item> items = new ArrayList<>();
        String query = "SELECT e.id AS event_id,e.title,e.description,e.tags,e.start_at,e.end_at,e.cover_asset_id,e.hidden,"
                + "(SELECT count(*) FROM event_asset p WHERE p.event_id=e.id),a.*"
                + " FROM collection_event x JOIN memory_event e ON e.id=x.event_id"
                + " LEFT JOIN media_asset a ON a.id=e.cover_asset_id WHERE x.collection_id=?"
                + " ORDER BY e.start_at DESC,e.id DESC";
        try (Cursor c = db.getReadableDatabase().rawQuery(query, id(collection))) {
            while (c.moveToNext()) {
                Photo cover = c.isNull(c.getColumnIndexOrThrow("source_uri")) ? null : Photo.read(c);
                items.add(new Item(MemoryEvent.read(c), cover, c.getInt(8)));
            }
        }
        return items;
    }

    /**
     * 通过文件夹和事件的标识建立关联，同张照片无需再次拷贝。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void addEvent(long collection, long event) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            int order;
            try (Cursor c = sql.rawQuery("SELECT coalesce(max(sort_order)+1,0) FROM collection_event WHERE collection_id=?", id(collection))) {
                c.moveToFirst(); order = c.getInt(0);
            }
            ContentValues row = new ContentValues();
            row.put("collection_id", collection);
            row.put("event_id", event);
            row.put("sort_order", order);
            row.put("added_at", System.currentTimeMillis());
            sql.insertWithOnConflict("collection_event", null, row, SQLiteDatabase.CONFLICT_IGNORE);
            sql.execSQL("UPDATE memory_collection SET cover_asset_id=coalesce(cover_asset_id,"
                    + "(SELECT cover_asset_id FROM memory_event WHERE id=?)),updated_at=? WHERE id=?",
                    new Object[]{event, System.currentTimeMillis(), collection});
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    /**
     * 规范化文件夹名称、类型和说明，再按文件夹编号写回，已有事件继续关联原文件夹。
     * 文本与修改时间使用同一次写入，避免二者显示不同步。
     */
    public void rename(long collection, String title, String category) {
        String name = clean(title), kind = clean(category);
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80 || kind.isEmpty() || kind.codePointCount(0, kind.length()) > 32) {
            throw new IllegalArgumentException("请检查项目名和主题长度");
        }
        ContentValues row = new ContentValues();
        row.put("title", name);
        row.put("category", kind);
        row.put("updated_at", System.currentTimeMillis());
        db.getWritableDatabase().update("memory_collection", row, "id=?", id(collection));
    }

    /** 按标识删除指定记录。 */
    public void delete(long collection) { db.getWritableDatabase().delete("memory_collection", "id=?", id(collection)); }

    /** 整理首尾空格并处理空输入。 */
    private static String clean(String value) { return value == null ? "" : value.trim(); }
    /** 把一条记录的数值编号转换为 SQL 占位符需要的字符串参数。 */
    private static String[] id(long value) { return new String[]{Long.toString(value)}; }
}
