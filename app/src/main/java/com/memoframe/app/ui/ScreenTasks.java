package com.memoframe.app.ui;

import android.app.Activity;
import android.os.OperationCanceledException;
import android.view.View;
import androidx.fragment.app.Fragment;
import com.memoframe.app.data.Stores;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** 按页面生命周期提交后台工作，完成后把结果或错误送回界面。
 * Dispatch once. Never send a result to a closed Activity or a replaced Fragment view. */
final class ScreenTasks {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private ScreenTasks() {}

    /** 交给 execute 去做后台计算，回主线程时先确认 Activity 仍可接收结果，再执行界面回调。 */
    static <T> void run(Activity host, Callable<T> work, Consumer<T> done, Consumer<Exception> failed) {
        execute(Stores.get(host), work, done, failed, result -> host.runOnUiThread(() -> {
            if (!host.isFinishing() && !host.isDestroyed()) result.run();
        }));
    }

    /** 记住发起调用时的根视图，再调用 execute。Fragment 换过布局后，原来的请求即使完成也不能再改这块界面。 */
    static <T> void run(Fragment host, Callable<T> work, Consumer<T> done, Consumer<Exception> failed) {
        View view = host.getView();
        if (view == null) return;
        execute(Stores.get(view.getContext()), work, done, failed, result -> view.post(() -> {
            if (host.getView() == view) result.run();
        }));
    }

    /** 先在线程池执行调用方提供的计算，完成后回到主线程，只有宿主仍可接收结果时才分发成功值或异常。 */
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

    /** 从异常中提取用户可以理解的错误原因，供失败回调展示。 */
    static String errorMessage(Exception error) {
        if (error instanceof IllegalArgumentException) return error.getMessage();
        if (error instanceof SecurityException) return "权限已更改，请重新授权或选择照片";
        if (error instanceof OperationCanceledException) return "操作已取消";
        if (error instanceof java.io.IOException) return "无法读写照片，请检查空间和照片权限";
        return "本地操作失败，请重试";
    }
}
