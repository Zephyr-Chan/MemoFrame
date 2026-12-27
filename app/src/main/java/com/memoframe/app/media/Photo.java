package com.memoframe.app.media;

import android.database.Cursor;
import android.net.Uri;
import java.io.File;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** 保存照片标识与拍摄信息，统一解析系统或本机文件的读取地址。 */
public record Photo(long id, String source, String kind, String privatePath, String name,
        long size, long taken, String timeSource, long modified, String bucket,
        boolean favorite, boolean reviewed, String access) {
    /** 将媒体来源转换成 Android 可读取的 Uri。 */
    public Uri uri(File files) {
        if (privatePath != null) return Uri.fromFile(new File(files, privatePath));
        return available() ? Uri.parse(source) : null;
    }

    /** 检查照片当前来源是否还可以读取。 */
    public boolean available() {
        return privatePath != null || "AVAILABLE".equals(access);
    }

    /** 格式化当前日期。 */
    public LocalDate date() {
        return Instant.ofEpochMilli(taken).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** 把游标当前行的列值转换成 Photo，游标移动和关闭由查询方管理。 */
    public static Photo read(Cursor c) {
        return new Photo(number(c, "id"), string(c, "source_uri"), string(c, "source_kind"),
                string(c, "private_path"), string(c, "display_name"), number(c, "size_bytes"),
                number(c, "captured_at"), string(c, "time_source"), number(c, "modified_at"),
                string(c, "bucket_name"), number(c, "favorite") != 0, number(c, "reviewed") != 0,
                string(c, "source_access"));
    }

    /** 按回退值处理空文字。 */
    private static String string(Cursor c, String column) {
        return c.getString(c.getColumnIndexOrThrow(column));
    }

    /** 将字段读作数值并处理缺失情况。 */
    private static long number(Cursor c, String column) {
        return c.getLong(c.getColumnIndexOrThrow(column));
    }
}
