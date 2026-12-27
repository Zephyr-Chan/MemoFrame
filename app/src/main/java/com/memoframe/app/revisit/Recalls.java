package com.memoframe.app.revisit;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import java.io.IOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 按拍摄日查找往年同日及相邻日期的照片。 */
public final class Recalls {
    public static final String ENABLED = "recalls_enabled";
    public static final String REMIND = "recall_reminders";

    private final Context context;
    private final MemoryDb db;
    private final MediaLibrary media;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public Recalls(Context context, MemoryDb db, MediaLibrary media) {
        this.context = context;
        this.db = db;
        this.media = media;
    }

    /** 按今天的本地日期查找可回顾记录。 */
    public List<Photo> today(LocalDate today) {
        return eligible(photo -> anniversary(photo.date(), today));
    }

    /** 把日期选择结果交给发起筛选的页面。 */
    public List<Photo> onDate(LocalDate date) {
        return eligible(photo -> date.equals(photo.date()));
    }

    /** 比较本地日历中的年、月、日，排除本年照片及非同月同日照片。 */
    public static boolean anniversary(LocalDate date, LocalDate today) {
        return date.getYear() < today.getYear() && date.getMonth() == today.getMonth()
                && date.getDayOfMonth() == today.getDayOfMonth();
    }

    /** 从当前可用候选里随机选片。 */
    public List<Photo> random() {
        List<Photo> photos = eligible(photo -> true);
        Collections.shuffle(photos);
        return photos;
    }

    /** 复用图库的照片来源，再用 NOT EXISTS 限制已隐藏的日期和事件，避免提醒时再出现。 */
    private List<Photo> eligible(java.util.function.Predicate<Photo> filter) {
        List<Photo> result = media.read("SELECT a.*" + media.reviewSource()
                + " ORDER BY a.captured_at DESC,a.id DESC");
        Set<LocalDate> excluded = new HashSet<>(hiddenDates());
        List<Photo> visiblePhotos = new ArrayList<>();
        for (Photo photo : result) {
            if (!filter.test(photo) || excluded.contains(photo.date())) continue;
            if (photo.privatePath() != null) {
                if (new java.io.File(context.getFilesDir(), photo.privatePath()).isFile()) visiblePhotos.add(photo);
                continue;
            }
            try (var descriptor = context.getContentResolver().openAssetFileDescriptor(photo.uri(context.getFilesDir()), "r")) {
                if (descriptor != null) visiblePhotos.add(photo);
            } catch (IOException | SecurityException inaccessible) {
                // A grant may be withdrawn or the file removed between indexing and display.
            }
        }
        return visiblePhotos;
    }

    /** 遍历用户已排除的拍摄日并还原成 LocalDate，供回顾候选与设置页共用。 */
    public List<LocalDate> hiddenDates() {
        List<LocalDate> result = new ArrayList<>();
        try (Cursor rows = db.getReadableDatabase().rawQuery("SELECT local_date FROM hidden_date ORDER BY local_date DESC", null)) {
            while (rows.moveToNext()) result.add(LocalDate.parse(rows.getString(0)));
        }
        return result;
    }

    /** 把指定日期或条目加入隐藏范围。 */
    public void hide(LocalDate date) {
        ContentValues values = new ContentValues();
        values.put("local_date", date.toString());
        values.put("created_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("hidden_date", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    /** 解除指定条目的隐藏状态。 */
    public void unhide(LocalDate date) {
        db.getWritableDatabase().delete("hidden_date", "local_date=?", new String[]{date.toString()});
    }
}
