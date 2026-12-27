package com.memoframe.app.memory;

import android.database.Cursor;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/** 用事件标识、日期和文字描述一段记忆。 */
public record MemoryEvent(long id, String title, String description, String tags, long start, long end,
                          long cover, boolean hidden) {
    /** 把当前事件的时间范围整理成可读日期。 */
    public LocalDate date() {
        return Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    /** 把游标当前行的列值转换成 MemoryEvent，游标移动和关闭由查询方管理。 */
    public static MemoryEvent read(Cursor c) {
        return new MemoryEvent(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4),
                c.getLong(5), c.getLong(6), c.getInt(7) != 0);
    }
}
