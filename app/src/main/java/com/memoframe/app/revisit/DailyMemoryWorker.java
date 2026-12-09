package com.memoframe.app.revisit;

import android.Manifest;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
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
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;

public final class DailyMemoryWorker extends Worker {
    private static final String WORK = "daily-memory";
    private static final String CHANNEL = "memory-recalls";

    public DailyMemoryWorker(@NonNull Context context, @NonNull WorkerParameters parameters) {
        super(context, parameters);
    }

    public static void schedule(Context context) {
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(DailyMemoryWorker.class, 24, TimeUnit.HOURS)
                        .setInputData(new androidx.work.Data.Builder().putBoolean("daily", true).build()).build());
    }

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
        int count = stores.recalls.today(now).size();
        if (isStopped()) return Result.success();
        MemoryWidget.summary(context, count == 0 ? "今天暂无往年回忆" : "今天有 " + count + " 张往年照片");
        if (daily && count > 0) notifyOnce(context, stores, now);
        return Result.success();
    }

    private static void notifyOnce(Context context, Stores stores, LocalDate now) {
        if (!stores.preferences.getBoolean(Recalls.ENABLED, true) || !stores.preferences.getBoolean(Recalls.REMIND, false)
                || now.toString().equals(stores.preferences.getString("last_recall_notice", ""))) return;
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) return;
        NotificationManager notifications = context.getSystemService(NotificationManager.class);
        if (!notifications.areNotificationsEnabled()) return;
        notifications.createNotificationChannel(new NotificationChannel(CHANNEL, "拾忆回顾", NotificationManager.IMPORTANCE_DEFAULT));
        notifications.notify(91, new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.ic_menu_gallery).setContentTitle("拾忆")
                .setContentText("今天有一段往年回忆，点击查看。").setContentIntent(MemoryWidget.target(context))
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setAutoCancel(true).build());
        stores.preferences.edit().putString("last_recall_notice", now.toString()).apply();
    }
}
