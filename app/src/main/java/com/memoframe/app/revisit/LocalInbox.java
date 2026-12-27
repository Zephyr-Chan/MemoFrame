package com.memoframe.app.revisit;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** 维护设备上的提醒列表、未读数和已读标记。
 * Small persistent inbox for events that already happen on this device. */
public final class LocalInbox {
    public static final String RECALL = "recall";
    public static final String CREATION = "creation";
    public static final String LOCATION = "location";
    private static final String PREFS = "local_inbox";
    private static final String ITEMS = "items";
    private static final Object LOCK = new Object();
    private static final int LIMIT = 100;
    private final SharedPreferences preferences;

    public record Notice(String id, String category, String title, String body, long createdAt,
                         boolean read, String destination, String dedupeKey) {}

    /** 从传入的页面取得应用上下文，供 LocalInbox 后续访问系统资源。 */
    public LocalInbox(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** 先检查这一类提醒是否启用，再在同一个锁内读取旧提醒、加入新消息并保存。 */
    public Notice add(String category, String title, String body, String destination, String dedupeKey) {
        if (!enabled(category)) return null;
        synchronized (LOCK) {
            List<Notice> items = read();
            for (Notice item : items) if (dedupeKey.equals(item.dedupeKey())) return item;
            Notice added = new Notice(UUID.randomUUID().toString(), category, title, body,
                    System.currentTimeMillis(), false, destination, dedupeKey);
            items.add(0, added);
            if (items.size() > LIMIT) items = new ArrayList<>(items.subList(0, LIMIT));
            write(items);
            return added;
        }
    }

    /** 构建当前数据对应的列表。 */
    public List<Notice> list() {
        synchronized (LOCK) { return Collections.unmodifiableList(read()); }
    }

    /** 只统计还没标成已读的提醒，供个人中心更新未读角标。 */
    public int unreadCount() {
        synchronized (LOCK) { return (int) read().stream().filter(item -> !item.read()).count(); }
    }

    /** 把指定提醒的状态改为已读。 */
    public void markRead(String id) {
        updateRead(id, true);
    }

    /** 把当前收件箱的未读提醒统一标记为已读。 */
    public void markAllRead() {
        synchronized (LOCK) {
            List<Notice> result = new ArrayList<>();
            for (Notice item : read()) result.add(new Notice(item.id(), item.category(), item.title(), item.body(),
                    item.createdAt(), true, item.destination(), item.dedupeKey()));
            write(result);
        }
    }

    /** 在提醒列表的同步锁内移除本机收件箱内容。 */
    public void clear() {
        synchronized (LOCK) { preferences.edit().remove(ITEMS).apply(); }
    }

    /** 从保存的偏好中判断该选项是否打开。 */
    public boolean enabled(String category) {
        return preferences.getBoolean("enabled_" + category, true);
    }

    /** 将用户选择的开关状态保存到本机。 */
    public void setEnabled(String category, boolean enabled) {
        preferences.edit().putBoolean("enabled_" + category, enabled).apply();
    }

    /** 读取免打扰开始时刻。 */
    public int quietStart() { return preferences.getInt("quiet_start", -1); }
    /** 读取免打扰结束时刻。 */
    public int quietEnd() { return preferences.getInt("quiet_end", -1); }

    /** 保存提醒静默时段的起止时间。 */
    public void setQuietHours(int startMinute, int endMinute) {
        preferences.edit().putInt("quiet_start", startMinute).putInt("quiet_end", endMinute).apply();
    }

    /** 移除已有的静默时段配置。 */
    public void clearQuietHours() {
        preferences.edit().remove("quiet_start").remove("quiet_end").apply();
    }

    /** 用当前本地时间和免打扰边界判断是否应暂停提醒。 */
    public boolean quietNow(java.time.LocalTime time) {
        int start = quietStart(), end = quietEnd();
        if (start < 0 || end < 0 || start == end) return false;
        int now = time.getHour() * 60 + time.getMinute();
        return start < end ? now >= start && now < end : now >= start || now < end;
    }

    /** 按传入编号修改指定提醒的已读状态，全量操作也沿用这个入口。 */
    private void updateRead(String id, boolean isRead) {
        synchronized (LOCK) {
            List<Notice> result = new ArrayList<>();
            for (Notice item : read()) result.add(item.id().equals(id)
                    ? new Notice(item.id(), item.category(), item.title(), item.body(), item.createdAt(), isRead,
                    item.destination(), item.dedupeKey()) : item);
            write(result);
        }
    }

    /** 从 JSON 中取出 LocalInbox 的持久化字段，按保存时的结构重新建立对象。 */
    private List<Notice> read() {
        List<Notice> result = new ArrayList<>();
        JSONArray items;
        try { items = new JSONArray(preferences.getString(ITEMS, "[]")); }
        catch (JSONException invalid) { return result; }
        for (int i = 0; i < items.length(); i++) {
            JSONObject row = items.optJSONObject(i);
            if (row == null) continue;
            result.add(new Notice(row.optString("id"), row.optString("category"), row.optString("title"),
                    row.optString("body"), row.optLong("createdAt"), row.optBoolean("read"),
                    row.optString("destination"), row.optString("dedupeKey")));
        }
        return result;
    }

    /** 将每条提醒编码为 JSON 并合成数组，写回偏好文件以便离开页面后保留状态。 */
    private void write(List<Notice> items) {
        JSONArray rows = new JSONArray();
        for (Notice item : items) {
            JSONObject row = new JSONObject();
            try {
                row.put("id", item.id());
                row.put("category", item.category());
                row.put("title", item.title());
                row.put("body", item.body());
                row.put("createdAt", item.createdAt());
                row.put("read", item.read());
                row.put("destination", item.destination());
                row.put("dedupeKey", item.dedupeKey());
                rows.put(row);
            } catch (JSONException ignored) { }
        }
        preferences.edit().putString(ITEMS, rows.toString()).apply();
    }
}
