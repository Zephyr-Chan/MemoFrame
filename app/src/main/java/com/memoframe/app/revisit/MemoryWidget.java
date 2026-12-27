package com.memoframe.app.revisit;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.widget.RemoteViews;
import androidx.work.ExistingWorkPolicy;
import androidx.work.OneTimeWorkRequest;
import androidx.work.WorkManager;
import com.memoframe.app.R;
import com.memoframe.app.ui.RecallActivity;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;

/** 通过桌面组件展示记忆摘要并提供返回应用的入口。 */
public final class MemoryWidget extends AppWidgetProvider {
    /** 逐个刷新桌面小组件，按系统提供的组件编号分别绑定内容和点击目标。 */
    @Override public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        summary(context, "正在为你挑选一张照片…");
        refresh(context);
    }

    /** 为组件构造打开回忆页的 Intent，点击桌面卡片后直接回到对应内容。 */
    public static PendingIntent target(Context context) {
        return target(context, -1);
    }

    /** 为组件构造打开回忆页的 Intent，点击桌面卡片后直接回到对应内容。 */
    private static PendingIntent target(Context context, long photoId) {
        android.content.Intent intent = RecallActivity.open(context, "today");
        if (photoId > 0) intent.putExtra("ids", new long[]{photoId});
        int request = photoId > 0 ? (int) (photoId ^ (photoId >>> 32)) : 0;
        return PendingIntent.getActivity(context, request, intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** 生成桌面组件的简短摘要。 */
    public static void summary(Context context, String message) {
        update(context, null, message);
    }

    /** 挑选适合展示在桌面组件中的内容。 */
    public static void feature(Context context, Photo photo, String message) {
        update(context, photo, message);
    }

    /** 取得系统里已经放置的桌面组件编号，逐个更新照片、文案和点击目标。 */
    private static void update(Context context, Photo photo, String message) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        ComponentName provider = new ComponentName(context, MemoryWidget.class);
        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_memory);
        views.setTextViewText(R.id.widget_title, "今日精选");
        views.setTextViewText(R.id.widget_status, message);
        Bitmap image = null;
        if (photo == null) {
            views.setViewVisibility(R.id.widget_photo, android.view.View.GONE);
            views.setOnClickPendingIntent(R.id.widget_root, target(context));
        } else {
            views.setViewVisibility(R.id.widget_photo, android.view.View.VISIBLE);
            try {
                image = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 420);
                views.setImageViewBitmap(R.id.widget_photo, image);
            } catch (Exception unavailable) {
                views.setViewVisibility(R.id.widget_photo, android.view.View.GONE);
            }
            views.setOnClickPendingIntent(R.id.widget_root, target(context, photo.id()));
        }
        manager.updateAppWidget(provider, views);
        if (image != null) image.recycle();
    }

    /** 把摘要内容绑定到桌面组件。 */
    public static boolean present(Context context) {
        return AppWidgetManager.getInstance(context).getAppWidgetIds(new ComponentName(context, MemoryWidget.class)).length != 0;
    }

    /** 设备桌面可能放置多个回忆组件，先向系统取出这些组件的编号，再按编号逐一提交更新。 */
    public static void refresh(Context context) {
        if (!present(context)) return;
        summary(context, "打开拾忆查看回顾");
        WorkManager.getInstance(context).enqueueUniqueWork("memory-widget-refresh", ExistingWorkPolicy.REPLACE,
                new OneTimeWorkRequest.Builder(DailyMemoryWorker.class).build());
    }
}
