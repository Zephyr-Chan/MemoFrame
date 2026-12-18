package com.memoframe.app.ui;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import com.memoframe.app.data.Stores;

/** Debounces provider changes while a media screen is visible. */
final class MediaWatch {
    private final Context context;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh;
    private boolean registered;
    private final ContentObserver observer=new ContentObserver(handler){
        @Override public void onChange(boolean selfChange){
            Stores.get(context).preferences.edit().remove("last_media_scan_at").remove("last_video_scan_at").apply();
            handler.removeCallbacks(refresh);handler.postDelayed(refresh,800);
        }
    };
    MediaWatch(Context context,Runnable refresh){this.context=context;this.refresh=refresh;}
    void start(){if(registered)return;try{context.getContentResolver().registerContentObserver(android.net.Uri.parse("content://media"),true,observer);registered=true;}catch(SecurityException denied){}}
    void stop(){handler.removeCallbacks(refresh);if(registered){context.getContentResolver().unregisterContentObserver(observer);registered=false;}}
}
