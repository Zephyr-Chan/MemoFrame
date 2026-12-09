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

/** The bundled photos are explicit opt-in private imports. */
public final class DemoMedia {
    public static final String FOLDER = "assets/demo-v1/";
    public static final String ALBUM = "拾忆演示素材";
    public static final String FILTER = "demo";
    private static final Sample[] SAMPLES = {
            new Sample("coast-1.jpg", "coast.jpg", "海岸晨光", 0, 0),
            new Sample("coast-2.jpg", "coast.jpg", "海岸晨光 · 相似样片", 0, 8),
            new Sample("coast-3.jpg", "shore.jpg", "潮线", 0, 35),
            new Sample("canal-1.jpg", "street.jpg", "石桥与暮色", 2, 0),
            new Sample("canal-2.jpg", "street.jpg", "石桥与暮色 · 相似样片", 2, 8),
            new Sample("canal-3.jpg", "tea.jpg", "窗边的茶", 2, 35)
    };

    private final Context context;
    private final MemoryDb db;
    private final File files;

    private record Sample(String file, String asset, String name, int daysAgo, int minutes) {}

    public DemoMedia(Context context, MemoryDb db, File files) {
        this.context = context;
        this.db = db;
        this.files = files;
    }

    public int count() {
        return (int) DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT count(*) FROM media_asset WHERE private_path LIKE ?", new String[]{FOLDER + "%"});
    }

    public synchronized int load(LocalDate today) throws IOException {
        Path directory = new File(files, FOLDER).toPath();
        Files.createDirectories(directory);
        for (var sample : SAMPLES) copyPhoto(directory, sample);

        long now = System.currentTimeMillis();
        LocalDate lastYear = today.minusYears(1);
        var database = db.getWritableDatabase();
        int added = 0;
        database.beginTransaction();
        try {
            for (var sample : SAMPLES) {
                Path file = directory.resolve(sample.file());
                long date = lastYear.minusDays(sample.daysAgo()).atTime(10, sample.minutes())
                        .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                ContentValues row = MediaLibrary.asset(null, "PICKER", "演示 · " + sample.name(),
                        "image/jpeg", Files.size(file), date, "USER");
                row.put("private_path", FOLDER + sample.file());
                row.put("bucket_name", ALBUM);
                row.put("created_at", now);
                if (database.insertWithOnConflict("media_asset", null, row, SQLiteDatabase.CONFLICT_IGNORE) != -1) added++;
            }
            database.setTransactionSuccessful();
        } finally {
            database.endTransaction();
        }
        return added;
    }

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
