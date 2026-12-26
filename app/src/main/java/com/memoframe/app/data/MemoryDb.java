package com.memoframe.app.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class MemoryDb extends SQLiteOpenHelper {
    private static final int VERSION = 14;
    private final Context context;

    public MemoryDb(Context context) {
        this(context, "memory.db");
    }

    public MemoryDb(Context context, String name) {
        super(context, name, null, VERSION);
        this.context = context.getApplicationContext();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        script(db, "schema_v1.sql");
        onUpgrade(db, 1, VERSION);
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
        if (from < 1 || to > VERSION || from >= to) {
            throw new IllegalStateException("Missing migration " + from + " → " + to);
        }
        for (int version = from + 1; version <= to; version++) {
            script(db, "upgrade_v" + version + ".sql");
        }
    }
}
