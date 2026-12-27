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

/** 保存可继续编辑的故事草稿和已发布的作品记录。 */
public final class StoryStore {
    private final MemoryDb db;
    private final AssetStore assets;
    private final MediaLibrary media;

    public record Draft(long id, String title, String template, long updated, Photo cover) {}
    public record Export(long id, long story, String title, Uri uri, String mime, long created) {}

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public StoryStore(MemoryDb db, AssetStore assets, MediaLibrary media) {
        this.db = db;
        this.assets = assets;
        this.media = media;
    }

    /** 检查模板允许的照片张数与顺序，再创建可继续编辑的故事初稿。 */
    public long create(long event, String title, String template, List<Photo> sources) throws IOException {
        // Manual picks retain their order. Only events need automatic selection.
        List<Photo> selected = event > 0 ? representative(sources, template) : sources;
        List<Story.Item> items = selected.stream().map(photo -> new Story.Item(photo, "", Story.Edit.original()))
                .collect(Collectors.toList());
        return save(new Story(0, event, title, template,
                PosterLayout.HERO_GROUP.name(), VisualStyle.PAPER.name(), items));
    }

    /**
     * 保存本次编辑使用的照片顺序和版式参数，重新打开草稿时按记录恢复。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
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
                values.put("poster_layout", draft.posterLayout());
                values.put("visual_style", draft.visualStyle());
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

    /**
     * 按编号从数据库还原 Story 所需字段，供详情或编辑页面重新打开。
     * 联查 creation_project、creation_item、media_asset，以占位参数限制查询范围。
     */
    public Story get(long project) {
        SQLiteDatabase sql = db.getReadableDatabase();
        try (Cursor header = sql.rawQuery("SELECT event_id,title,template,poster_layout,visual_style FROM creation_project WHERE id=?", new String[]{id(project)});
             Cursor rows = sql.rawQuery("SELECT a.*,i.caption,i.edit_json FROM creation_item i JOIN media_asset a ON a.id=i.asset_id"
                     + " WHERE i.project_id=? ORDER BY i.position", new String[]{id(project)})) {
            if (!header.moveToFirst()) throw new IllegalArgumentException("此草稿已不存在");
            List<Story.Item> items = new ArrayList<>();
            while (rows.moveToNext()) items.add(new Story.Item(Photo.read(rows),
                    rows.getString(rows.getColumnIndexOrThrow("caption")), Story.Edit.read(rows.getString(rows.getColumnIndexOrThrow("edit_json")))));
            return new Story(project, header.getLong(0), header.getString(1), header.getString(2),
                    header.getString(3), header.getString(4), items);
        }
    }

    /**
     * 按保存记录读取可继续编辑的草稿。
     * 联查 creation_project、creation_item、media_asset。
     */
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

    /** 记录这次导出的媒体地址和所属作品标识，作品档案可以据此重新打开成品。 */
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

    /** 从导出记录读出作品的显示信息和保存地址，供预览与分享共用同一项。 */
    public List<Export> exports() {
        List<Export> result = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT e.id,e.project_id,coalesce(p.title,'已导出作品'),e.output_uri,"
                + "e.mime_type,e.created_at FROM export_record e LEFT JOIN creation_project p ON p.id=e.project_id"
                + " ORDER BY e.created_at DESC,e.id DESC", null)) {
            while (c.moveToNext()) result.add(new Export(c.getLong(0), c.getLong(1), c.getString(2),
                    Uri.parse(c.getString(3)), c.getString(4), c.getLong(5)));
        }
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id,trip_title,output_uri,mime_type,created_at"
                + " FROM trip_export ORDER BY created_at DESC,id DESC", null)) {
            while (c.moveToNext()) result.add(new Export(-c.getLong(0), 0, c.getString(1) + " · 旅行作品",
                    Uri.parse(c.getString(2)), c.getString(3), c.getLong(4)));
        }
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id,issue_title,output_uri,mime_type,created_at"
                + " FROM magazine_export ORDER BY created_at DESC,id DESC", null)) {
            while (c.moveToNext()) result.add(new Export(Long.MIN_VALUE / 2 - c.getLong(0), 0,
                    c.getString(1) + " · 杂志作品", Uri.parse(c.getString(2)), c.getString(3), c.getLong(4)));
        }
        result.sort(Comparator.comparingLong(Export::created).reversed()
                .thenComparing(Comparator.comparingLong(Export::id).reversed()));
        return result;
    }

    /** 根据候选和模板需要的数量取得能代表故事的选片，交给草稿按模板顺序绑定。 */
    private List<Photo> representative(List<Photo> sources, String template) {
        List<Photo> ordered = sources.stream().distinct().sorted(Comparator.comparingLong(Photo::taken)
                .thenComparingLong(Photo::id)).collect(Collectors.toList());
        int count = Math.min(StoryTemplate.valueOf(template).max, ordered.size());
        validateCount(template, count);
        if (count == ordered.size()) return ordered;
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

    /** 核对所选照片数量是否符合模板限制。 */
    private static void validateCount(String template, int count) {
        StoryTemplate layout = StoryTemplate.valueOf(template);
        if (!layout.accepts(count)) throw new IllegalArgumentException("所需照片数量为 " + layout.label());
    }

    /** 把一条记录的数值编号转换为 SQL 占位符需要的字符串参数。 */
    private static String id(long id) { return Long.toString(id); }
}
