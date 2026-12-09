package com.memoframe.app.data;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

public final class MemoryDb extends SQLiteOpenHelper {
    private final Context context;

    public MemoryDb(Context context) {
        this(context, "memory.db");
    }

    public MemoryDb(Context context, String name) {
        super(context, name, null, 1);
        this.context = context.getApplicationContext();
    }

    @Override public void onConfigure(SQLiteDatabase db) {
        db.setForeignKeyConstraintsEnabled(true);
    }

    @Override public void onCreate(SQLiteDatabase db) {
        try (InputStream input = context.getAssets().open("schema_v1.sql")) {
            String schema = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            for (String statement : schema.split(";")) {
                if (!statement.isBlank()) db.execSQL(statement);
            }
        } catch (IOException error) {
            throw new IllegalStateException("Cannot load schema_v1.sql", error);
        }
    }

    @Override public void onUpgrade(SQLiteDatabase db, int from, int to) {
        throw new IllegalStateException("Missing database migration " + from + " → " + to);
    }
}
