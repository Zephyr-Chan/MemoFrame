package com.memoframe.app.story;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import com.memoframe.app.data.Stores;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

public final class ExportService extends Service {
    private final LocalBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private CancellationSignal running;

    public final class LocalBinder extends Binder {
        public void export(long id, boolean png, Consumer<StoryExport.Result> success, Consumer<Exception> failure) {
            if (running != null) {
                failure.accept(new IllegalArgumentException("正在导出，请稍等"));
                return;
            }
            CancellationSignal signal = new CancellationSignal();
            running = signal;
            executor.execute(() -> {
                try {
                    Stores stores = Stores.get(ExportService.this);
                    StoryExport.Result result = StoryExport.save(ExportService.this, stores.stories, stores.stories.get(id), png, signal);
                    main.post(() -> {
                        running = null;
                        success.accept(result);
                    });
                } catch (Exception error) {
                    main.post(() -> {
                        running = null;
                        failure.accept(error);
                    });
                } catch (OutOfMemoryError exhausted) {
                    main.post(() -> {
                        running = null;
                        failure.accept(new IOException("图片超出可用内存", exhausted));
                    });
                }
            });
        }

        public void cancel() { if (running != null) running.cancel(); }
    }

    @Override public IBinder onBind(Intent intent) { return binder; }

    @Override public boolean onUnbind(Intent intent) {
        binder.cancel();
        return false;
    }

    @Override public void onDestroy() {
        binder.cancel();
        executor.shutdownNow();
        super.onDestroy();
    }
}
