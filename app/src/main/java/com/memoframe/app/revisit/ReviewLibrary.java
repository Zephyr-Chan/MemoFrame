package com.memoframe.app.revisit;

import android.content.ContentValues;
import android.database.DatabaseUtils;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.DemoMedia;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** 根据时间范围和已回顾状态构建候选组，并恢复上次的进度。
 * Shared eligibility rules for the home deck, full-screen viewer and day strip. */
public final class ReviewLibrary {
    public enum Category {
        ALL("全部照片"), RECENT("近 30 天"), TODAY("往年今日"), FAVORITES("珍藏"),
        SCREENSHOTS("截屏"), DEMO("演示相册");
        public final String title;
        /** 初始化 Category，将标题保存在实例中。 */
        Category(String title) { this.title = title; }
    }

    private final MemoryDb db;
    private final MediaLibrary media;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public ReviewLibrary(MemoryDb db, MediaLibrary media) {
        this.db = db;
        this.media = media;
    }

    /** 先取图库中可参与回顾的照片条件，再附加隐藏日期或事件的排除项。 */
    private String eligible() {
        return media.reviewSource()
                + " AND NOT EXISTS(SELECT 1 FROM hidden_date h WHERE h.local_date=date(a.captured_at/1000,'unixepoch','localtime'))";
    }

    /** 用默认参数调用 group 的完整重载，直接把执行结果传回上层。 */
    public List<Photo> group(Category category, LocalDate today, int size) {
        return group(category, today, size, false);
    }

    /** 用默认参数调用 group 的完整重载，直接把执行结果传回上层。 */
    public List<Photo> group(Category category, LocalDate today, int size, boolean redraw) {
        return group(category,today,size,redraw,ReviewRange.all());
    }
    /** 按回顾类型生成查询条件，结合排除项和日期选择候选照片，再按用户选定数量组成一轮。 */
    public List<Photo> group(Category category, LocalDate today, int size, boolean redraw,ReviewRange range) {
        List<String> args = new ArrayList<>();
        String condition = switch (category) {
            case ALL -> "";
            case RECENT -> {
                args.add(millis(today.minusDays(29)));
                args.add(millis(today.plusDays(1)));
                yield " AND a.captured_at>=? AND a.captured_at<?";
            }
            case TODAY -> {
                args.add(millis(today));
                args.add(today.toString().substring(5));
                yield " AND a.captured_at<? AND strftime('%m-%d',a.captured_at/1000,'unixepoch','localtime')=?";
            }
            case FAVORITES -> " AND a.favorite=1";
            case SCREENSHOTS -> " AND (lower(coalesce(a.bucket_name,'')||'/'||a.display_name) LIKE '%screenshot%'"
                    + " OR (coalesce(a.bucket_name,'')||a.display_name) LIKE '%截图%'"
                    + " OR (coalesce(a.bucket_name,'')||a.display_name) LIKE '%截屏%')";
            case DEMO -> {
                args.add(DemoMedia.FOLDER + "%");
                yield " AND a.private_path LIKE ?";
            }
        };
        if(range.start()!=null){condition+=" AND a.captured_at>=? AND a.captured_at<?";args.add(""+range.fromMillis());args.add(""+range.untilMillis());}
        args.add(Integer.toString(Math.min(100, Math.max(1, size))));
        return media.read("SELECT a.*" + eligible() + condition
                + (redraw ? " ORDER BY random() LIMIT ?" : " ORDER BY a.last_viewed_at ASC, random() LIMIT ?"), args.toArray(new String[0]));
    }

    public record Anniversary(LocalDate date,int count) {}
    /** 比较拍摄年月日，只保留更早年份的相同月日。遍历索引查询返回的行，退出当前作用域后关闭游标。 */
    public List<Anniversary> anniversaries(LocalDate today){
        List<Anniversary> days=new ArrayList<>();
        try(var c=db.getReadableDatabase().rawQuery("SELECT date(a.captured_at/1000,'unixepoch','localtime') AS d,count(*)"+eligible()
                +" AND a.captured_at<? AND strftime('%m-%d',a.captured_at/1000,'unixepoch','localtime')=? GROUP BY d ORDER BY d DESC",
                new String[]{millis(today),today.toString().substring(5)})){
            while(c.moveToNext())days.add(new Anniversary(LocalDate.parse(c.getString(0)),c.getInt(1)));
        }return days;
    }

    /** 根据已选范围和照片状态构造候选查询，再限制返回数量和顺序，便于在结果中定位下一组。 */
    public List<Photo> filtered(String filter, LocalDate date, String query, int size) {
        List<String> args = new ArrayList<>();
        String condition = MediaLibrary.filters(filter, date, query, false, args);
        args.add(Integer.toString(Math.min(100, Math.max(1, size))));
        return media.read("SELECT a.*" + eligible() + condition
                + " ORDER BY a.last_viewed_at ASC, random() LIMIT ?", args.toArray(new String[0]));
    }

    /** 用保存的照片标识恢复上次浏览顺序，处理已不可读取的项目。 */
    public List<Photo> restore(long[] ids) {
        if (ids.length == 0) return List.of();
        List<String> args = new ArrayList<>();
        var order = new java.util.HashMap<Long, Integer>();
        for (long id : ids) {
            order.put(id, args.size());
            args.add(Long.toString(id));
        }
        String marks = args.stream().map(id -> "?").collect(Collectors.joining(","));
        var photos = media.read("SELECT a.*" + eligible() + " AND a.id IN (" + marks + ")", args.toArray(new String[0]));
        photos.sort(java.util.Comparator.comparingInt(p -> order.get(p.id())));
        return photos;
    }

    /** 以所选照片的本地拍摄日为中心取得前后日期，供相邻天的双栏视图按日期展开。
     *  Exact calendar window, independent of the number of photos taken on the anchor day. */
    public List<Photo> nearbyDays(Photo anchor) {
        return media.read("SELECT a.*" + eligible() + " AND a.captured_at>=? AND a.captured_at<?"
                + " ORDER BY a.captured_at,a.id", millis(anchor.date().minusDays(3)), millis(anchor.date().plusDays(4)));
    }

    /** 按当前照片编号保存最近看过的时间和整理决定，让下一次抽组可以判断这张照片是否已经处理过。 */
    public void seen(long id) { seen(id, true); }

    /** 按当前照片编号保存最近看过的时间和整理决定，让下一次抽组可以判断这张照片是否已经处理过。 */
    public void seen(long id, boolean reviewed) {
        ContentValues values = new ContentValues();
        values.put("last_viewed_at", System.currentTimeMillis());
        if (reviewed) values.put("reviewed", 1);
        var sql=db.getWritableDatabase();
        if(sql.update("media_asset", values, "id=?", new String[]{Long.toString(id)})>0) ActivityHistory.record(sql,"PHOTO",id);
    }

    /** 按操作时间加载查看记录，时间控件读取的是回顾历史而非原图的拍摄日期。 */
    public ActivityHistory.Year history(int year) {
        return ActivityHistory.year(db, year);
    }

    /** 记录用户已查看的照片。 */
    public long viewed() {
        return DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT count(*) FROM media_asset WHERE last_viewed_at>0", null);
    }

    /** 恢复初始状态。 */
    public void reset() {
        db.getWritableDatabase().execSQL("UPDATE media_asset SET last_viewed_at=0 WHERE last_viewed_at>0");
    }

    /** 把日历日期换算成毫秒时间戳。 */
    private static String millis(LocalDate day) {
        return Long.toString(day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
    }
}
