package com.memoframe.app.media;

import android.content.ContentValues;
import android.content.Context;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.ZoneId;

/** 读取随包样片与演示元数据，让游客也能走通相册流程。
 * The bundled photos are explicit opt-in private imports. */
public final class DemoMedia {
    public static final String FOLDER = "assets/demo-v1/";
    public static final String ALBUM = "拾忆演示素材";
    public static final String FILTER = "demo";
    private static final Sample[] SAMPLES = {
            new Sample("coast-1.jpg", "coast.jpg", "海岸晨光", 0, 0,
                    "青岛海岸（演示锚点）", 36.0630, 120.3820),
            new Sample("coast-2.jpg", "coast.jpg", "海岸晨光 · 相似样片", 0, 8),
            new Sample("coast-3.jpg", "shore.jpg", "潮线", 0, 35,
                    "青岛海岸（演示锚点）", 36.0650, 120.3840),
            new Sample("canal-1.jpg", "street.jpg", "石桥与暮色", 2, 0),
            new Sample("canal-2.jpg", "street.jpg", "石桥与暮色 · 相似样片", 2, 8),
            new Sample("canal-3.jpg", "tea.jpg", "窗边的茶", 2, 35),
            new Sample("field-1.jpg", "field.jpg", "草坡的晚光", 1, 45,
                    "青岛海边（演示地点）", 36.0670, 120.3900),
            new Sample("night-1.jpg", "night.jpg", "山脊星夜", 1, 55),
            new Sample("ocean-1.jpg", "ocean.jpg", "海浪与天光", 2, 15,
                    "青岛海边（演示地点）", 36.0600, 120.3950)
    };

    private final Context context;
    private final MemoryDb db;
    private final File files;

    private record Sample(String file, String asset, String name, int daysAgo, int minutes,
                          String place, double latitude, double longitude) {
        /** 把省略的参数补成默认值，再调用同类的完整构造方法。 */
        Sample(String file, String asset, String name, int daysAgo, int minutes) {
            this(file, asset, name, daysAgo, minutes, null, 0, 0);
        }
    }

    /** 保存数据库入口，查询和写入时复用这个连接管理器。 */
    public DemoMedia(Context context, MemoryDb db, File files) {
        this.context = context;
        this.db = db;
        this.files = files;
    }

    /** 返回当前候选集合的数量。 */
    public int count() {
        return (int) DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT count(*) FROM media_asset WHERE private_path LIKE ?", new String[]{FOLDER + "%"});
    }

    /** 先在应用私有区创建样片目录，按相对路径检查文件和索引，用传入日期安排便于回顾的演示记录。 */
    public synchronized int load(LocalDate today) throws IOException {
        return load(today, 6);
    }

    /** 读取扩展样片，按现有标记避免重复导入。
     *  Loads the full photo set for the magazine, timeline, and location workflows. */
    public synchronized int loadExpanded(LocalDate today) throws IOException {
        return load(today, SAMPLES.length);
    }

    /**
     * 加载所需内容。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    private int load(LocalDate today, int limit) throws IOException {
        Path directory = new File(files, FOLDER).toPath();
        Files.createDirectories(directory);
        for (int i = 0; i < limit; i++) copyPhoto(directory, SAMPLES[i]);

        long now = System.currentTimeMillis();
        LocalDate lastYear = today.minusYears(1);
        var database = db.getWritableDatabase();
        int added = 0;
        database.beginTransaction();
        try {
            for (int i = 0; i < limit; i++) {
                var sample = SAMPLES[i];
                Path file = directory.resolve(sample.file());
                long date = lastYear.minusDays(sample.daysAgo()).atTime(10, sample.minutes())
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                ContentValues row = MediaLibrary.asset(null, "PICKER", "演示 · " + sample.name(),
                        "image/jpeg", Files.size(file), date, "USER");
                row.put("private_path", FOLDER + sample.file());
                row.put("bucket_name", ALBUM);
                row.put("created_at", now);
                if (database.insertWithOnConflict("media_asset", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1) added++;
                if (sample.place() != null) {
                    try (var cursor = database.rawQuery("SELECT id FROM media_asset WHERE private_path=?",
                            new String[]{FOLDER + sample.file()})) {
                        if (cursor.moveToFirst()) {
                            ContentValues place = new ContentValues();
                            place.put("asset_id", cursor.getLong(0));
                            place.put("latitude", sample.latitude());
                            place.put("longitude", sample.longitude());
                            place.put("label", sample.place());
                            place.put("source", "USER");
                            place.put("updated_at", now);
                            database.insertWithOnConflict("photo_place", null, place, SQLiteDatabase.CONFLICT_IGNORE);
                        }
                    }
                }
            }
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
        return added;
    }

    /** 把包内演示文件复制到应用目录，再用样片的标识和日期建立可查询记录。 */
    private void copyPhoto(Path directory, Sample sample) throws IOException {
        Path target = directory.resolve(sample.file());
        if (Files.isRegularFile(target)) return;
        Path temporary = Files.createTempFile(directory, "demo-", ".tmp");
        try (var input = context.getAssets().open("demo/" + sample.asset())) {
            Files.copy(input, temporary, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }
}
