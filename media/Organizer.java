package com.memoframe.app.media;

import android.database.DatabaseUtils;
import com.memoframe.app.data.MemoryDb;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;

public final class Organizer {
    private final MemoryDb db;
    private final String filter, query;

    public Organizer(MemoryDb db) { this(db, "", ""); }
    public Organizer(MemoryDb db, String filter, String query) {
        this.db = db;
        this.filter = filter == null ? "" : filter;
        this.query = query == null ? "" : query;
    }

    private String where(java.util.List<String> args) {
        return MediaLibrary.VISIBLE + MediaLibrary.filters(filter, null, query, false, args);
    }

    public java.util.List<YearMonth> months() {
        var args = new java.util.ArrayList<String>();
        var result = new java.util.ArrayList<YearMonth>();
        String sql = "SELECT DISTINCT strftime('%Y-%m',a.captured_at/1000,'unixepoch','localtime') AS m"
                + " FROM media_asset a WHERE " + where(args) + " ORDER BY m DESC";
        try (var c = db.getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            while (c.moveToNext()) if (!c.isNull(0)) result.add(YearMonth.parse(c.getString(0)));
        }
        return result;
    }

    public java.util.List<Integer> years() {
        java.util.List<Integer> result = new java.util.ArrayList<>();
        for (YearMonth month : months()) if (!result.contains(month.getYear())) result.add(month.getYear());
        return result;
    }

    public record Day(long cover, String source, String file, int count) {}
    public record Month(long cover, String source, String file, int count) {}
    public record Totals(long total, long viewed, long favorite, long pending, long pendingBytes,
                         long trashed, long trashBytes, long demos) {}

    public YearMonth latestMonth() {
        var args = new java.util.ArrayList<String>();
        long time = DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT coalesce(max(a.captured_at),0) FROM media_asset a WHERE " + where(args), args.toArray(new String[0]));
        return time <= 0 ? YearMonth.now() : YearMonth.from(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));
    }

    public Map<LocalDate, Day> calendar(YearMonth month) {
        Map<LocalDate, Day> days = new HashMap<>();
        ZoneId zone = ZoneId.systemDefault();
        long start = month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant().toEpochMilli();
        // Derive covers and counts from exactly the same date interval as the gallery query.
        var args = new java.util.ArrayList<String>();
        String sql = "SELECT a.id,a.source_uri,a.private_path,a.captured_at FROM media_asset a WHERE "
                + where(args) + " AND a.captured_at>=? AND a.captured_at<? ORDER BY a.captured_at DESC,a.id DESC";
        args.add(Long.toString(start));
        args.add(Long.toString(end));
        try (var c = db.getReadableDatabase().rawQuery(sql,args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                LocalDate day = Instant.ofEpochMilli(c.getLong(3)).atZone(zone).toLocalDate();
                Day first = days.get(day);
                days.put(day, first == null ? new Day(c.getLong(0),c.getString(1),c.getString(2),1)
                        : new Day(first.cover,first.source,first.file,first.count + 1));
            }
        }
        return days;
    }

    public Map<YearMonth, Month> year(int year) {
        Map<YearMonth, Month> months = new HashMap<>();
        ZoneId zone = ZoneId.systemDefault();
        long start = java.time.LocalDate.of(year, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli();
        long end = java.time.LocalDate.of(year + 1, 1, 1).atStartOfDay(zone).toInstant().toEpochMilli();
        var args = new java.util.ArrayList<String>();
        String sql = "SELECT a.id,a.source_uri,a.private_path,a.captured_at FROM media_asset a WHERE "
                + where(args) + " AND a.captured_at>=? AND a.captured_at<? ORDER BY a.captured_at DESC,a.id DESC";
        args.add(Long.toString(start));
        args.add(Long.toString(end));
        try (var c = db.getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                YearMonth month = YearMonth.from(Instant.ofEpochMilli(c.getLong(3)).atZone(zone));
                Month first = months.get(month);
                months.put(month, first == null ? new Month(c.getLong(0), c.getString(1), c.getString(2), 1)
                        : new Month(first.cover(), first.source(), first.file(), first.count() + 1));
            }
        }
        return months;
    }

    public Totals totals(boolean video) {
        String base = video ? "SELECT (available=1 AND NOT EXISTS(SELECT 1 FROM album_exclusion e WHERE e.album_key=video_asset.album_key)) AS active,viewed_at AS seen,favorite,pending_at AS queued,"
                + "trashed AS gone,size_bytes,source='DEMO' AS demo FROM video_asset"
                : "SELECT " + MediaLibrary.VISIBLE + " AS active,a.last_viewed_at AS seen,a.favorite AS favorite,"
                + "q.staged_at AS queued,a.source_access='TRASHED' AS gone,a.size_bytes AS size_bytes,"
                + "a.private_path LIKE 'assets/demo-v1/%' AS demo FROM media_asset a LEFT JOIN cleanup_queue q ON q.asset_id=a.id";
        String sql = "WITH items AS (" + base + ") SELECT sum(active AND NOT gone),"
                + "sum(active AND NOT gone AND seen>0),sum(active AND NOT gone AND favorite),"
                + "sum(queued>0 AND NOT gone),sum(CASE WHEN queued>0 AND NOT gone THEN size_bytes ELSE 0 END),"
                + "sum(gone),sum(CASE WHEN gone THEN size_bytes ELSE 0 END),sum(active AND NOT gone AND demo) FROM items";
        try (var c = db.getReadableDatabase().rawQuery(sql,null)) {
            c.moveToFirst();
            return new Totals(c.getLong(0),c.getLong(1),c.getLong(2),c.getLong(3),c.getLong(4),c.getLong(5),
                    c.getLong(6),c.getLong(7));
        }
    }
}
