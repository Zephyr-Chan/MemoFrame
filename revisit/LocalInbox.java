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

/** Small persistent inbox for events that already happen on this device. */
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

    public LocalInbox(Context context) {
        preferences = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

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

    public List<Notice> list() {
        synchronized (LOCK) { return Collections.unmodifiableList(read()); }
    }

    public int unreadCount() {
        synchronized (LOCK) { return (int) read().stream().filter(item -> !item.read()).count(); }
    }

    public void markRead(String id) {
        updateRead(id, true);
    }

    public void markAllRead() {
        synchronized (LOCK) {
            List<Notice> result = new ArrayList<>();
            for (Notice item : read()) result.add(new Notice(item.id(), item.category(), item.title(), item.body(),
                    item.createdAt(), true, item.destination(), item.dedupeKey()));
            write(result);
        }
    }

    public void clear() {
        synchronized (LOCK) { preferences.edit().remove(ITEMS).apply(); }
    }

    public boolean enabled(String category) {
        return preferences.getBoolean("enabled_" + category, true);
    }

    public void setEnabled(String category, boolean enabled) {
        preferences.edit().putBoolean("enabled_" + category, enabled).apply();
    }

    public int quietStart() { return preferences.getInt("quiet_start", -1); }
    public int quietEnd() { return preferences.getInt("quiet_end", -1); }

    public void setQuietHours(int startMinute, int endMinute) {
        preferences.edit().putInt("quiet_start", startMinute).putInt("quiet_end", endMinute).apply();
    }

    public void clearQuietHours() {
        preferences.edit().remove("quiet_start").remove("quiet_end").apply();
    }

    public boolean quietNow(java.time.LocalTime time) {
        int start = quietStart(), end = quietEnd();
        if (start < 0 || end < 0 || start == end) return false;
        int now = time.getHour() * 60 + time.getMinute();
        return start < end ? now >= start && now < end : now >= start || now < end;
    }

    private void updateRead(String id, boolean isRead) {
        synchronized (LOCK) {
            List<Notice> result = new ArrayList<>();
            for (Notice item : read()) result.add(item.id().equals(id)
                    ? new Notice(item.id(), item.category(), item.title(), item.body(), item.createdAt(), isRead,
                    item.destination(), item.dedupeKey()) : item);
            write(result);
        }
    }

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
