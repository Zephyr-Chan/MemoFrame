package com.memoframe.app.media;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import com.memoframe.app.media.PhotoAccess.Scope;
import java.util.Arrays;
import java.util.TreeSet;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

/** 将媒体扫描结果写入本机索引，供图库和回顾查询。
 * One refresh per media type at a time. A partial grant can change without a new generation. */
public final class MediaIndex {
    private static final long INTERVAL_MS = 60_000L;
    private final Context app;
    private final SharedPreferences preferences;
    private final MediaLibrary photos;
    private final VideoStore videos;
    private final Object photoLock = new Object();
    private final Object videoLock = new Object();

    /** 初始化 MediaIndex，将应用上下文、preferences、照片集合、videos保存在实例中。 */
    public MediaIndex(Context app, SharedPreferences preferences, MediaLibrary photos, VideoStore videos) {
        this.app = app;
        this.preferences = preferences;
        this.photos = photos;
        this.videos = videos;
    }

    /** 用权限范围、强制刷新标记、媒体库版本和上次检查时间判断是否重新扫描。 */
    public boolean photosDue() {
        return System.currentTimeMillis() - preferences.getLong("last_media_scan_at", 0) > INTERVAL_MS;
    }

    /** 标记已有媒体索引需重新核对，让下一次刷新重新读取系统数据。 */
    public void invalidate() {
        invalidation().apply();
    }

    /** 判断相册范围是否发生变化。 */
    public void albumsChanged() {
        invalidation().putLong("album_rules_revision", System.currentTimeMillis()).apply();
    }

    /** 读取本轮索引的失效标记。 */
    private SharedPreferences.Editor invalidation() {
        return preferences.edit().remove("last_media_scan_at").remove("last_video_scan_at");
    }

    /** 在照片扫描锁内检查取消状态、用户可读范围和媒体库标记，决定复用本机索引还是重新扫描。 */
    public void photos(CancellationSignal signal) {
        photos(signal, ignored -> {}, false);
    }

    /** 持有扫描锁后重新核对授权范围与媒体库变化，只有已有索引无法覆盖本次请求时才重新扫描。 */
    public void photos(CancellationSignal signal, IntConsumer progress, boolean force) {
        synchronized (photoLock) {
            signal.throwIfCanceled();
            Scope scope = PhotoAccess.scope(app);
            refresh("media", scope.name(), scope, force, () -> {
                photos.checkPickerAccess();
                signal.throwIfCanceled();
            }, () -> photos.scan(signal, progress));
        }
    }

    /** 单独判断视频索引是否过期，扫描与照片共用判定原则，但更新时间戳各自保存。 */
    public void videos(CancellationSignal signal) {
        synchronized (videoLock) {
            String[] permissions = VideoStore.permissions();
            String scope = Arrays.stream(permissions).map(p -> Integer.toString(app.checkSelfPermission(p)))
                    .collect(Collectors.joining(":"));
            boolean full = app.checkSelfPermission(permissions[0]) == PackageManager.PERMISSION_GRANTED;
            // A denied or limited video grant always requires rechecking availability.
            refresh("video", scope, full ? Scope.FULL : Scope.NONE, !full,
                    videos::checkPicked, () -> videos.scan(signal));
        }
    }

    enum Refresh { SKIP, CHECK_PICKER, SCAN }

    /** 决定本次索引更新策略。 */
    static Refresh decide(Scope scope, boolean refreshRequired, boolean recent,
                          String signature, String previous) {
        if (refreshRequired || scope == Scope.SELECTED) return Refresh.SCAN;
        if (signature.isBlank()) return recent ? Refresh.SKIP : Refresh.SCAN;
        if (!signature.equals(previous)) return Refresh.SCAN;
        if (recent) return Refresh.SKIP;
        return scope == Scope.FULL ? Refresh.CHECK_PICKER : Refresh.SCAN;
    }

    /** 按照片或视频使用不同的键前缀，保存扫描版本、权限范围与检查时间供后续判定。 */
    private void refresh(String kind, String permission, Scope access, boolean force,
                         Runnable checkPicker, Runnable scan) {
        String prefix = "last_" + kind + "_";
        String scope = permission + ":" + preferences.getLong("album_rules_revision", 0);
        long last = preferences.getLong(prefix + "scan_at", 0);
        long age = System.currentTimeMillis() - last;
        boolean recent = "media".equals(kind) ? age <= INTERVAL_MS : age < INTERVAL_MS;
        boolean changed = !scope.equals(preferences.getString(prefix + "scan_scope", ""));
        String signature = signature();
        Refresh choice = decide(access, force || changed || last == 0, recent, signature,
                preferences.getString(prefix + "signature", ""));
        if (choice == Refresh.SKIP) return;
        checkPicker.run();
        if (choice == Refresh.SCAN) scan.run();
        preferences.edit().putLong(prefix + "scan_at", System.currentTimeMillis())
                .putString(prefix + "scan_scope", scope).putString(prefix + "signature", signature).apply();
    }

    /** 组合本轮媒体来源的变化信息，用于下次判断索引是否过期。 */
    private String signature() {
        try {
            StringBuilder value = new StringBuilder();
            for (String volume : new TreeSet<>(MediaStore.getExternalVolumeNames(app))) {
                String version = MediaStore.getVersion(app, volume);
                if (version == null) return "";
                value.append(volume).append(':').append(version).append(':')
                        .append(MediaStore.getGeneration(app, volume)).append(';');
            }
            return value.toString();
        } catch (RuntimeException unavailable) {
            // Some system providers lack generation information. Use the timed refresh instead.
            return "";
        }
    }
}
