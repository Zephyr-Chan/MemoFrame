package com.memoframe.app.media;

import android.Manifest;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import com.memoframe.app.R;
import com.memoframe.app.data.MemoryDb;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public final class VideoStore {
    public record Clip(long id, Uri uri, String source, String name, long duration, long size,
                       long captured, boolean favorite) {
        public boolean system() { return "SYSTEM".equals(source); }
        public boolean demo() { return "DEMO".equals(source); }
    }
    private final Context app;
    private final MemoryDb db;
    public VideoStore(Context app, MemoryDb db) { this.app = app; this.db = db; }

    public static String[] permissions() {
        if (Build.VERSION.SDK_INT >= 34) return new String[]{Manifest.permission.READ_MEDIA_VIDEO,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED};
        return new String[]{Build.VERSION.SDK_INT >= 33 ? Manifest.permission.READ_MEDIA_VIDEO :
                Manifest.permission.READ_EXTERNAL_STORAGE};
    }
    public boolean allowed() { return allowed(app); }

    static boolean allowed(Context app) {
        for (String p : permissions()) if (app.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED) return true;
        return false;
    }

    public void scan(CancellationSignal signal) {
        var sql = db.getWritableDatabase();
        var excluded=new AlbumRules(app,db).excluded();
        sql.beginTransaction();
        try {
            sql.execSQL("UPDATE video_asset SET available=0 WHERE source='SYSTEM'");
            if (allowed()) {
                String[] fields = {"_id","_display_name","duration","_size","datetaken","date_added","relative_path","bucket_id"};
                for (String volume : MediaStore.getExternalVolumeNames(app)) {
                    Uri base = MediaStore.Video.Media.getContentUri(volume);
                    try (var c = app.getContentResolver().query(base, fields, (Bundle)null, signal)) {
                        if (c == null) throw new IllegalStateException("无法访问视频库");
                        while (c.moveToNext()) {
                            signal.throwIfCanceled();
                            String key=AlbumRules.key(volume,c.getString(6),c.getString(7));
                            if(excluded.contains(key))continue;
                            Uri uri = ContentUris.withAppendedId(base, c.getLong(0));
                            save(uri,"SYSTEM",c.getString(1),c.getLong(2),c.getLong(3),
                                    c.getLong(4)>0 ? c.getLong(4) : c.getLong(5)*1000,key);
                        }
                    }
                }
            }
            signal.throwIfCanceled();
            sql.setTransactionSuccessful();
        } finally { sql.endTransaction(); }
    }

    public int pick(List<Uri> uris) {
        int count = 0;
        var resolver = app.getContentResolver();
        for (Uri uri : uris) {
            try {
                String type = resolver.getType(uri);
                if (type == null || !type.startsWith("video/")) continue;
                try { resolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch (SecurityException temporary) { /* Revalidate transient grants on resume. */ }
                try (var c = resolver.query(uri,new String[]{OpenableColumns.DISPLAY_NAME,OpenableColumns.SIZE},null,null,null)) {
                    if (c == null || !c.moveToFirst()) continue;
                    save(uri,"PICKER",c.getString(0),0,c.getLong(1),System.currentTimeMillis());
                    count++;
                }
            } catch (SecurityException | IllegalArgumentException inaccessible) { /* Skip revoked selections. */ }
        }
        return count;
    }

    public void checkPicked() {
        List<String> lost = new ArrayList<>();
        try (var c = db.getReadableDatabase().rawQuery(
                "SELECT uri FROM video_asset WHERE source='PICKER' AND available=1",null)) {
            while (c.moveToNext()) {
                String uri = c.getString(0);
                try (var handle = app.getContentResolver().openAssetFileDescriptor(Uri.parse(uri),"r")) {
                    if (handle == null) lost.add(uri);
                } catch (IOException | SecurityException e) { lost.add(uri); }
            }
        }
        for (String uri : lost) db.getWritableDatabase().execSQL(
                "UPDATE video_asset SET available=0 WHERE uri=?",new Object[]{uri});
    }

    public void demos() throws IOException {
        for (int resource : new int[]{R.raw.sail,R.raw.lake}) {
            try (var descriptor = app.getResources().openRawResourceFd(resource)) {
                String key = app.getResources().getResourceEntryName(resource);
                save(Uri.parse("android.resource://" + app.getPackageName() + "/raw/" + key),
                        "DEMO",resource == R.raw.sail ? "落日航线" : "月下湖畔",6000,descriptor.getLength(),
                        resource == R.raw.sail ? 2 : 1);
            }
        }
    }

    private void save(Uri uri, String source, String name, long duration, long size, long captured) {
        save(uri,source,name,duration,size,captured,null);
    }
    private void save(Uri uri, String source, String name, long duration, long size, long captured,String albumKey) {
        var sql = db.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("uri",uri.toString());
        values.put("source",source);
        values.put("name",name == null ? "视频" : name);
        values.put("duration_ms",Math.max(0,duration));
        values.put("size_bytes",Math.max(0,size));
        values.put("captured_at",captured);
        if(albumKey!=null)values.put("album_key",albumKey);
        values.put("available",1);
        values.put("trashed",0);
        if (sql.update("video_asset",values,"uri=?",new String[]{uri.toString()}) == 0)
            sql.insertOrThrow("video_asset",null,values);
    }

    public List<Clip> feed(String scope, com.memoframe.app.revisit.ReviewRange range) {
        List<Clip> clips = feed(scope);
        if (range.start() != null) {
            long from = range.fromMillis(), until = range.untilMillis();
            clips.removeIf(clip -> clip.captured() < from || clip.captured() >= until);
        }
        return clips;
    }

    public List<Clip> feed(String scope) {
        String where = switch (scope) {
            case "queue" -> "pending_at>0";
            case "demo" -> "available=1 AND source='DEMO' AND pending_at=0";
            case "favorites" -> "available=1 AND favorite=1 AND pending_at=0";
            default -> "available=1 AND source<>'DEMO' AND pending_at=0";
        };
        if(!"queue".equals(scope))where+=" AND NOT EXISTS(SELECT 1 FROM album_exclusion excluded WHERE excluded.album_key=video_asset.album_key)";
        List<Clip> result = new ArrayList<>();
        boolean canRead = allowed();
        String sql = "SELECT id,uri,source,name,duration_ms,size_bytes,captured_at,favorite FROM video_asset WHERE "
                + where + " AND trashed=0 ORDER BY pending_at DESC,captured_at DESC,id DESC";
        try (var c = db.getReadableDatabase().rawQuery(sql,null)) {
            while (c.moveToNext()) {
                if (!"queue".equals(scope) && "SYSTEM".equals(c.getString(2)) && !canRead) continue;
                result.add(new Clip(c.getLong(0),Uri.parse(c.getString(1)),c.getString(2),c.getString(3),
                        c.getLong(4),c.getLong(5),c.getLong(6),c.getInt(7)!=0));
            }
        }
        return result;
    }

    public void seen(long id) {
        ContentValues values=new ContentValues();values.put("viewed_at",System.currentTimeMillis());
        var sql=db.getWritableDatabase();
        if(sql.update("video_asset",values,"id=?",new String[]{Long.toString(id)})>0)
            com.memoframe.app.revisit.ActivityHistory.record(sql,"VIDEO",id);
    }
    public void favorite(long id, boolean favorite) {
        db.getWritableDatabase().execSQL("UPDATE video_asset SET favorite=? WHERE id=? AND pending_at=0",
                new Object[]{favorite?1:0,id});
    }
    public void mark(long id, boolean pending) {
        ContentValues value = new ContentValues();
        value.put("pending_at", pending ? System.currentTimeMillis() : 0);
        String where = "id=? AND trashed=0" + (pending ? " AND available=1 AND source='SYSTEM' AND favorite=0" : "");
        if (db.getWritableDatabase().update("video_asset",value,where,new String[]{Long.toString(id)}) == 0)
            throw new IllegalArgumentException("珍藏、私有或不可访问的视频不能回收");
    }

    public boolean confirm(long id) {
        for (Clip item : feed("queue")) {
            if (id != item.id || !item.system()) continue;
            Bundle query = new Bundle();
            query.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED,MediaStore.MATCH_INCLUDE);
            try (var c = app.getContentResolver().query(item.uri,new String[]{MediaStore.MediaColumns.IS_TRASHED},query,null)) {
                if (c != null && c.moveToFirst() && c.getInt(0) == 1) {
                    db.getWritableDatabase().execSQL(
                            "UPDATE video_asset SET trashed=1,available=0,pending_at=0 WHERE id=?",new Object[]{id});
                    return true;
                }
            } catch (SecurityException revoked) { return false; }
        }
        return false;
    }
}
