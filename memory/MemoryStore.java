package com.memoframe.app.memory;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MemoryStore {
    private static final String COLUMNS = "id,title,description,tags,start_at,end_at,cover_asset_id,hidden";
    private final MemoryDb db;
    private final MediaLibrary media;
    private final AssetStore assets;

    public MemoryStore(MemoryDb db, MediaLibrary media, AssetStore assets) {
        this.db = db;
        this.media = media;
        this.assets = assets;
    }

    public List<MemoryEvent> search(String search) {
        String like = "%" + search.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return events("SELECT " + COLUMNS + " FROM memory_event WHERE title LIKE ? ESCAPE '\\'"
                + " OR tags LIKE ? ESCAPE '\\' ORDER BY start_at DESC,id DESC", like, like);
    }

    public record Card(MemoryEvent event, Photo cover, int count, List<Photo> previews, String place) {}

    public List<Card> cards(String search) {
        String term = search.trim();
        List<Card> cards = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT e.id AS event_id,e.title,e.description,e.tags,e.start_at,e.end_at,e.cover_asset_id,e.hidden,"
                + " (SELECT count(*) FROM event_asset ea WHERE ea.event_id=e.id),a.*,"
                + " (SELECT label FROM photo_place WHERE asset_id=e.cover_asset_id) AS place_label"
                + " FROM memory_event e LEFT JOIN media_asset a ON a.id=e.cover_asset_id"
                + " WHERE e.hidden=0 AND (instr(lower(e.title),lower(?))>0 OR instr(lower(e.tags),lower(?))>0"
                + " OR instr(lower(e.description),lower(?))>0)"
                + " ORDER BY e.start_at DESC,e.id DESC", new String[]{term, term, term})) {
            while (c.moveToNext()) {
                Photo cover = c.isNull(c.getColumnIndexOrThrow("id")) ? null : Photo.read(c);
                cards.add(new Card(MemoryEvent.read(c), cover, c.getInt(8), List.of(),
                        c.isNull(c.getColumnIndexOrThrow("place_label")) ? "" : c.getString(c.getColumnIndexOrThrow("place_label"))));
            }
        }
        // Fetch at most three previews per event in batches for the timeline.
        for (int start = 0; start < cards.size(); start += 200) {
            int end = Math.min(cards.size(), start + 200);
            String marks = String.join(",", java.util.Collections.nCopies(end - start, "?"));
            String[] ids = new String[end - start];
            for (int i = start; i < end; i++) ids[i - start] = id(cards.get(i).event().id());
            var previews = new java.util.HashMap<Long, List<Photo>>();
            String sql = "SELECT a.*,ranked.event_id AS preview_event FROM (SELECT ea.event_id,ea.asset_id,"
                    + " row_number() OVER (PARTITION BY ea.event_id ORDER BY ea.sort_order,ea.asset_id) AS position"
                    + " FROM event_asset ea JOIN media_asset a ON a.id=ea.asset_id WHERE ea.event_id IN (" + marks + ")"
                    + " AND " + MediaLibrary.VISIBLE + ") ranked JOIN media_asset a ON a.id=ranked.asset_id WHERE ranked.position<=3"
                    + " ORDER BY ranked.event_id,ranked.position";
            try (Cursor c = db.getReadableDatabase().rawQuery(sql, ids)) {
                while (c.moveToNext()) {
                    long event = c.getLong(c.getColumnIndexOrThrow("preview_event"));
                    previews.computeIfAbsent(event, ignored -> new ArrayList<>()).add(Photo.read(c));
                }
            }
            for (int i = start; i < end; i++) {
                Card card = cards.get(i);
                cards.set(i, new Card(card.event(), card.cover(), card.count(),
                        List.copyOf(previews.getOrDefault(card.event().id(), List.of())), card.place()));
            }
        }
        return cards;
    }

    public MemoryEvent get(long event) {
        List<MemoryEvent> rows = events("SELECT " + COLUMNS + " FROM memory_event WHERE id=?", id(event));
        if (rows.isEmpty()) throw new IllegalArgumentException("此记忆事件已不存在");
        return rows.get(0);
    }

    private List<MemoryEvent> events(String query, String... args) {
        List<MemoryEvent> rows = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery(query, args)) {
            while (c.moveToNext()) rows.add(MemoryEvent.read(c));
        }
        return rows;
    }

    public List<Photo> photos(long event) {
        return media.read("SELECT a.* FROM event_asset e JOIN media_asset a ON a.id=e.asset_id"
                + " WHERE e.event_id=? ORDER BY e.sort_order,a.captured_at,a.id", id(event));
    }

    public List<Photo> selectable() {
        return media.read("SELECT a.* FROM media_asset a WHERE " + MediaLibrary.VISIBLE + " ORDER BY a.captured_at DESC,a.id DESC");
    }

    public List<List<Photo>> candidates(boolean includeScreenshots) {
        return EventCandidates.group(media.read("SELECT a.* FROM media_asset a WHERE " + MediaLibrary.VISIBLE
                + " AND a.time_source<>'ADDED' AND NOT EXISTS(SELECT 1 FROM event_asset e WHERE e.asset_id=a.id)"
                + " AND NOT EXISTS(SELECT 1 FROM cleanup_queue q WHERE q.asset_id=a.id)"
                + (includeScreenshots ? "" : " AND lower(coalesce(a.bucket_name,'')) NOT LIKE '%screenshot%'"
                + " AND coalesce(a.bucket_name,'') NOT LIKE '%截图%' AND coalesce(a.bucket_name,'') NOT LIKE '%截屏%'")
                + " ORDER BY a.captured_at,a.id"));
    }

    public long create(String title, String description, String tags, List<Photo> chosen) throws IOException {
        ContentValues details = details(title, description, tags);
        List<Photo> list = chosen.stream().distinct().sorted(Comparator.comparingLong(Photo::taken).thenComparingLong(Photo::id))
                .collect(java.util.stream.Collectors.toList());
        if (list.isEmpty()) throw new IllegalArgumentException("请至少选择一张照片");
        try (var copy = assets.prepare(list)) {
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            long event;
            try {
                copy.bind(sql);
                event = insert(sql, details, list);
                sql.setTransactionSuccessful();
            } finally {
                sql.endTransaction();
            }
            copy.committed();
            return event;
        }
    }

    public void update(long event, String title, String description, String tags) {
        db.getWritableDatabase().update("memory_event", details(title, description, tags), "id=?", new String[]{id(event)});
    }

    public void add(long event, List<Photo> additions) throws IOException {
        get(event);
        try (var copy = assets.prepare(additions)) {
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            try {
                copy.bind(sql);
                append(sql, event, additions);
                refresh(sql, event);
                sql.setTransactionSuccessful();
            } finally {
                sql.endTransaction();
            }
            copy.committed();
        }
    }

    public void setCover(long event, long photo) {
        SQLiteDatabase sql = db.getWritableDatabase();
        if (DatabaseUtils.longForQuery(sql, "SELECT count(*) FROM event_asset WHERE event_id=? AND asset_id=?",
                new String[]{id(event), id(photo)}) != 1) throw new IllegalArgumentException("封面须来自当前事件");
        ContentValues values = new ContentValues();
        values.put("cover_asset_id", photo);
        values.put("updated_at", System.currentTimeMillis());
        sql.update("memory_event", values, "id=?", new String[]{id(event)});
    }

    public void remove(long event, long photo) {
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            requireNotRevisit(sql, event, photo);
            sql.delete("event_asset", "event_id=? AND asset_id=?", new String[]{id(event), id(photo)});
            refresh(sql, event);
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    public void merge(long from, long target) {
        if (from == target) throw new IllegalArgumentException("请选择其他记忆事件");
        get(target);
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            if (DatabaseUtils.longForQuery(sql, "SELECT (SELECT count(*) FROM creation_project WHERE event_id=?)"
                    + "+(SELECT count(*) FROM revisit_record WHERE event_id=?)", new String[]{id(from), id(from)}) > 0) {
                throw new IllegalArgumentException("此事件已有草稿或回访，无法合并");
            }
            append(sql, target, photos(from));
            refresh(sql, target);
            delete(from);
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    public long split(long from, String title, String description, String tags, List<Photo> subset) {
        ContentValues values = details(title, description, tags);
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            Set<Long> original = new HashSet<>();
            for (Photo item : photos(from)) original.add(item.id());
            if (subset.isEmpty() || subset.size() >= original.size()) {
                throw new IllegalArgumentException("拆分后两个事件须各保留至少一张照片");
            }
            for (Photo item : subset) {
                if (!original.contains(item.id())) throw new IllegalArgumentException("所选照片已移出当前事件");
                requireNotRevisit(sql, from, item.id());
            }
            long created = insert(sql, values, subset);
            for (Photo item : subset) sql.delete("event_asset", "event_id=? AND asset_id=?",
                    new String[]{id(from), id(item.id())});
            refresh(sql, from);
            sql.setTransactionSuccessful();
            return created;
        } finally {
            sql.endTransaction();
        }
    }

    public void delete(long event) {
        db.getWritableDatabase().delete("memory_event", "id=?", new String[]{id(event)});
    }

    public void hidden(long event, boolean hide) {
        ContentValues values = new ContentValues();
        values.put("hidden", hide);
        values.put("updated_at", System.currentTimeMillis());
        db.getWritableDatabase().update("memory_event", values, "id=?", new String[]{id(event)});
    }

    public void append(SQLiteDatabase sql, long event, List<Photo> list) {
        long order = DatabaseUtils.longForQuery(sql,
                "SELECT coalesce(max(sort_order)+1, 0) FROM event_asset WHERE event_id=?", new String[]{id(event)});
        for (Photo photo : list) {
            ContentValues row = new ContentValues();
            row.put("event_id", event);
            row.put("asset_id", photo.id());
            row.put("sort_order", order++);
            sql.insertWithOnConflict("event_asset", null, row, SQLiteDatabase.CONFLICT_IGNORE);
        }
    }

    public void refresh(SQLiteDatabase sql, long event) {
        List<Photo> photos = photos(event);
        ContentValues update = new ContentValues();
        long cover = get(event).cover();
        update.put("updated_at", System.currentTimeMillis());
        if (photos.isEmpty()) update.putNull("cover_asset_id");
        else {
            update.put("start_at", photos.stream().mapToLong(Photo::taken).min().orElseThrow());
            update.put("end_at", photos.stream().mapToLong(Photo::taken).max().orElseThrow());
            if (photos.stream().noneMatch(photo -> photo.id() == cover)) update.put("cover_asset_id", photos.get(0).id());
        }
        sql.update("memory_event", update, "id=?", new String[]{id(event)});
    }

    private long insert(SQLiteDatabase sql, ContentValues values, List<Photo> list) {
        values.put("start_at", list.stream().mapToLong(Photo::taken).min().orElseThrow());
        values.put("end_at", list.stream().mapToLong(Photo::taken).max().orElseThrow());
        values.put("cover_asset_id", list.get(0).id());
        values.put("created_at", System.currentTimeMillis());
        long event = sql.insertOrThrow("memory_event", null, values);
        append(sql, event, list);
        return event;
    }

    private static ContentValues details(String title, String description, String tags) {
        String normalized = title.trim();
        if (normalized.isEmpty() || normalized.codePointCount(0, normalized.length()) > 80) {
            throw new IllegalArgumentException("标题须包含 1–80 个字符");
        }
        ContentValues values = new ContentValues();
        values.put("title", normalized);
        values.put("description", description.trim());
        values.put("tags", tags.trim().replace('，', ','));
        values.put("updated_at", System.currentTimeMillis());
        return values;
    }

    private static void requireNotRevisit(SQLiteDatabase sql, long event, long photo) {
        if (DatabaseUtils.longForQuery(sql, "SELECT count(*) FROM revisit_record WHERE event_id=?"
                + " AND (reference_asset_id=? OR new_asset_id=?)", new String[]{id(event), id(photo), id(photo)}) != 0) {
            throw new IllegalArgumentException("照片已用于该事件的回访，移出前须解除回访");
        }
    }

    private static String id(long id) { return Long.toString(id); }
}
