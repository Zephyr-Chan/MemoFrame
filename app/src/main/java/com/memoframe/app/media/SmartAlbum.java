package com.memoframe.app.media;

import android.content.SharedPreferences;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import org.json.JSONException;
import org.json.JSONObject;

/** A saved query. The photo IDs and files stay in the library. */
public record SmartAlbum(String filter, LocalDate date, String query) {
    public void save(SharedPreferences prefs, String name) {
        if (name.trim().isEmpty() || prefs.contains(name.trim())) {
            throw new IllegalArgumentException("请输入未使用的相册名称");
        }
        try {
            JSONObject rule = new JSONObject().put("filter", filter).put("query", query);
            if (date != null) rule.put("date", date.toString());
            prefs.edit().putString(name.trim(), rule.toString()).apply();
        } catch (JSONException error) {
            throw new IllegalArgumentException("相册条件无法保存", error);
        }
    }

    public static SmartAlbum read(SharedPreferences prefs, String name) {
        try {
            JSONObject rule = new JSONObject(prefs.getString(name, "{}"));
            return new SmartAlbum(rule.getString("filter"),
                    rule.has("date") ? LocalDate.parse(rule.getString("date")) : null, rule.getString("query"));
        } catch (JSONException | DateTimeParseException error) {
            throw new IllegalArgumentException("无法读取此相册的筛选条件", error);
        }
    }
}
