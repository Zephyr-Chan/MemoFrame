package com.memoframe.app.trip;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.widget.RemoteViews;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.ui.TripActivity;

public final class TripWidget extends AppWidgetProvider {
    public static final String ACTION_REFRESH = "com.memoframe.app.trip.REFRESH_WIDGET";

    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) update(context);
    }

    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { update(context); }

    public static void refresh(Context context) {
        context.sendBroadcast(new Intent(ACTION_REFRESH).setPackage(context.getPackageName()));
    }

    private static void update(Context context) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName provider = new ComponentName(context, TripWidget.class);
        int[] ids = manager.getAppWidgetIds(provider);
        if (ids.length == 0) return;
        String summary = "创建行程，整理途中的照片和路线";
        try {
            var trips = Stores.get(context).trips.manual();
            if (!trips.isEmpty()) {
                var latest = trips.get(0);
                summary = latest.title() + " · " + latest.photoCount() + " 张照片 · " + latest.pointCount() + " 个路线点";
            }
        } catch (RuntimeException unavailable) {
            summary = "打开拾忆查看行程";
        }
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_trip);
        views.setTextViewText(R.id.trip_widget_status, summary);
        Intent open = new Intent(context, TripActivity.class);
        PendingIntent pending = PendingIntent.getActivity(context, 73, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.trip_widget_root, pending);
        manager.updateAppWidget(provider, views);
    }
}
