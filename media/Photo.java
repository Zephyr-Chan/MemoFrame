package com.memoframe.app.media;

import android.database.Cursor;
import android.net.Uri;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public record Photo(long id, String source, String kind, String privatePath, String name,
        long size, long taken, String timeSource, long modified, String bucket,
        boolean favorite, boolean reviewed, String access) {
    public Uri uri(File files) {
        if (privatePath != null) return Uri.fromFile(new File(files, privatePath));
        return available() ? Uri.parse(source) : null;
    }

    public boolean available() {
        return privatePath != null || "AVAILABLE".equals(access);
    }

    public LocalDate date() {
        return Instant.ofEpochMilli(taken).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    public static Photo read(Cursor c) {
        return new Photo(number(c, "id"), string(c, "source_uri"), string(c, "source_kind"),
                string(c, "private_path"), string(c, "display_name"), number(c, "size_bytes"),
                number(c, "captured_at"), string(c, "time_source"), number(c, "modified_at"),
                string(c, "bucket_name"), number(c, "favorite") != 0, number(c, "reviewed") != 0,
                string(c, "source_access"));
    }

    private static String string(Cursor c, String column) {
        return c.getString(c.getColumnIndexOrThrow(column));
    }

    private static long number(Cursor c, String column) {
        return c.getLong(c.getColumnIndexOrThrow(column));
    }
}
