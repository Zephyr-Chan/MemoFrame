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

/** 执行作品导出任务，将进度和完成状态反馈给界面。 */
public final class ExportService extends Service {
    private final LocalBinder binder = new LocalBinder();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private CancellationSignal running;

    public final class LocalBinder extends Binder {
        /** 先检查是否已有任务在执行，接受任务后把工作交给后台执行器，过程状态通过服务回传。 */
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

        /** 通知当前任务停止并取消后续处理。 */
        public void cancel() { if (running != null) running.cancel(); }
    }

    /** 把导出服务的 Binder 发给绑定页面，供页面连接当前任务并显示进度。 */
    @Override public IBinder onBind(Intent intent) { return binder; }

    /** 最后一个客户端解除绑定时释放绑定状态。 */
    @Override public boolean onUnbind(Intent intent) {
        binder.cancel();
        return false;
    }

    /** 终止 executor 的后续任务，防止页面销毁后继续分发结果。 */
    @Override public void onDestroy() {
        binder.cancel();
        executor.shutdownNow();
        super.onDestroy();
    }
}
