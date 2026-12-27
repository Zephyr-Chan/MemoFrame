package com.memoframe.app.revisit;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.NotificationCompat;
import androidx.work.ExistingPeriodicWorkPolicy;
import androidx.work.PeriodicWorkRequest;
import androidx.work.WorkManager;
import androidx.work.Worker;
import androidx.work.WorkerParameters;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.revisit.ReviewLibrary.Category;
import com.memoframe.app.ui.InboxActivity;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.TimeUnit;

/** 由 WorkManager 定期查找可回顾的记忆并按偏好发送提醒。 */
public final class DailyMemoryWorker extends Worker {
    private static final String WORK = "daily-memory";
    private static final String CHANNEL = "memory-recalls";

    /** 将上下文和布局参数传给父控件，沿用 Android 默认的创建流程。 */
    public DailyMemoryWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    /** 向 WorkManager 提交周期任务，让系统按设备条件安排后台回顾检查。 */
    public static void schedule(Context context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(DailyMemoryWorker.class, 24, TimeUnit.HOURS)
                        .setInputData(new androidx.work.Data.Builder().putBoolean("daily", true).build()).build());
    }

    /** 定期任务触发时检查当天的回顾条件，按用户偏好处理通知并报告任务结果。 */
    @NonNull @Override public Result doWork() {
        Context context = getApplicationContext();
        Stores stores = Stores.get(context);
        boolean daily = getInputData().getBoolean("daily", false);
        if (!stores.preferences.getBoolean(Recalls.ENABLED, true)) {
            MemoryWidget.summary(context, "回顾已关闭");
            return Result.success();
        }
        if (!MemoryWidget.present(context) && !(daily && stores.preferences.getBoolean(Recalls.REMIND, false))) {
            return Result.success();
        }
        LocalDate now = LocalDate.now();
        var anniversaries = stores.recalls.today(now);
        int count = anniversaries.size();
        if (isStopped()) return Result.success();
        Photo featured = !anniversaries.isEmpty() ? anniversaries.get(0) : stores.review.group(Category.RECENT, now, 1, true)
                .stream().findFirst().orElseGet(() -> stores.review.group(Category.FAVORITES, now, 1, true)
                        .stream().findFirst().orElseGet(() -> stores.review.group(Category.ALL, now, 1, true).stream().findFirst().orElse(null)));
        String caption = featured == null ? "添加照片后，这里会每天更新" : anniversaries.isEmpty()
                ? featured.date().toString() + " · 最近拍摄" : ChronoUnit.YEARS.between(featured.date(), now) + " 年前的今天 · " + count + " 张回忆";
        MemoryWidget.feature(context, featured, caption);
        if (daily && count > 0) notifyOnce(context, stores, now, count);
        return Result.success();
    }

    /** 检查当天是否已经提醒，避免重复执行任务时再次打扰用户。 */
    private static void notifyOnce(Context context, Stores stores, LocalDate now, int count) {
        if (!stores.preferences.getBoolean(Recalls.ENABLED, true) || !stores.preferences.getBoolean(Recalls.REMIND, false)
                || now.toString().equals(stores.preferences.getString("last_recall_notice", ""))) return;
        stores.inbox.add(LocalInbox.RECALL, "今天的回忆", count + " 张往年今日照片，回到那天看看。",
                "timeline", "recall:" + now);
        stores.preferences.edit().putString("last_recall_notice", now.toString()).apply();
        if (stores.inbox.quietNow(java.time.LocalTime.now())) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        if (!notifications.areNotificationsEnabled()) return;
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "MemoFrame 回顾", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent openInbox = PendingIntent.getActivity(context, 92,
                new Intent(context, InboxActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        notifications.notify(91, new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_gallery).setContentTitle("MemoFrame")
                .setContentText("今天有 " + count + " 张往年回忆，点击查看。")
                .setContentIntent(openInbox)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build());
    }
}
