package com.memoframe.app.revisit;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.widget.RemoteViews;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import com.memoframe.app.R;
import com.memoframe.app.ui.RecallActivity;

public final class MemoryWidget extends AppWidgetProvider {
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        summary(context, "打开拾忆查看回顾");
        refresh(context);
    }

    public static PendingIntent target(Context context) {
        return PendingIntent.getActivity(context, 0, RecallActivity.open(context, "today"),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    public static void summary(Context context, String message) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName provider = new ComponentName(context, MemoryWidget.class);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_memory);
        views.setTextViewText(R.id.widget_status, message);
        views.setOnClickPendingIntent(R.id.widget_root, target(context));
        manager.updateAppWidget(provider, views);
    }

    public static boolean present(Context context) {
        return AppWidgetManager.getInstance(context).getAppWidgetIds(new ComponentName(context, MemoryWidget.class)).length != 0;
    }

    public static void refresh(Context context) {
        if (!present(context)) return;
        summary(context, "打开拾忆查看回顾");
        WorkManager.getInstance(context).enqueueUniqueWork("memory-widget-refresh", ExistingWorkPolicy.REPLACE,
                new OneTimeWorkRequest.Builder(DailyMemoryWorker.class).build());
    }
}
