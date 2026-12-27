package com.memoframe.app.magazine;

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
import java.util.List;

/** 从本机记录组织杂志候选照片，按用户筛选生成页面内容。 */
public final class MagazineStore {
    public record Card(long id, String title, String album, long startAt, long endAt, int pageCount, Photo cover) {}
    public record Export(long id, String title, Uri uri, String mime, long createdAt) {}
    private final MemoryDb db;
    private final AssetStore assets;
    private final MediaLibrary media;

    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public MagazineStore(MemoryDb db, AssetStore assets, MediaLibrary media) {
        this.db = db;
        this.assets = assets;
        this.media = media;
    }

    /** 读取可选相册。 */
    public List<String> albums() { return media.albums(); }
    /** 按当前条件筛选候选内容。 */
    public List<Photo> filter(String album, long startAt, long endAt) { return media.inAlbumRange(album, startAt, endAt); }

    /**
     * 校验刊名，结合相册与日期选出本期可用照片，创建期刊及初始版面。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public long create(String title, String album, long startAt, long endAt, List<Photo> photos) throws IOException {
        String name = title == null ? "" : title.trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80) throw new IllegalArgumentException("杂志标题须为 1–80 个字符");
        if (photos.isEmpty() || photos.size() > 9) throw new IllegalArgumentException("一本杂志最多选择 9 张照片");
        try (AssetStore.Prepared copies = assets.prepare(photos)) {
            SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            try {
                copies.bind(sql);
                long now = System.currentTimeMillis();
                ContentValues issue = new ContentValues();
                issue.put("title", name);
                issue.put("source_album", album == null ? "" : album);
                issue.put("range_start", startAt);
                issue.put("range_end", endAt);
                issue.put("created_at", now);
                issue.put("updated_at", now);
                long id = sql.insertOrThrow("magazine_issue", null, issue);
                int order = 0;
                String coverPlace = (album == null || album.isBlank() ? "精选影像" : album)
                        + "  ·  " + photos.get(0).date();
                addPage(sql, id, order++, "COVER", name, "", coverPlace, List.of(photos.get(0)));
                addPage(sql, id, order++, "SINGLE", photos.get(0).date().toString(), "", "", List.of(photos.get(0)));
                for (int index = 1; index < photos.size(); index += 2) {
                    if (index + 1 < photos.size()) {
                        addPage(sql, id, order++, "SPREAD", photos.get(index).date().toString(), "", "",
                                List.of(photos.get(index), photos.get(index + 1)));
                    } else {
                        addPage(sql, id, order++, "SINGLE", photos.get(index).date().toString(), "", "", List.of(photos.get(index)));
                    }
                }
                sql.setTransactionSuccessful();
                copies.committed();
                return id;
            } finally {
                sql.endTransaction();
            }
        }
    }

    /** 把当前选片写到指定期刊的下一页，建立页码与照片的关联。 */
    private void addPage(SQLiteDatabase sql, long issue, int order, String type, String title, String story,
                         String place, List<Photo> photos) {
        ContentValues page = new ContentValues();
        page.put("issue_id", issue);
        page.put("page_order", order);
        page.put("page_type", type);
        page.put("title", title);
        page.put("story", story);
        page.put("place", place);
        long pageId = sql.insertOrThrow("magazine_page", null, page);
        for (int slot = 0; slot < photos.size(); slot++) {
            ContentValues image = new ContentValues();
            image.put("page_id", pageId);
            image.put("slot", slot);
            image.put("asset_id", photos.get(slot).id());
            sql.insertOrThrow("magazine_page_photo", null, image);
        }
    }

    /**
     * 查询列表卡片所需的摘要和封面。
     * 联查 magazine_page、magazine_issue、magazine_page_photo。
     */
    public List<Card> cards() {
        List<Card> cards = new ArrayList<>();
        String query = "SELECT m.id AS issue_id,m.title,m.source_album,m.range_start,m.range_end,"
                + "(SELECT count(*) FROM magazine_page p WHERE p.issue_id=m.id),a.*"
                + " FROM magazine_issue m LEFT JOIN magazine_page p ON p.issue_id=m.id AND p.page_order=0"
                + " LEFT JOIN magazine_page_photo x ON x.page_id=p.id AND x.slot=0"
                + " LEFT JOIN media_asset a ON a.id=x.asset_id ORDER BY m.updated_at DESC,m.id DESC";
        try (Cursor c = db.getReadableDatabase().rawQuery(query, null)) {
            while (c.moveToNext()) cards.add(new Card(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3),
                    c.getLong(4), c.getInt(5), c.isNull(c.getColumnIndexOrThrow("id")) ? null : Photo.read(c)));
        }
        return cards;
    }

    /**
     * 先读取期刊标题和封面选项，再按页码还原每页的标题与选片。
     * 涉及的数据表为 magazine_issue、magazine_page，以占位参数限制查询范围。
     */
    public Magazine get(long issueId) {
        SQLiteDatabase sql = db.getReadableDatabase();
        String title, album, status,coverStyle;
        long start, end;
        try (Cursor c = sql.rawQuery("SELECT title,source_album,range_start,range_end,status,cover_style FROM magazine_issue WHERE id=?", id(issueId))) {
            if (!c.moveToFirst()) throw new IllegalArgumentException("这本杂志已不存在");
            title = c.getString(0); album = c.getString(1); start = c.getLong(2); end = c.getLong(3); status = c.getString(4);
            coverStyle=c.getString(5);
        }
        List<Magazine.Page> pages = new ArrayList<>();
        try (Cursor c = sql.rawQuery("SELECT id,page_order,page_type,title,story,place FROM magazine_page"
                + " WHERE issue_id=? ORDER BY page_order", id(issueId))) {
            while (c.moveToNext()) {
                long pageId = c.getLong(0);
                pages.add(new Magazine.Page(pageId, c.getInt(1), c.getString(2), c.getString(3), c.getString(4),
                        c.getString(5), pagePhotos(pageId)));
            }
        }
        return new Magazine(issueId, title, album, start, end, status,coverStyle, pages);
    }
    /** 保存指定期刊的封面样式。文本与修改时间使用同一次写入，避免二者显示不同步。 */
    public void coverStyle(long issue,String value){
        CoverStyle style=CoverStyle.valueOf(value);ContentValues row=new ContentValues();row.put("cover_style",style.name());row.put("updated_at",System.currentTimeMillis());
        db.getWritableDatabase().update("magazine_issue",row,"id=?",id(issue));
    }

    /** 通过期刊页与照片关联表按顺序查询。游标的每一行对应版面上的一个图片位置。 */
    private List<Photo> pagePhotos(long pageId) {
        List<Photo> photos = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT a.* FROM magazine_page_photo p"
                + " JOIN media_asset a ON a.id=p.asset_id WHERE p.page_id=? ORDER BY p.slot", id(pageId))) {
            while (c.moveToNext()) photos.add(Photo.read(c));
        }
        return photos;
    }

    /**
     * 清理期刊标题和说明并按字符数判断是否可以保存。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void editTitle(long issue, String title) {
        String name = title == null ? "" : title.trim();
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 80) throw new IllegalArgumentException("标题须为 1–80 个字符");
        SQLiteDatabase sql = db.getWritableDatabase();
        sql.beginTransaction();
        try {
            ContentValues row = new ContentValues();
            row.put("title", name);
            row.put("updated_at", System.currentTimeMillis());
            sql.update("magazine_issue", row, "id=?", id(issue));
            ContentValues cover = new ContentValues();
            cover.put("title", name);
            sql.update("magazine_page", cover, "issue_id=? AND page_order=0", id(issue));
            sql.setTransactionSuccessful();
        } finally {
            sql.endTransaction();
        }
    }

    /** 校验当前页的内容，修改选片或说明后按原页码重新显示。使用行标识限定本次更新，避免影响其他记录。 */
    public void editPage(long pageId, String title, String story, String place) {
        String name = title == null ? "" : title.trim();
        String note = story == null ? "" : story.trim();
        String location = place == null ? "" : place.trim();
        if (name.codePointCount(0, name.length()) > 80 || note.codePointCount(0, note.length()) > 4000
                || location.codePointCount(0, location.length()) > 120) throw new IllegalArgumentException("标题、故事或地点超过字数限制");
        ContentValues row = new ContentValues();
        row.put("title", name);
        row.put("story", note);
        row.put("place", location);
        db.getWritableDatabase().update("magazine_page", row, "id=?", id(pageId));
    }

    /** 记录这次导出的媒体地址和所属作品标识，作品档案可以据此重新打开成品。 */
    public void recordExport(long issue, String title, Uri uri, String mime) {
        ContentValues row = new ContentValues();
        row.put("issue_id", issue);
        row.put("issue_title", title);
        row.put("output_uri", uri.toString());
        row.put("mime_type", mime);
        row.put("created_at", System.currentTimeMillis());
        db.getWritableDatabase().insertWithOnConflict("magazine_export", null, row, SQLiteDatabase.CONFLICT_IGNORE);
        ContentValues status = new ContentValues();
        status.put("status", "PUBLISHED");
        status.put("updated_at", System.currentTimeMillis());
        db.getWritableDatabase().update("magazine_issue", status, "id=?", id(issue));
    }

    /** 读取历史导出的编号、文件位置和时间，逐行转换成可以打开的成品条目。 */
    public List<Export> exports() {
        List<Export> exports = new ArrayList<>();
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT id,issue_title,output_uri,mime_type,created_at"
                + " FROM magazine_export ORDER BY created_at DESC,id DESC", null)) {
            while (c.moveToNext()) exports.add(new Export(c.getLong(0), c.getString(1), Uri.parse(c.getString(2)), c.getString(3), c.getLong(4)));
        }
        return exports;
    }

    /** 把一条记录的数值编号转换为 SQL 占位符需要的字符串参数。 */
    private static String[] id(long value) { return new String[]{Long.toString(value)}; }
}
