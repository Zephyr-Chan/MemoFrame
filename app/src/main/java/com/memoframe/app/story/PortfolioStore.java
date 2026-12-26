package com.memoframe.app.story;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Persists labels for drafts and exported works without coupling to their source tables. */
public final class PortfolioStore {
    public record Category(long id, String name, boolean builtIn) {}

    private final MemoryDb db;

    public PortfolioStore(MemoryDb db) { this.db = db; }

    public List<Category> categories() {
        try (Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT id,name,is_builtin FROM portfolio_category ORDER BY is_builtin DESC,name COLLATE NOCASE", null)) {
            java.util.ArrayList<Category> result = new java.util.ArrayList<>();
            while (rows.moveToNext()) result.add(new Category(rows.getLong(0), rows.getString(1), rows.getInt(2) != 0));
            return result;
        }
    }

    public Map<String, Long> assignments() {
        Map<String, Long> result = new HashMap<>();
        try (Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT item_key,category_id FROM portfolio_assignment WHERE category_id IS NOT NULL", null)) {
            while (rows.moveToNext()) result.put(rows.getString(0), rows.getLong(1));
        }
        return result;
    }

    public void assign(String key, Long category) {
        if (key == null || key.isBlank() || key.length() > 2048) throw new IllegalArgumentException("无效的作品记录");
        SQLiteDatabase sql = db.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("item_key", key);
        if (category == null || category < 1) values.putNull("category_id");
        else values.put("category_id", category);
        values.put("updated_at", System.currentTimeMillis());
        sql.insertWithOnConflict("portfolio_assignment", null, values, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public Category create(String name) {
        String clean = name == null ? "" : name.trim();
        int length = clean.codePointCount(0, clean.length());
        if (length < 1 || length > 24) throw new IllegalArgumentException("分类名称须为 1–24 个字符");
        ContentValues values = new ContentValues();
        values.put("name", clean);
        values.put("is_builtin", 0);
        values.put("created_at", System.currentTimeMillis());
        try {
            long id = db.getWritableDatabase().insertOrThrow("portfolio_category", null, values);
            return new Category(id, clean, false);
        } catch (android.database.sqlite.SQLiteConstraintException duplicate) {
            throw new IllegalArgumentException("已有同名分类，请换一个名称", duplicate);
        }
    }

    public boolean delete(long id) {
        return db.getWritableDatabase().delete("portfolio_category", "id=? AND is_builtin=0",
                new String[]{Long.toString(id)}) == 1;
    }
}
