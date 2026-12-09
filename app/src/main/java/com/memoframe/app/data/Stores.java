package com.memoframe.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Stores {
    public final MemoryDb db;
    public final Context app;
    public final com.memoframe.app.media.MediaLibrary media;
    public final SharedPreferences preferences;
    public final ExecutorService io = Executors.newSingleThreadExecutor();

    private static Stores instance;

    public static synchronized Stores get(Context context) {
        if (instance == null) instance = new Stores(context.getApplicationContext());
        return instance;
    }

    private Stores(Context app) {
        this.app = app;
        db = new MemoryDb(app);
        media = new com.memoframe.app.media.MediaLibrary(app, db);
        preferences = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }
}
