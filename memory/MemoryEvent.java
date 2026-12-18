package com.memoframe.app.memory;

import android.database.Cursor;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

public record MemoryEvent(long id, String title, String description, String tags, long start, long end,
                          long cover, boolean hidden) {
    public LocalDate date() {
        return Instant.ofEpochMilli(start).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    public static MemoryEvent read(Cursor c) {
        return new MemoryEvent(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), c.getLong(4),
                c.getLong(5), c.getLong(6), c.getInt(7) != 0);
    }
}
