package com.memoframe.app.ui;

import android.app.Activity;
import android.os.OperationCanceledException;
import android.view.View;
import androidx.fragment.app.Fragment;
import com.memoframe.app.data.Stores;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Dispatch once. Never send a result to a closed Activity or a replaced Fragment view. */
final class ScreenTasks {
    private ScreenTasks() {}

    static <T> void run(Activity host, Callable<T> work, Consumer<T> done, Consumer<Exception> failed) {
        execute(Stores.get(host), work, done, failed, result -> host.runOnUiThread(() -> {
            if (!host.isFinishing() && !host.isDestroyed()) result.run();
        }));
    }

    static <T> void run(Fragment host, Callable<T> work, Consumer<T> done, Consumer<Exception> failed) {
        View view = host.getView();
        if (view == null) return;
        execute(Stores.get(view.getContext()), work, done, failed, result -> view.post(() -> {
            if (host.getView() == view) result.run();
        }));
    }

    private static <T> void execute(Stores stores, Callable<T> work, Consumer<T> done,
                                    Consumer<Exception> failed, Consumer<Runnable> deliver) {
        stores.io.execute(() -> {
            try {
                T result = work.call();
                deliver.accept(() -> done.accept(result));
            } catch (Exception error) {
                deliver.accept(() -> failed.accept(error));
            }
        });
    }

    static String errorMessage(Exception error) {
        if (error instanceof IllegalArgumentException) return error.getMessage();
        if (error instanceof SecurityException) return "权限已更改，请重新授权或选择照片";
        if (error instanceof OperationCanceledException) return "操作已取消";
        if (error instanceof java.io.IOException) return "无法读写照片，请检查空间和照片权限";
        return "本地操作失败，请重试";
    }
}
