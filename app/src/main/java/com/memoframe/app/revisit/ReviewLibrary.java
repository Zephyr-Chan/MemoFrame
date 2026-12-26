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

/** Shared eligibility rules for the home deck, full-screen viewer and day strip. */
public final class ReviewLibrary {
    public enum Category {
        ALL("全部照片"), RECENT("近 30 天"), TODAY("往年今日"), FAVORITES("珍藏"),
        SCREENSHOTS("截屏"), DEMO("演示相册");
        public final String title;
        Category(String title) { this.title = title; }
    }

    private final MemoryDb db;
    private final MediaLibrary media;

    public ReviewLibrary(MemoryDb db, MediaLibrary media) {
        this.db = db;
        this.media = media;
    }

    private String eligible() {
        return media.reviewSource()
                + " AND NOT EXISTS(SELECT 1 FROM hidden_date h WHERE h.local_date=date(a.captured_at/1000,'unixepoch','localtime'))";
    }

    public List<Photo> group(Category category, LocalDate today, int size) {
        return group(category, today, size, false);
    }

    public List<Photo> group(Category category, LocalDate today, int size, boolean redraw) {
        return group(category,today,size,redraw,ReviewRange.all());
    }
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
    public List<Anniversary> anniversaries(LocalDate today){
        List<Anniversary> days=new ArrayList<>();
        try(var c=db.getReadableDatabase().rawQuery("SELECT date(a.captured_at/1000,'unixepoch','localtime') AS d,count(*)"+eligible()
                +" AND a.captured_at<? AND strftime('%m-%d',a.captured_at/1000,'unixepoch','localtime')=? GROUP BY d ORDER BY d DESC",
                new String[]{millis(today),today.toString().substring(5)})){
            while(c.moveToNext())days.add(new Anniversary(LocalDate.parse(c.getString(0)),c.getInt(1)));
        }return days;
    }

    public List<Photo> filtered(String filter, LocalDate date, String query, int size) {
        List<String> args = new ArrayList<>();
        String condition = MediaLibrary.filters(filter, date, query, false, args);
        args.add(Integer.toString(Math.min(100, Math.max(1, size))));
        return media.read("SELECT a.*" + eligible() + condition
                + " ORDER BY a.last_viewed_at ASC, random() LIMIT ?", args.toArray(new String[0]));
    }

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

    /** Exact calendar window, independent of the number of photos taken on the anchor day. */
    public List<Photo> nearbyDays(Photo anchor) {
        return media.read("SELECT a.*" + eligible() + " AND a.captured_at>=? AND a.captured_at<?"
                + " ORDER BY a.captured_at,a.id", millis(anchor.date().minusDays(3)), millis(anchor.date().plusDays(4)));
    }

    public void seen(long id) { seen(id, true); }

    public void seen(long id, boolean reviewed) {
        ContentValues values = new ContentValues();
        values.put("last_viewed_at", System.currentTimeMillis());
        if (reviewed) values.put("reviewed", 1);
        var sql=db.getWritableDatabase();
        if(sql.update("media_asset", values, "id=?", new String[]{Long.toString(id)})>0) ActivityHistory.record(sql,"PHOTO",id);
    }

    public ActivityHistory.Year history(int year) {
        return ActivityHistory.year(db, year);
    }

    public long viewed() {
        return DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT count(*) FROM media_asset WHERE last_viewed_at>0", null);
    }

    public void reset() {
        db.getWritableDatabase().execSQL("UPDATE media_asset SET last_viewed_at=0 WHERE last_viewed_at>0");
    }

    private static String millis(LocalDate day) {
        return Long.toString(day.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli());
    }
}
