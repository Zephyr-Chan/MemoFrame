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

public final class Recalls {
    public static final String ENABLED = "recalls_enabled";
    public static final String REMIND = "recall_reminders";

    private final Context context;
    private final MemoryDb db;
    private final MediaLibrary media;

    public Recalls(Context context, MemoryDb db, MediaLibrary media) {
        this.context = context;
        this.db = db;
        this.media = media;
    }

    public List<Photo> today(LocalDate today) {
        return eligible(photo -> anniversary(photo.date(), today));
    }

    public List<Photo> onDate(LocalDate date) {
        return eligible(photo -> date.equals(photo.date()));
    }

    public static boolean anniversary(LocalDate date, LocalDate today) {
        return date.getYear() < today.getYear() && date.getMonth() == today.getMonth()
                && date.getDayOfMonth() == today.getDayOfMonth();
    }

    public List<Photo> random() {
        List<Photo> photos = eligible(photo -> true);
        Collections.shuffle(photos);
        return photos;
    }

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

    public List<LocalDate> hiddenDates() {
        List<LocalDate> result = new ArrayList<>();
        try (Cursor rows = db.getReadableDatabase().rawQuery("SELECT local_date FROM hidden_date ORDER BY local_date DESC", null)) {
            while (rows.moveToNext()) result.add(LocalDate.parse(rows.getString(0)));
        }
        return result;
    }

    public void hide(LocalDate date) {
        ContentValues values = new ContentValues();
        values.put("local_date", date.toString());
        values.put("created_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("hidden_date", null, values, SQLiteDatabase.CONFLICT_IGNORE);
    }

    public void unhide(LocalDate date) {
        db.getWritableDatabase().delete("hidden_date", "local_date=?", new String[]{date.toString()});
    }
}
