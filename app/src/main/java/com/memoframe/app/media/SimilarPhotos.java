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

/** 依据照片特征组织重复和相似候选，交给用户复核。 */
public final class SimilarPhotos {
    private static final int VERSION = 2;
    public static final int BATCH = 500;
    private final Context context;
    private final MemoryDb db;
    private final MediaLibrary media;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public SimilarPhotos(Context context, MemoryDb db, MediaLibrary media) {
        this.context = context.getApplicationContext();
        this.db = db;
        this.media = media;
    }

    private record Fingerprint(Photo photo, long hash, double quality, String sha) {}
    private record Bucket(int segment, long prefix) {}
    public record Result(List<List<Photo>> groups, int read, int total) {}

    /**
     * 为候选照片计算指纹并组织相似组，向调用方报告处理进度。
     * 联查 media_asset、media_fingerprint、cleanup_queue。
     */
    public Result analyze(int offset, CancellationSignal cancel, IntConsumer progress) {
        List<Photo> photos = media.read("SELECT a.* FROM media_asset a WHERE " + MediaLibrary.VISIBLE
                + " ORDER BY a.captured_at DESC,a.id DESC LIMIT ? OFFSET ?", Integer.toString(BATCH), Integer.toString(offset));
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
        int read=fingerprints.size();
        Set<Long> batchIds=photos.stream().map(Photo::id).collect(Collectors.toSet());
        fingerprints.clear();
        String query="SELECT a.*,f.dhash,f.quality,f.sha256 FROM media_asset a JOIN media_fingerprint f ON f.asset_id=a.id WHERE "
                +MediaLibrary.VISIBLE+" AND f.algorithm_version="+VERSION+" AND f.source_modified_at=a.modified_at AND f.source_size=a.size_bytes"
                +" AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id) ORDER BY a.captured_at DESC,a.id DESC";
        try(Cursor cursor=db.getReadableDatabase().rawQuery(query,null)) {
            while(cursor.moveToNext()) fingerprints.add(new Fingerprint(Photo.read(cursor),Long.parseUnsignedLong(cursor.getString(cursor.getColumnIndexOrThrow("dhash")),16),cursor.getDouble(cursor.getColumnIndexOrThrow("quality")),cursor.getString(cursor.getColumnIndexOrThrow("sha256"))));
        }
        return new Result(group(fingerprints, batchIds, cancel), read, photos.size());
    }

    /**
     * 为当前照片取得相似度指纹。
     * 涉及的数据表为 media_fingerprint、media_asset，以占位参数限制查询范围。
     */
    private Fingerprint fingerprint(Photo photo) throws IOException {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT dhash,quality,sha256 FROM media_fingerprint WHERE asset_id=?"
                + " AND source_modified_at=? AND source_size=? AND algorithm_version=?",
                new String[]{Long.toString(photo.id()), Long.toString(photo.modified()), Long.toString(photo.size()), Integer.toString(VERSION)})) {
            if (c.moveToFirst()) return new Fingerprint(photo, Long.parseUnsignedLong(c.getString(0), 16), c.getDouble(1),c.getString(2));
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
        String sha=null;
        if(photo.size()>0 && android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT count(*) FROM media_asset WHERE size_bytes=?",new String[]{Long.toString(photo.size())})>1) {
            try(var input=context.getContentResolver().openInputStream(photo.uri(context.getFilesDir()))) {
                if(input!=null){var digest=java.security.MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];int length;
                    while((length=input.read(buffer))!=-1)digest.update(buffer,0,length);
                    StringBuilder hex=new StringBuilder();for(byte x:digest.digest())hex.append(String.format(Locale.ROOT,"%02x",x&255));sha=hex.toString();}
            }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
            catch(IOException|SecurityException ignored) { }
        }
        ContentValues values = new ContentValues();
        values.put("sha256",sha);
        values.put("asset_id", photo.id());
        values.put("dhash", String.format(Locale.ROOT, "%016x", hash));
        values.put("quality", quality);
        values.put("source_modified_at", photo.modified());
        values.put("source_size", photo.size());
        values.put("algorithm_version", VERSION);
        values.put("computed_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("media_fingerprint", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        return new Fingerprint(photo, hash, quality,sha);
    }

    // Nine independent bit blocks guarantee shared candidates at Hamming distance <=8.
    /**
     * 先用特征桶缩小需要比较的候选，再合并相似照片，减少全库逐对计算。
     * 通过 throwIfCanceled 检查停止请求，中途取消时不再处理下一批。
     */
    private static List<List<Photo>> group(List<Fingerprint> source, Set<Long> batch,
                                           CancellationSignal cancel) {
        Map<Bucket,List<Integer>> slots=new HashMap<>();
        Map<String,List<Integer>> exact=new HashMap<>();
        for(int i=0;i<source.size();i++) {
            Fingerprint fp=source.get(i);
            for(int segment=0;segment<9;segment++) slots.computeIfAbsent(bucket(fp,segment),ignored->new ArrayList<>()).add(i);
            if(fp.sha()!=null)exact.computeIfAbsent(fp.sha(),ignored->new ArrayList<>()).add(i);
        }
        Set<Integer> assigned=new HashSet<>();
        List<List<Photo>> result=new ArrayList<>();
        for(int i=0;i<source.size();i++) {
            cancel.throwIfCanceled();
            if(assigned.contains(i)||!batch.contains(source.get(i).photo().id()))continue;
            Fingerprint anchor=source.get(i);
            Set<Integer> candidates=new TreeSet<>();
            if(anchor.sha()!=null)candidates.addAll(exact.get(anchor.sha()));
            for(int segment=0;segment<9;segment++) candidates.addAll(slots.get(bucket(anchor,segment)));
            List<Fingerprint> members=new ArrayList<>();members.add(anchor);
            for(int candidate:candidates) {
                if(candidate==i||assigned.contains(candidate))continue;
                Fingerprint next=source.get(candidate);
                boolean same=anchor.sha()!=null&&anchor.sha().equals(next.sha());
                long gap=Math.abs(anchor.photo().taken()-next.photo().taken());
                boolean near=gap<=72*3600000L && DHash.distance(anchor.hash(),next.hash())<=8;
                if(same||near){members.add(next);assigned.add(candidate);}
            }
            if(members.size()<2)continue;
            assigned.add(i);
            members.sort(Comparator.comparing((Fingerprint fp)->fp.photo().favorite()).reversed()
                    .thenComparing(Comparator.comparingDouble(Fingerprint::quality).reversed()).thenComparingLong(fp->fp.photo().id()));
            result.add(members.stream().map(Fingerprint::photo).collect(Collectors.toList()));
        }
        return result;
    }
    /** 根据照片特征建立候选桶。 */
    private static Bucket bucket(Fingerprint fp,int segment) {
        int bits=segment==8?8:7;
        return new Bucket(segment,(fp.hash() >>> (segment*7)) & ((1L<<bits)-1));
    }
}
