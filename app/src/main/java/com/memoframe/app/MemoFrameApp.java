package com.memoframe.app;

import android.app.Application;
import com.memoframe.app.data.Stores;

/** 应用进程入口，在首个页面显示前初始化全局资源。 */
public final class MemoFrameApp extends Application {
    private Stores stores;

    /** 应用进程启动时创建进程级的数据入口，后续由各页面按需取得。 */
    @Override public void onCreate() {
        super.onCreate();
        stores = new Stores(this);
    }

    /** 将启动时创建的同一个数据仓库交给调用方使用。 */
    public Stores stores() { return stores; }
}
