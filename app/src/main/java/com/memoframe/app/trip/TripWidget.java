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

/** 将行程摘要绑定到桌面组件，点击后回到对应行程。 */
public final class TripWidget extends AppWidgetProvider {
    public static final String ACTION_REFRESH = "com.memoframe.app.trip.REFRESH_WIDGET";

    /** 从系统广播中读取事件类型，按接收目标分派更新。 */
    @Override public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        if (ACTION_REFRESH.equals(intent.getAction())) update(context);
    }

    /** 系统要求刷新小组件时转到 update，让所有已放置的实例读取同一份新数据。 */
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) { update(context); }

    /** 重新同步当前内容。 */
    public static void refresh(Context context) {
        context.sendBroadcast(new Intent(ACTION_REFRESH).setPackage(context.getPackageName()));
    }

    /** 取得系统已放置的组件编号，查询行程摘要并通过 RemoteViews 同步文字与跳转入口。 */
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
