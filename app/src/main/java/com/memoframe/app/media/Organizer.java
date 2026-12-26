package com.memoframe.app.media;

import android.database.DatabaseUtils;
import com.memoframe.app.data.MemoryDb;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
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

    public Organizer filtered(String filter, String query) {
        return new Organizer(db, filter, query);
    }

    private String where(List<String> args) {
        return MediaLibrary.VISIBLE + MediaLibrary.filters(filter, null, query, false, args);
    }

    public List<YearMonth> months() {
        var args = new ArrayList<String>();
        var result = new ArrayList<YearMonth>();
        String sql = "SELECT DISTINCT strftime('%Y-%m',a.captured_at/1000,'unixepoch','localtime') AS m"
                + " FROM media_asset a WHERE " + where(args) + " ORDER BY m DESC";
        try (var c = db.getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            while (c.moveToNext()) if (!c.isNull(0)) result.add(YearMonth.parse(c.getString(0)));
        }
        return result;
    }

    public List<Integer> years() {
        List<Integer> result = new ArrayList<>();
        for (YearMonth month : months()) if (!result.contains(month.getYear())) result.add(month.getYear());
        return result;
    }

    public record Period(long cover, String source, String file, int count) {}
    public record Totals(long total, long viewed, long favorite, long pending, long pendingBytes,
                         long trashed, long trashBytes, long demos) {}

    public YearMonth latestMonth() {
        var args = new ArrayList<String>();
        long time = DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT coalesce(max(a.captured_at),0) FROM media_asset a WHERE " + where(args), args.toArray(new String[0]));
        return time <= 0 ? YearMonth.now() : YearMonth.from(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));
    }

    public Map<LocalDate, Period> calendar(YearMonth month) {
        return periods(month.atDay(1), month.plusMonths(1).atDay(1), Function.identity());
    }

    public Map<YearMonth, Period> year(int year) {
        LocalDate start = LocalDate.of(year, 1, 1);
        return periods(start, start.plusYears(1), YearMonth::from);
    }

    // Both views use local midnight boundaries and the same newest-first cover rule.
    private <K> Map<K, Period> periods(LocalDate start, LocalDate end, Function<LocalDate, K> group) {
        Map<K, Period> result = new HashMap<>();
        ZoneId zone = ZoneId.systemDefault();
        var args = new ArrayList<String>();
        String sql = "SELECT a.id,a.source_uri,a.private_path,a.captured_at FROM media_asset a WHERE "
                + where(args) + " AND a.captured_at>=? AND a.captured_at<? ORDER BY a.captured_at DESC,a.id DESC";
        args.add(Long.toString(start.atStartOfDay(zone).toInstant().toEpochMilli()));
        args.add(Long.toString(end.atStartOfDay(zone).toInstant().toEpochMilli()));
        try (var c = db.getReadableDatabase().rawQuery(sql, args.toArray(new String[0]))) {
            while (c.moveToNext()) {
                K key = group.apply(Instant.ofEpochMilli(c.getLong(3)).atZone(zone).toLocalDate());
                Period first = result.get(key);
                result.put(key, first == null ? new Period(c.getLong(0), c.getString(1), c.getString(2), 1)
                        : new Period(first.cover, first.source, first.file, first.count + 1));
            }
        }
        return result;
    }

    // Profile counts visible events and all published formats. Settings counts all events and story exports.
    public record Profile(long photos, long events, long trips, long works) {}
    public record History(long events, long stories) {}

    public Profile profile() {
        String sql = "SELECT (SELECT count(*) FROM media_asset), (SELECT count(*) FROM memory_event WHERE hidden=0),"
                + " (SELECT count(*) FROM trip), (SELECT count(*) FROM export_record)"
                + " + (SELECT count(*) FROM magazine_export) + (SELECT count(*) FROM trip_export)";
        try (var row = db.getReadableDatabase().rawQuery(sql, null)) {
            row.moveToFirst();
            return new Profile(row.getLong(0), row.getLong(1), row.getLong(2), row.getLong(3));
        }
    }

    public History history() {
        var sql = db.getReadableDatabase();
        return new History(DatabaseUtils.queryNumEntries(sql, "memory_event"),
                DatabaseUtils.queryNumEntries(sql, "export_record"));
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
