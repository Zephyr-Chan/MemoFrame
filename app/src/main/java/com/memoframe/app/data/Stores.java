package com.memoframe.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class Stores {
    public final MemoryDb db;
    public final com.memoframe.app.media.DemoMedia demo;
    public final com.memoframe.app.revisit.Recalls recalls;
    public final com.memoframe.app.revisit.RevisitStore revisits;
    public final com.memoframe.app.story.StoryStore stories;
    public final com.memoframe.app.memory.MemoryStore memories;
    public final com.memoframe.app.media.AssetStore assets;
    public final Context app;
    public final com.memoframe.app.media.MediaLibrary media;
    public final SharedPreferences preferences;
    public final ExecutorService io = Executors.newSingleThreadExecutor();

    public static Stores get(Context context) {
        return ((com.memoframe.app.MemoFrameApp) context.getApplicationContext()).stores();
    }

    public Stores(com.memoframe.app.MemoFrameApp app) {
        this.app = app;
        db = new MemoryDb(app);
        demo = new com.memoframe.app.media.DemoMedia(app, db, app.getFilesDir());
        media = new com.memoframe.app.media.MediaLibrary(app, db);
        assets = new com.memoframe.app.media.AssetStore(app);
        memories = new com.memoframe.app.memory.MemoryStore(db, media, assets);
        stories = new com.memoframe.app.story.StoryStore(db, assets, media);
        recalls = new com.memoframe.app.revisit.Recalls(app, db, media);
        revisits = new com.memoframe.app.revisit.RevisitStore(db, assets, media, memories);
        preferences = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }
}
