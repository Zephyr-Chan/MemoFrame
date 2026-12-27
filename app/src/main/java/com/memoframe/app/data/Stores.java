package com.memoframe.app.data;

import android.content.Context;
import android.content.SharedPreferences;
import com.memoframe.app.MemoFrameApp;
import com.memoframe.app.magazine.MagazineStore;
import com.memoframe.app.media.AlbumRules;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.DemoMedia;
import com.memoframe.app.media.MediaIndex;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Organizer;
import com.memoframe.app.media.SimilarPhotos;
import com.memoframe.app.media.PhotoPlaceStore;
import com.memoframe.app.media.VideoStore;
import com.memoframe.app.memory.MemoryCollectionStore;
import com.memoframe.app.memory.MemoryStore;
import com.memoframe.app.revisit.LocalInbox;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.ReviewLibrary;
import com.memoframe.app.revisit.RevisitStore;
import com.memoframe.app.social.SocialExamples;
import com.memoframe.app.social.SocialStore;
import com.memoframe.app.story.PortfolioStore;
import com.memoframe.app.story.StoryStore;
import com.memoframe.app.trip.PlaceIndexer;
import com.memoframe.app.trip.TripStore;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/** 以应用上下文共享数据库和业务对象，让页面复用同一组数据入口。 */
public final class Stores {
    public final MemoryDb db;
    public final VideoStore videos;
    public final Organizer organizer;
    public final SimilarPhotos similar;
    public final ReviewLibrary review;
    public final DemoMedia demo;
    public final Recalls recalls;
    public final RevisitStore revisits;
    public final StoryStore stories;
    public final PortfolioStore portfolio;
    public final MemoryStore memories;
    public final AssetStore assets;
    public final Context app;
    public final MediaLibrary media;
    public final TripStore trips;
    public final PlaceIndexer places;
    public final PhotoPlaceStore photoPlaces;
    public final MagazineStore magazines;
    public final MemoryCollectionStore collections;
    public final SocialStore social;
    public final SocialExamples socialExamples;
    public final AlbumRules albumRules;
    public final LocalInbox inbox;
    public final SharedPreferences preferences;
    public final MediaIndex index;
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

    /** 从应用对象取得共享的 Stores，多个 Activity 访问同一组仓库。 */
    public static Stores get(Context context) {
        return ((MemoFrameApp) context.getApplicationContext()).stores();
    }

    /** 先用应用上下文建立共享数据库入口，再把它和素材仓库传给各模块。 */
    public Stores(MemoFrameApp app) {
        this.app = app;
        db = new MemoryDb(app);
        videos = new VideoStore(app, db);
        organizer = new Organizer(db);
        demo = new DemoMedia(app, db, app.getFilesDir());
        media = new MediaLibrary(app, db);
        similar = new SimilarPhotos(app, db, media);
        albumRules = new AlbumRules(app,db);
        review = new ReviewLibrary(db, media);
        assets = new AssetStore(app);
        social = new SocialStore(db, media, assets);
        socialExamples = new SocialExamples(this);
        memories = new MemoryStore(db, media, assets);
        trips = new TripStore(db, assets);
        places = new PlaceIndexer(app, db, memories);
        photoPlaces = new PhotoPlaceStore(db, media);
        magazines = new MagazineStore(db, assets, media);
        collections = new MemoryCollectionStore(db);
        stories = new StoryStore(db, assets, media);
        portfolio = new PortfolioStore(db);
        recalls = new Recalls(app, db, media);
        revisits = new RevisitStore(db, assets, media, memories);
        inbox = new LocalInbox(app);
        preferences = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
        index = new MediaIndex(app, preferences, media, videos);
    }
}
