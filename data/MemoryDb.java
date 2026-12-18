package com.memoframe.app.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class MemoryDb extends SQLiteOpenHelper {
    private final Context context;

    public MemoryDb(Context context) {
        this(context, "memory.db");
    }

    public MemoryDb(Context context, String name) {
        super(context, name, null, 12);
        this.context = context.getApplicationContext();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        script(db, "schema_v1.sql");
        onUpgrade(db, 1, 12);
    }

    private void script(SQLiteDatabase db, String file) {
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                context.getAssets().open(file), StandardCharsets.UTF_8))) {
            StringBuilder schema = new StringBuilder();
            for (String line; (line = reader.readLine()) != null; ) schema.append(line).append('\n');
            for (String statement : schema.toString().split(";")) {
                if (!statement.isBlank()) db.execSQL(statement);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load " + file, error);
        }
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        if (from < 1 || to > 12 || from >= to) throw new IllegalStateException("Missing migration " + from + " → " + to);
        if (from < 2 && to >= 2) script(db, "upgrade_v2.sql");
        if (from < 3 && to >= 3) script(db, "upgrade_v3.sql");
        if (from < 4 && to >= 4) script(db, "upgrade_v4.sql");
        if (from < 5 && to >= 5) script(db, "upgrade_v5.sql");
        if (from < 6 && to >= 6) script(db, "upgrade_v6.sql");
        if (from < 7 && to >= 7) script(db, "upgrade_v7.sql");
        if (from < 8 && to >= 8) script(db, "upgrade_v8.sql");
        if (from < 9 && to >= 9) script(db, "upgrade_v9.sql");
        if (from < 10 && to >= 10) script(db, "upgrade_v10.sql");
        if (from < 11 && to >= 11) script(db, "upgrade_v11.sql");
        if (from < 12 && to >= 12) script(db, "upgrade_v12.sql");
    }
}
