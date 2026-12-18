package com.memoframe.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.CancellationSignal;
import com.memoframe.app.media.PhotoAccess;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;

public final class Stores {
    public final MemoryDb db;
    public final com.memoframe.app.media.VideoStore videos;
    public final com.memoframe.app.media.Organizer organizer;
    public final com.memoframe.app.revisit.ReviewLibrary review;
    public final com.memoframe.app.media.DemoMedia demo;
    public final com.memoframe.app.revisit.Recalls recalls;
    public final com.memoframe.app.revisit.RevisitStore revisits;
    public final com.memoframe.app.story.StoryStore stories;
    public final com.memoframe.app.story.PortfolioStore portfolio;
    public final com.memoframe.app.memory.MemoryStore memories;
    public final com.memoframe.app.media.AssetStore assets;
    public final Context app;
    public final com.memoframe.app.media.MediaLibrary media;
    public final com.memoframe.app.trip.TripStore trips;
    public final com.memoframe.app.trip.PlaceIndexer places;
    public final com.memoframe.app.media.PhotoPlaceStore photoPlaces;
    public final com.memoframe.app.magazine.MagazineStore magazines;
    public final com.memoframe.app.memory.MemoryCollectionStore collections;
    public final com.memoframe.app.social.SocialStore social;
    public final com.memoframe.app.social.SocialExamples socialExamples;
    public final com.memoframe.app.media.AlbumRules albumRules;
    public final com.memoframe.app.revisit.LocalInbox inbox;
    public final SharedPreferences preferences;
    private final Object mediaScanLock = new Object();
    private static final long MEDIA_SCAN_INTERVAL_MS = 60_000L;
    private static final AtomicInteger IO_THREAD = new AtomicInteger();
    /** Keep media scans and image analysis off the UI thread without queueing every screen behind one long scan. */
    public final ExecutorService io = Executors.newFixedThreadPool(3, task -> {
        Thread thread = new Thread(() -> {
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
            task.run();
        }, "MemoFrame-IO-" + IO_THREAD.incrementAndGet());
        thread.setDaemon(true);
        return thread;
    });

    public static Stores get(Context context) {
        return ((com.memoframe.app.MemoFrameApp) context.getApplicationContext()).stores();
    }

    public Stores(com.memoframe.app.MemoFrameApp app) {
        this.app = app;
        db = new MemoryDb(app);
        videos = new com.memoframe.app.media.VideoStore(app, db);
        organizer = new com.memoframe.app.media.Organizer(db);
        demo = new com.memoframe.app.media.DemoMedia(app, db, app.getFilesDir());
        media = new com.memoframe.app.media.MediaLibrary(app, db);
        albumRules = new com.memoframe.app.media.AlbumRules(app,db);
        review = new com.memoframe.app.revisit.ReviewLibrary(app, db, media);
        assets = new com.memoframe.app.media.AssetStore(app);
        social = new com.memoframe.app.social.SocialStore(db, media, assets);
        socialExamples = new com.memoframe.app.social.SocialExamples(this);
        memories = new com.memoframe.app.memory.MemoryStore(db, media, assets);
        trips = new com.memoframe.app.trip.TripStore(db, assets);
        places = new com.memoframe.app.trip.PlaceIndexer(app, db, memories);
        photoPlaces = new com.memoframe.app.media.PhotoPlaceStore(db, media);
        magazines = new com.memoframe.app.magazine.MagazineStore(db, assets, media);
        collections = new com.memoframe.app.memory.MemoryCollectionStore(db);
        stories = new com.memoframe.app.story.StoryStore(db, assets, media);
        portfolio = new com.memoframe.app.story.PortfolioStore(db);
        recalls = new com.memoframe.app.revisit.Recalls(app, db, media);
        revisits = new com.memoframe.app.revisit.RevisitStore(db, assets, media, memories);
        inbox = new com.memoframe.app.revisit.LocalInbox(app);
        preferences = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    /** Performs at most one MediaStore refresh at a time and skips recent scans across screens. */
    public boolean refreshMediaIndexIfNeeded(CancellationSignal signal, IntConsumer progress, boolean force) {
        synchronized (mediaScanLock) {
            signal.throwIfCanceled();
            PhotoAccess.Scope scope = PhotoAccess.scope(app);
            String scopeName = scope.name()+":"+preferences.getLong("album_rules_revision",0);
            long lastScan = preferences.getLong("last_media_scan_at", 0L);
            String signature=com.memoframe.app.media.MediaGeneration.signature(app);
            boolean unchanged=!signature.isBlank()&&signature.equals(preferences.getString("last_media_signature",""));
            boolean recent = System.currentTimeMillis() - lastScan <= MEDIA_SCAN_INTERVAL_MS
                    && scopeName.equals(preferences.getString("last_media_scan_scope", ""));
            if (!force && recent && (signature.isBlank()||unchanged)&&scope!=PhotoAccess.Scope.SELECTED) return false;
            media.checkPickerAccess();
            signal.throwIfCanceled();
            if(!force&&lastScan>0&&unchanged&&scope==PhotoAccess.Scope.FULL&&scopeName.equals(preferences.getString("last_media_scan_scope",""))){
                preferences.edit().putLong("last_media_scan_at",System.currentTimeMillis()).apply();return false;
            }
            IntConsumer listener = progress == null ? ignored -> {} : progress;
            media.scan(signal, listener);
            preferences.edit().putLong("last_media_scan_at", System.currentTimeMillis())
                    .putString("last_media_scan_scope", scopeName).putString("last_media_signature",signature).apply();
            return true;
        }
    }
    private final Object videoScanLock=new Object();
    public void refreshVideoIndexIfNeeded(CancellationSignal signal,boolean force){
        synchronized(videoScanLock){
            String scope=java.util.Arrays.stream(com.memoframe.app.media.VideoStore.permissions()).map(p->""+app.checkSelfPermission(p))
                    .collect(java.util.stream.Collectors.joining(":"))+":"+preferences.getLong("album_rules_revision",0);
            long last=preferences.getLong("last_video_scan_at",0);
            String signature=com.memoframe.app.media.MediaGeneration.signature(app);
            boolean unchanged=!signature.isBlank()&&signature.equals(preferences.getString("last_video_signature",""));
            boolean full=app.checkSelfPermission(com.memoframe.app.media.VideoStore.permissions()[0])==android.content.pm.PackageManager.PERMISSION_GRANTED;
            if(!force&&full&&System.currentTimeMillis()-last<MEDIA_SCAN_INTERVAL_MS&&scope.equals(preferences.getString("last_video_scan_scope",""))&&(signature.isBlank()||unchanged))return;
            if(!force&&full&&last>0&&unchanged&&scope.equals(preferences.getString("last_video_scan_scope",""))){
                videos.checkPicked();preferences.edit().putLong("last_video_scan_at",System.currentTimeMillis()).apply();return;
            }
            videos.checkPicked();videos.scan(signal);
            preferences.edit().putLong("last_video_scan_at",System.currentTimeMillis()).putString("last_video_scan_scope",scope).putString("last_video_signature",signature).apply();
        }
    }
}
