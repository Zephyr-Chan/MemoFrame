package com.memoframe.app.trip;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import androidx.core.content.ContextCompat;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.ui.TripActivity;
import java.util.List;

/** 在用户开启路线记录后收集定位点，结束时停止监听。
 * Explicitly started, user-visible location recording for one selected trip. */
public final class TripTrackingService extends Service implements LocationListener {
    public static final String ACTION_START = "com.memoframe.app.trip.START_TRACKING";
    public static final String ACTION_STOP = "com.memoframe.app.trip.STOP_TRACKING";
    public static final String EXTRA_TRIP_ID = "trip_id";
    public static final String PREFS = "trip_tracking";
    public static final String ACTIVE_ID = "active_trip_id";
    private static final String CHANNEL = "trip_tracking";
    private static final int NOTIFICATION = 5208;

    private LocationManager locations;
    private long trip;
    private long lastAt;
    private Location last;

    /** 检查当前路线采集状态。 */
    public static boolean active(Context context, long trip) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(ACTIVE_ID, 0) == trip;
    }

    /** 保存本次记录的行程编号，再用前台服务指令发起采集，让持续收到的定位能关联到同一次出行。 */
    public static void start(Context context, long trip) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(ACTIVE_ID, trip).apply();
        Intent intent = new Intent(context, TripTrackingService.class).setAction(ACTION_START).putExtra(EXTRA_TRIP_ID, trip);
        ContextCompat.startForegroundService(context, intent);
    }

    /** 清除正在记录的行程标识，并向轨迹服务发送停止指令。 */
    public static void stop(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ACTIVE_ID).apply();
        Intent intent = new Intent(context, TripTrackingService.class).setAction(ACTION_STOP);
        context.startService(intent);
    }

    /** 取得系统定位服务，为用户主动开启行程轨迹准备位置监听。 */
    @Override public void onCreate() {
        super.onCreate();
        locations = (LocationManager) getSystemService(LOCATION_SERVICE);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "行程路线记录", NotificationManager.IMPORTANCE_LOW));
    }

    /** 区分开始与停止采集的请求，先确认行程和定位条件，再更新前台路线记录。选择通过偏好文件保存，下次打开可重新读取。 */
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || ACTION_STOP.equals(intent.getAction())) {
            finishTracking();
            return START_NOT_STICKY;
        }
        long requested = intent.getLongExtra(EXTRA_TRIP_ID, 0);
        if (requested <= 0) { stopSelf(); return START_NOT_STICKY; }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            stopSelf();
            return START_NOT_STICKY;
        }
        trip = requested;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putLong(ACTIVE_ID, trip).apply();
        startForeground(NOTIFICATION, notification(), android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
        locations.removeUpdates(this);
        if (!requestUpdates()) {
            finishTracking();
            return START_NOT_STICKY;
        }
        TripWidget.refresh(this);
        return START_NOT_STICKY;
    }

    /** 为正在记录的路线创建持续可见的通知，点击可回到对应行程。 */
    private Notification notification() {
        Intent open = new Intent(this, TripActivity.class).putExtra(EXTRA_TRIP_ID, trip);
        PendingIntent tap = PendingIntent.getActivity(this, 74, open, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 75,
                new Intent(this, TripTrackingService.class).setAction(ACTION_STOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        String title = "正在记录行程路线";
        try { title = Stores.get(this).trips.get(trip).title(); }
        catch (RuntimeException ignored) { }
        return new Notification.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_memory)
                .setContentTitle(title).setContentText("位置仅用于保存本次行程轨迹")
                .setContentIntent(tap).setOngoing(true).addAction(0, "结束记录", stop).build();
    }

    /** 用户开启路线记录后注册定位监听，将位置变更交给服务处理。相册授权可能在两次访问之间被收回，因此读取时仍要处理权限异常。 */
    private boolean requestUpdates() {
        boolean requested = false;
        try {
            List<String> providers = locations.getProviders(true);
            for (String provider : providers) {
                if (!LocationManager.GPS_PROVIDER.equals(provider) && !LocationManager.NETWORK_PROVIDER.equals(provider)) continue;
                if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED
                        && ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) break;
                locations.requestLocationUpdates(provider, 60_000, 25, this, Looper.getMainLooper());
                requested = true;
                Location recent = locations.getLastKnownLocation(provider);
                if (recent != null && System.currentTimeMillis() - recent.getTime() < 2 * 60_000L) accept(recent);
            }
        } catch (SecurityException | IllegalArgumentException providerUnavailable) {
            return false;
        }
        return requested;
    }

    /** 把本次定位交给 accept 检查，轨迹采样规则集中在该方法中。 */
    @Override public void onLocationChanged(Location location) { accept(location); }

    /** 检查新的定位时间和精度，并与已接收的路线点比较，减少静止时重复写入。 */
    private void accept(Location location) {
        if (location == null || !Double.isFinite(location.getLatitude()) || !Double.isFinite(location.getLongitude())) return;
        long time = location.getTime() > 0 ? location.getTime() : System.currentTimeMillis();
        if (last != null && time - lastAt < 60_000 && location.distanceTo(last) < 25) return;
        last = new Location(location);
        lastAt = time;
        float accuracy = location.hasAccuracy() ? location.getAccuracy() : 0;
        Stores.get(this).io.execute(() -> {
            if (Stores.get(this).trips.recordPoint(trip, location.getLatitude(), location.getLongitude(), accuracy, time) > 0) {
                TripWidget.refresh(this);
            }
        });
    }

    /** 结束路线采集，注销定位监听并退出前台服务状态。 */
    private void finishTracking() {
        if (locations != null) locations.removeUpdates(this);
        if (trip > 0 && getSharedPreferences(PREFS, MODE_PRIVATE).getLong(ACTIVE_ID, 0) == trip) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(ACTIVE_ID).apply();
        }
        trip = 0;
        last = null;
        stopForeground(STOP_FOREGROUND_REMOVE);
        stopSelf();
        TripWidget.refresh(this);
    }

    /** 服务结束前注销位置监听并收尾轨迹状态，避免继续消耗电量。 */
    @Override public void onDestroy() {
        if (locations != null) locations.removeUpdates(this);
        if (trip > 0 && getSharedPreferences(PREFS, MODE_PRIVATE).getLong(ACTIVE_ID, 0) == trip) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(ACTIVE_ID).apply();
        }
        super.onDestroy();
    }

    /** 定位来源的状态通知不写轨迹点，只有收到实际位置时才记录。 */
    @Override public void onProviderEnabled(String provider) { }
    /** 定位来源的状态通知不写轨迹点，只有收到实际位置时才记录。 */
    @Override public void onProviderDisabled(String provider) { }
    /** 定位来源的状态通知不写轨迹点，只有收到实际位置时才记录。 */
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    /** 返回 null 表示服务采用启动指令通信，不提供页面绑定接口。 */
    @Override public IBinder onBind(Intent intent) { return null; }
}
