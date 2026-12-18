package com.memoframe.app.media;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.os.CancellationSignal;
import com.memoframe.app.data.MemoryDb;
import java.io.IOException;
import java.util.*;
import java.util.function.IntConsumer;
import java.util.stream.Collectors;

public final class SimilarPhotos {
    private static final int VERSION = 1;
    public static final int BATCH = 500;
    private final Context context;
    private final MemoryDb db;
    private final MediaLibrary media;

    public SimilarPhotos(Context context, MemoryDb db, MediaLibrary media) {
        this.context = context.getApplicationContext();
        this.db = db;
        this.media = media;
    }

    private record Fingerprint(Photo photo, long hash, double quality) {}
    private record Bucket(String directory, int segment, long prefix) {}
    public record Result(List<List<Photo>> groups, int read, int total) {}

    public Result analyze(int offset, CancellationSignal cancel, IntConsumer progress) {
        List<Photo> photos = media.read("SELECT a.* FROM media_asset a WHERE " + MediaLibrary.VISIBLE
                + " ORDER BY a.captured_at DESC,a.id DESC LIMIT 500 OFFSET ?", Integer.toString(offset));
        List<Fingerprint> fingerprints = new ArrayList<>();
        int examined = 0;
        for (Photo photo : photos) {
            cancel.throwIfCanceled();
            try {
                fingerprints.add(fingerprint(photo));
            } catch (IOException | SecurityException unreadable) {
                // Unreadable files cannot participate in similarity suggestions.
            }
            if (++examined % 10 == 0) progress.accept(examined);
        }
        return new Result(group(fingerprints), fingerprints.size(), photos.size());
    }

    private Fingerprint fingerprint(Photo photo) throws IOException {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT dhash,quality FROM media_fingerprint WHERE asset_id=?"
                + " AND source_modified_at=? AND source_size=? AND algorithm_version=?",
                new String[]{Long.toString(photo.id()), Long.toString(photo.modified()), Long.toString(photo.size()), Integer.toString(VERSION)})) {
            if (c.moveToFirst()) return new Fingerprint(photo, Long.parseUnsignedLong(c.getString(0), 16), c.getDouble(1));
        }
        Bitmap sampled = PhotoBitmaps.decode(context.getContentResolver(), photo.uri(context.getFilesDir()), 256);
        Bitmap scaled = Bitmap.createScaledBitmap(sampled, 9, 8, true);
        long hash;
        double quality;
        try {
            int[] gray = new int[72];
            scaled.getPixels(gray, 0, 9, 0, 0, 9, 8);
            for (int i = 0; i < gray.length; i++) gray[i] = DHash.gray(gray[i]);
            hash = DHash.fingerprint(gray);
            int width = sampled.getWidth(), height = sampled.getHeight();
            int[] pixels = new int[width * height];
            sampled.getPixels(pixels, 0, width, 0, 0, width, height);
            quality = DHash.quality(pixels, width, height);
        } finally {
            if (scaled != sampled) scaled.recycle();
            sampled.recycle();
        }
        ContentValues values = new ContentValues();
        values.put("asset_id", photo.id());
        values.put("dhash", String.format(Locale.ROOT, "%016x", hash));
        values.put("quality", quality);
        values.put("source_modified_at", photo.modified());
        values.put("source_size", photo.size());
        values.put("algorithm_version", VERSION);
        values.put("computed_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("media_fingerprint", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        return new Fingerprint(photo, hash, quality);
    }

    private static List<List<Photo>> group(List<Fingerprint> source) {
        Map<Bucket, List<Integer>> slots = new HashMap<>();
        for (int i = 0; i < source.size(); i++) {
            Fingerprint fp = source.get(i);
            for (int s = 0; s < 4; s++) slots.computeIfAbsent(bucket(fp, s), key -> new ArrayList<>()).add(i);
        }
        Set<Integer> assigned = new HashSet<>();
        List<List<Photo>> result = new ArrayList<>();
        for (int i = 0; i < source.size(); i++) {
            Fingerprint anchor = source.get(i);
            if (assigned.contains(i) || anchor.photo().bucket() == null) continue;
            TreeSet<Integer> candidates = new TreeSet<>();
            for (int s = 0; s < 4; s++) candidates.addAll(slots.get(bucket(anchor, s)));
            List<Fingerprint> group = new ArrayList<>();
            group.add(anchor);
            int examined = 0;
            for (int candidate : candidates.tailSet(i, false)) {
                Fingerprint next = source.get(candidate);
                if (anchor.photo().taken() - next.photo().taken() > 86_400_000L) break;
                if (assigned.contains(candidate)) continue;
                if (examined++ == 200) break;
                if (DHash.distance(anchor.hash(), next.hash()) <= 8) {
                    assigned.add(candidate);
                    group.add(next);
                }
            }
            if (group.size() < 2) continue;
            group.sort(Comparator.comparing((Fingerprint fp) -> fp.photo().favorite()).reversed()
                    .thenComparing(Comparator.comparingDouble(Fingerprint::quality).reversed())
                    .thenComparingLong(fp -> fp.photo().id()));
            result.add(group.stream().map(Fingerprint::photo).collect(Collectors.toList()));
        }
        return result;
    }

    private static Bucket bucket(Fingerprint fp, int segment) {
        return new Bucket(fp.photo().bucket(), segment, fp.hash() >>> (16 * segment) & 0xffff);
    }
}
