package com.memoframe.app;

import android.app.Application;
import com.memoframe.app.data.Stores;

public final class MemoFrameApp extends Application {
    private Stores stores;

    @Override public void onCreate() {
        super.onCreate();
        stores = new Stores(this);
    }

    public Stores stores() { return stores; }
}
