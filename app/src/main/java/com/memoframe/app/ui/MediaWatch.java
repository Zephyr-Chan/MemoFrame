package com.memoframe.app.ui;

import android.content.Context;
import android.database.ContentObserver;
import android.os.Handler;
import android.os.Looper;
import com.memoframe.app.data.Stores;

/** 在页面可见期间监听系统媒体库变化，离开时注销观察者。
 * Debounces provider changes while a media screen is visible. */
final class MediaWatch {
    private final Context context;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable refresh;
    private boolean registered;
    private final ContentObserver observer=new ContentObserver(handler){
        /** 系统媒体内容变化时通知上层重新检查索引。 */
        @Override public void onChange(boolean selfChange){
            Stores.get(context).index.invalidate();
            handler.removeCallbacks(refresh);handler.postDelayed(refresh,800);
        }
    };
    /** 初始化 MediaWatch，将上下文、refresh保存在实例中。 */
    MediaWatch(Context context,Runnable refresh){this.context=context;this.refresh=refresh;}
    /** 页面进入可见状态时注册媒体观察者，让系统相册变更触发刷新。 */
    void start(){if(registered)return;try{context.getContentResolver().registerContentObserver(android.net.Uri.parse("content://media"),true,observer);registered=true;}catch(SecurityException denied){}}
    /** 取消延迟刷新并注销媒体观察者，离开图库后停止响应相册变动。 */
    void stop(){handler.removeCallbacks(refresh);if(registered){context.getContentResolver().unregisterContentObserver(observer);registered=false;}}
}
