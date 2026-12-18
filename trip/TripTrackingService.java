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
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Looper;
import androidx.core.content.ContextCompat;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.ui.TripActivity;
import java.util.List;

/** Explicitly started, user-visible location recording for one selected trip. */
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

    public static boolean active(Context context, long trip) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getLong(ACTIVE_ID, 0) == trip;
    }

    public static void start(Context context, long trip) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putLong(ACTIVE_ID, trip).apply();
        Intent intent = new Intent(context, TripTrackingService.class).setAction(ACTION_START).putExtra(EXTRA_TRIP_ID, trip);
        ContextCompat.startForegroundService(context, intent);
    }

    public static void stop(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(ACTIVE_ID).apply();
        Intent intent = new Intent(context, TripTrackingService.class).setAction(ACTION_STOP);
        context.startService(intent);
    }

    @Override public void onCreate() {
        super.onCreate();
        locations = (LocationManager) getSystemService(LOCATION_SERVICE);
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "行程路线记录", NotificationManager.IMPORTANCE_LOW));
    }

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

    @Override public void onLocationChanged(Location location) { accept(location); }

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

    @Override public void onDestroy() {
        if (locations != null) locations.removeUpdates(this);
        if (trip > 0 && getSharedPreferences(PREFS, MODE_PRIVATE).getLong(ACTIVE_ID, 0) == trip) {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(ACTIVE_ID).apply();
        }
        super.onDestroy();
    }

    @Override public void onProviderEnabled(String provider) { }
    @Override public void onProviderDisabled(String provider) { }
    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    @Override public IBinder onBind(Intent intent) { return null; }
}
