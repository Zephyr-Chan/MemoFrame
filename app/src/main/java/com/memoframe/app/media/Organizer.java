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

/** 按时间、相册等条件查询媒体，并汇总月历与整理统计。 */
public final class Organizer {
    private final MemoryDb db;
    private final String filter, query;

    /** 把省略的参数补成默认值，再调用同类的完整构造方法。 */
    public Organizer(MemoryDb db) { this(db, "", ""); }
    /** 保存数据库入口，查询和写入时复用这个连接管理器。 */
    public Organizer(MemoryDb db, String filter, String query) {
        this.db = db;
        this.filter = filter == null ? "" : filter;
        this.query = query == null ? "" : query;
    }

    /** 按回顾条件筛出本轮媒体。 */
    public Organizer filtered(String filter, String query) {
        return new Organizer(db, filter, query);
    }

    /** 将时间范围和相册等条件组合成查询约束，集中维护筛选口径。 */
    private String where(List<String> args) {
        return MediaLibrary.VISIBLE + MediaLibrary.filters(filter, null, query, false, args);
    }

    /** 查询当前年份的各月统计，月份格子下钻到所选月份的照片。涉及的数据表为 media_asset。 */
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

    /** 把拍摄时间换算为本地年份，按年合计可见照片，供月历的年份选择器显示。 */
    public List<Integer> years() {
        List<Integer> result = new ArrayList<>();
        for (YearMonth month : months()) if (!result.contains(month.getYear())) result.add(month.getYear());
        return result;
    }

    public record Period(long cover, String source, String file, int count) {}
    public record Totals(long total, long viewed, long favorite, long pending, long pendingBytes,
                         long trashed, long trashBytes, long demos) {}

    /** 在当前筛选下取最后一张照片的时间，转为本地月份供日历确定打开位置。 */
    public YearMonth latestMonth() {
        var args = new ArrayList<String>();
        long time = DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT coalesce(max(a.captured_at),0) FROM media_asset a WHERE " + where(args), args.toArray(new String[0]));
        return time <= 0 ? YearMonth.now() : YearMonth.from(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()));
    }

    /** 按日统计指定月份的照片。 */
    public Map<LocalDate, Period> calendar(YearMonth month) {
        return periods(month.atDay(1), month.plusMonths(1).atDay(1), Function.identity());
    }

    /** 读取指定年份的记录。 */
    public Map<YearMonth, Period> year(int year) {
        LocalDate start = LocalDate.of(year, 1, 1);
        return periods(start, start.plusYears(1), YearMonth::from);
    }

    // Both views use local midnight boundaries and the same newest-first cover rule.
    /**
     * 按本地时区把拍摄时间映射到日期分组，再累计每组的照片数和代表照片。
     * 涉及的数据表为 media_asset，以占位参数限制查询范围。
     */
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

    /** 汇总个人资料和整理信息。涉及的数据表为 media_asset、memory_event、trip。 */
    public Profile profile() {
        String sql = "SELECT (SELECT count(*) FROM media_asset), (SELECT count(*) FROM memory_event WHERE hidden=0),"
                + " (SELECT count(*) FROM trip), (SELECT count(*) FROM export_record)"
                + " + (SELECT count(*) FROM magazine_export) + (SELECT count(*) FROM trip_export)";
        try (var row = db.getReadableDatabase().rawQuery(sql, null)) {
            row.moveToFirst();
            return new Profile(row.getLong(0), row.getLong(1), row.getLong(2), row.getLong(3));
        }
    }

    /** 按整理时间取回每一天的照片与视频活动，用于统计详情和年度贡献图。 */
    public History history() {
        var sql = db.getReadableDatabase();
        return new History(DatabaseUtils.queryNumEntries(sql, "memory_event"),
                DatabaseUtils.queryNumEntries(sql, "export_record"));
    }

    /**
     * 分别从照片和视频来源汇总数量，并按整理标记区分候选与确认完成的项目。
     * 联查 album_exclusion、video_asset、media_asset。
     */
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
