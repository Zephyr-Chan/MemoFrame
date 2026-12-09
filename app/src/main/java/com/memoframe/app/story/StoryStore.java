package com.memoframe.app.story;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public final class StoryStore {
    private final MemoryDb db;
    private final AssetStore assets;
    private final MediaLibrary media;

    public record Draft(long id, String title, String template, long updated, Photo cover) {}
    public record Export(long id, long story, String title, Uri uri, String mime, long created) {}

    public StoryStore(MemoryDb db, AssetStore assets, MediaLibrary media) {
        this.db = db;
        this.assets = assets;
        this.media = media;
    }

    public long create(long event, String title, String template, List<Photo> sources) throws IOException {
        List<Photo> selected = representative(sources, template);
        List<Story.Item> items = selected.stream().map(photo -> new Story.Item(photo, "", Story.Edit.original()))
                .collect(Collectors.toList());
        return save(new Story(0, event, title, template, items));
    }

    public long save(Story draft) throws IOException {
        String title = draft.title().trim();
        if (title.isEmpty() || title.codePointCount(0, title.length()) > 80) {
            throw new IllegalArgumentException("标题须包含 1–80 个字符");
        }
        validateCount(draft.template(), draft.items().size());
        List<Photo> fresh = new ArrayList<>();
        for (Story.Item item : draft.items()) {
            if (item.caption().codePointCount(0, item.caption().length()) > 120) {
                throw new IllegalArgumentException("每张照片的说明最多 120 字");
            }
            Photo mediaAsset = media.photo(item.photo().id());
            if (mediaAsset == null) throw new IllegalArgumentException("照片已不存在");
            fresh.add(mediaAsset);
        }
        try (var copies = assets.prepare(fresh)) {
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            long project = draft.id();
            try {
                copies.bind(sql);
                long now = System.currentTimeMillis();
                ContentValues values = new ContentValues();
                values.put("title", title);
                values.put("template", draft.template());
                values.put("updated_at", now);
                if (project == 0) {
                    if (draft.event() > 0) values.put("event_id", draft.event());
                    values.put("created_at", now);
                    project = sql.insertOrThrow("creation_project", null, values);
                } else {
                    if (sql.update("creation_project", values, "id=?", new String[]{id(project)}) != 1) {
                        throw new IllegalArgumentException("此草稿已不存在");
                    }
                    sql.delete("creation_item", "project_id=?", new String[]{id(project)});
                }
                int position = 0;
                for (Story.Item item : draft.items()) {
                    ContentValues row = new ContentValues();
                    row.put("project_id", project);
                    row.put("position", position++);
                    row.put("asset_id", item.photo().id());
                    row.put("caption", item.caption());
                    row.put("edit_json", item.edit().json());
                    sql.insertOrThrow("creation_item", null, row);
                }
                sql.setTransactionSuccessful();
            } finally {
                sql.endTransaction();
            }
            copies.committed();
            return project;
        }
    }

    public Story get(long project) {
        SQLiteDatabase sql = db.getReadableDatabase();
        try (Cursor header = sql.rawQuery("SELECT event_id,title,template FROM creation_project WHERE id=?", new String[]{id(project)});
             Cursor rows = sql.rawQuery("SELECT a.*,i.caption,i.edit_json FROM creation_item i JOIN media_asset a ON a.id=i.asset_id"
                     + " WHERE i.project_id=? ORDER BY i.position", new String[]{id(project)})) {
            if (!header.moveToFirst()) throw new IllegalArgumentException("此草稿已不存在");
            List<Story.Item> items = new ArrayList<>();
            while (rows.moveToNext()) items.add(new Story.Item(Photo.read(rows),
                    rows.getString(rows.getColumnIndexOrThrow("caption")), Story.Edit.read(rows.getString(rows.getColumnIndexOrThrow("edit_json")))));
            return new Story(project, header.getLong(0), header.getString(1), header.getString(2), items);
        }
    }

    public List<Draft> drafts() {
        List<Draft> result = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT p.id AS project_id,p.title,p.template,"
                + "p.updated_at AS draft_updated,a.* FROM creation_project p"
                + " LEFT JOIN creation_item i ON i.project_id=p.id AND i.position=0"
                + " LEFT JOIN media_asset a ON a.id=i.asset_id ORDER BY p.updated_at DESC,p.id DESC", null)) {
            while (c.moveToNext()) {
                Photo cover = c.isNull(c.getColumnIndexOrThrow("id")) ? null : Photo.read(c);
                result.add(new Draft(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), cover));
            }
        }
        return result;
    }

    public void recordExport(long story, Uri uri, String mime) {
        SQLiteDatabase sql = db.getWritableDatabase();
        ContentValues values = new ContentValues();
        values.put("project_id", story);
        values.put("output_uri", uri.toString());
        values.put("mime_type", mime);
        values.put("created_at", System.currentTimeMillis());
        try (Cursor c = sql.rawQuery("SELECT id FROM export_record WHERE output_uri=?", new String[]{uri.toString()})) {
            if (c.moveToFirst()) return;
        }
        sql.insertOrThrow("export_record", null, values);
    }

    public List<Export> exports() {
        List<Export> result = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT e.id,e.project_id,coalesce(p.title,'已导出作品'),e.output_uri,"
                + "e.mime_type,e.created_at FROM export_record e LEFT JOIN creation_project p ON p.id=e.project_id"
                + " ORDER BY e.created_at DESC,e.id DESC", null)) {
            while (c.moveToNext()) result.add(new Export(c.getLong(0), c.getLong(1), c.getString(2),
                    Uri.parse(c.getString(3)), c.getString(4), c.getLong(5)));
        }
        return result;
    }

    private List<Photo> representative(List<Photo> sources, String template) {
        List<Photo> ordered = sources.stream().distinct().sorted(Comparator.comparingLong(Photo::taken)
                .thenComparingLong(Photo::id)).collect(Collectors.toList());
        int count = "PAIR".equals(template) ? 2 : Math.min(6, ordered.size());
        if (ordered.size() < count) throw new IllegalArgumentException("双图需要两张照片，请试用时间轴");
        validateCount(template, count);
        Map<Long, Double> quality = new HashMap<>();
        Map<Long, Long> hashes = new HashMap<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT f.asset_id,f.quality,f.dhash"
                + " FROM media_fingerprint f JOIN media_asset a ON a.id=f.asset_id"
                + " WHERE a.modified_at=f.source_modified_at AND a.size_bytes=f.source_size", null)) {
            while (c.moveToNext()) {
                quality.put(c.getLong(0), c.getDouble(1));
                hashes.put(c.getLong(0), Long.parseUnsignedLong(c.getString(2), 16));
            }
        }
        List<Photo> chosen = new ArrayList<>();
        Set<Long> chosenHashes = new HashSet<>();
        for (int segment = 0; segment < count; segment++) {
            List<Photo> slice = ordered.subList(segment * ordered.size() / count, (segment + 1) * ordered.size() / count);
            Photo selected = slice.stream().max(Comparator.comparing(Photo::favorite)
                    .thenComparing(photo -> !chosenHashes.contains(hashes.get(photo.id())))
                    .thenComparingDouble(photo -> quality.getOrDefault(photo.id(), 0.0))
                    .thenComparingLong(photo -> -photo.taken())).orElseThrow();
            chosen.add(selected);
            Long hash = hashes.get(selected.id());
            if (hash != null) chosenHashes.add(hash);
        }
        return chosen;
    }

    private static void validateCount(String template, int count) {
        if ("PAIR".equals(template) && count == 2 || "TIMELINE".equals(template) && count >= 1 && count <= 6) return;
        throw new IllegalArgumentException("双图须有 2 张，时间轴须有 1–6 张照片");
    }

    private static String id(long id) { return Long.toString(id); }
}
