package com.memoframe.app.social;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;

/** 在本机按可见范围查询动态并保存资料、点赞和评论。
 * Local community repository. A local subject is not an authenticated cloud identity. */
public final class SocialStore {
    public static final String SELF="local:self";
    public record Account(String id,String name,String bio,String email,String phone,Photo avatar) {}
    public record Post(long id,String author,String name,Photo avatar,String body,String place,String visibility,
                       long created,int likes,int comments,boolean liked,List<Photo> photos,boolean demo) {}
    public record Comment(long id,String author,String name,String body,long created) {}
    private final MemoryDb db;
    private final MediaLibrary media;
    private final AssetStore assets;
    /** 保存数据库与媒体素材仓库的引用，后续通过标识联查照片与内容。 */
    public SocialStore(MemoryDb db,MediaLibrary media,AssetStore assets) { this.db=db;this.media=media;this.assets=assets; }
    /** 读取本机保存的头像和昵称等个人资料，填到个人中心或发布者名片。 */
    public Account account() {
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT * FROM social_account WHERE id=?",new String[]{SELF})) {
            if(!c.moveToFirst()) throw new IllegalStateException("Local account missing");
            return new Account(SELF,c.getString(1),c.getString(2),c.getString(4),c.getString(5),
                    c.isNull(3)?null:media.photo(c.getLong(3)));
        }
    }
    /**
     * 汇总个人资料和整理信息。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void profile(String name,String bio,String email,String phone,Photo avatar) throws java.io.IOException {
        check(name,1,40,"昵称"); check(bio,0,200,"简介"); check(email,0,120,"邮箱"); check(phone,0,30,"手机号");
        try(var prepared=assets.prepare(avatar==null?List.of():List.of(avatar))) {
            SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();
            try {
                prepared.bind(sql);ContentValues row=new ContentValues();row.put("display_name",name.trim());row.put("bio",bio.trim());
                row.put("email",email.trim());row.put("phone",phone.trim());row.put("updated_at",System.currentTimeMillis());
                if(avatar==null) row.putNull("avatar_asset_id"); else row.put("avatar_asset_id",avatar.id());
                sql.update("social_account",row,"id=?",new String[]{SELF});sql.setTransactionSuccessful();
            } finally {sql.endTransaction();} prepared.committed();
        }
    }
    /** 同时检查文字和附件，允许纯文字或纯图片并拒绝空动态。 */
    public static void validatePost(String body,String place,String visibility,int count) {
        check(body,0,2000,"正文");check(place,0,80,"地点");
        if(count<0||count>9) throw new IllegalArgumentException("最多选择 9 张照片");
        if(body.trim().isEmpty()&&count==0) throw new IllegalArgumentException("写点文字或选择照片");
        if(visibility==null||!List.of("PUBLIC","FRIENDS","PRIVATE").contains(visibility)) throw new IllegalArgumentException("无效的可见范围");
    }
    /** 校验用户输入及其可见范围。 */
    private static void check(String value,int min,int max,String field) {
        if(value==null||value.trim().codePointCount(0,value.trim().length())<min||value.codePointCount(0,value.length())>max)
            throw new IllegalArgumentException(field+"需要 "+min+"–"+max+" 个字符");
    }
    /** 验证文字与图片后保存本机动态，并将选中的图片与帖子关联。 */
    public long publish(String body,String place,String visibility,List<Photo> photos) throws java.io.IOException {
        return publish(body,place,visibility,photos,java.util.UUID.randomUUID().toString());
    }
    /**
     * 验证文字与图片后保存本机动态，并将选中的图片与帖子关联。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public long publish(String body,String place,String visibility,List<Photo> photos,String localKey) throws java.io.IOException {
        check(localKey,1,80,"草稿标识");
        validatePost(body,place,visibility,photos.size());
        if(photos.stream().map(Photo::id).distinct().count()!=photos.size()) throw new IllegalArgumentException("照片不能重复");
        try(var prepared=assets.prepare(photos)) {
            SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();long id;
            try {
                try(Cursor existing=sql.rawQuery("SELECT id FROM social_post WHERE author_id=? AND local_key=?",new String[]{SELF,localKey})) {
                    if(existing.moveToFirst()) return existing.getLong(0);
                }
                prepared.bind(sql);ContentValues row=new ContentValues();long now=System.currentTimeMillis();
                row.put("author_id",SELF);row.put("body",body.trim());row.put("place",place.trim());row.put("visibility",visibility);
                row.put("local_key",localKey);
                row.put("created_at",now);row.put("updated_at",now);id=sql.insertOrThrow("social_post",null,row);
                for(int i=0;i<photos.size();i++) {
                    ContentValues link=new ContentValues();link.put("post_id",id);link.put("asset_id",photos.get(i).id());link.put("sort_order",i);
                    sql.insertOrThrow("social_post_photo",null,link);
                }
                sql.setTransactionSuccessful();
            } finally {sql.endTransaction();} prepared.committed();return id;
        }
    }
    /** 根据作者、当前用户和可见范围判断是否展示此条本机动态。 */
    private String visible() {
        return "(p.author_id='"+SELF+"' OR p.visibility='PUBLIC' OR (p.visibility='FRIENDS' AND EXISTS(SELECT 1 FROM social_friend f"
                +" WHERE f.owner_id='"+SELF+"' AND f.friend_id=p.author_id AND f.status='ACCEPTED')))";
    }
    /** 用默认参数调用 feed 的完整重载，直接把执行结果传回上层。 */
    public List<Post> feed(String scope, long before) {
        return feed(scope, before, "");
    }

    /** 按可见范围、好友或本人条件以及关键字读取一页本机动态。 */
    public List<Post> feed(String scope, long before, String query) {
        String condition=switch(scope) {
            case "mine" -> "p.author_id='"+SELF+"'";
            case "friend" -> visible()+" AND EXISTS(SELECT 1 FROM social_friend f WHERE f.owner_id='"+SELF
                    +"' AND f.friend_id=p.author_id AND f.status='ACCEPTED')";
            default -> visible()+" AND p.visibility<>'PRIVATE'";
        };
        if (before > 0) condition += " AND p.id<" + before;
        if (query.isBlank()) return read(condition);
        return read(condition + " AND (instr(lower(u.display_name),lower(?))>0"
                + " OR instr(lower(p.body),lower(?))>0 OR instr(lower(p.place),lower(?))>0)",
                query, query, query);
    }
    /** 读取单条可见动态。 */
    public Post post(long id) {
        var rows=read("p.id="+id+" AND "+visible());
        if(rows.isEmpty()) throw new IllegalArgumentException("动态不存在或不可见");return rows.get(0);
    }
    /**
     * 读取持久化记录的各个字段，将它们还原为本机数据对象。
     * 联查 social_like、social_comment、social_post。
     */
    private List<Post> read(String where, String... args) {
        List<Post> result=new ArrayList<>();
        String query="SELECT p.*,u.display_name,u.avatar_asset_id,(SELECT count(*) FROM social_like l WHERE l.post_id=p.id) AS likes,"
                +"(SELECT count(*) FROM social_comment c WHERE c.post_id=p.id) AS comments,"
                +"EXISTS(SELECT 1 FROM social_like l WHERE l.post_id=p.id AND l.actor_id='"+SELF+"') AS liked"
                +" FROM social_post p JOIN social_account u ON u.id=p.author_id WHERE "+where+" ORDER BY p.id DESC LIMIT 30";
        try(Cursor c=db.getReadableDatabase().rawQuery(query,args)) {
            while(c.moveToNext()) result.add(new Post(c.getLong(0),c.getString(1),text(c,"display_name"),
                    c.isNull(c.getColumnIndexOrThrow("avatar_asset_id"))?null:media.photo(c.getLong(c.getColumnIndexOrThrow("avatar_asset_id"))),
                    text(c,"body"),text(c,"place"),text(c,"visibility"),c.getLong(c.getColumnIndexOrThrow("created_at")),
                    c.getInt(c.getColumnIndexOrThrow("likes")),c.getInt(c.getColumnIndexOrThrow("comments")),
                    c.getInt(c.getColumnIndexOrThrow("liked"))!=0,List.of(),c.getInt(c.getColumnIndexOrThrow("is_demo"))!=0));
        }
        if(result.isEmpty()) return result;
        var grouped=new LinkedHashMap<Long,List<Photo>>();
        String ids=result.stream().map(p->Long.toString(p.id())).collect(java.util.stream.Collectors.joining(","));
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT a.*,s.post_id FROM social_post_photo s JOIN media_asset a ON a.id=s.asset_id"
                +" WHERE s.post_id IN ("+ids+") ORDER BY s.sort_order",null)) {
            while(c.moveToNext()) grouped.computeIfAbsent(c.getLong(c.getColumnIndexOrThrow("post_id")),ignored->new ArrayList<>()).add(Photo.read(c));
        }
        return result.stream().map(p->new Post(p.id(),p.author(),p.name(),p.avatar(),p.body(),p.place(),p.visibility(),p.created(),
                p.likes(),p.comments(),p.liked(),List.copyOf(grouped.getOrDefault(p.id(),List.of())),p.demo())).collect(java.util.stream.Collectors.toList());
    }
    /**
     * 对当前用户和帖子更新点赞关系，刷新后据此重算数量。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void like(long id) {
        SQLiteDatabase sql=db.getWritableDatabase();sql.beginTransaction();
        try {
            post(id);
            if(sql.delete("social_like","post_id=? AND actor_id=?",new String[]{""+id,SELF})==0) {
                ContentValues row=new ContentValues();row.put("post_id",id);row.put("actor_id",SELF);row.put("created_at",System.currentTimeMillis());
                sql.insertOrThrow("social_like",null,row);
            }
            sql.setTransactionSuccessful();
        } finally {sql.endTransaction();}
    }
    /** 按动态标识取出评论，同时查到作者资料，按记录顺序生成详情页需要的发言列表。 */
    public List<Comment> comments(long id) {
        post(id);List<Comment> rows=new ArrayList<>();
        try(Cursor c=db.getReadableDatabase().rawQuery("SELECT c.id,c.author_id,u.display_name,c.body,c.created_at FROM social_comment c"
                +" JOIN social_account u ON u.id=c.author_id WHERE c.post_id=? ORDER BY c.id",new String[]{""+id})) {
            while(c.moveToNext()) rows.add(new Comment(c.getLong(0),c.getString(1),c.getString(2),c.getString(3),c.getLong(4)));
        }return rows;
    }
    /** 检查正文非空与发言者身份，再按当前动态标识写入，返回后详情页重新查询评论。 */
    public void comment(long id,String body) {
        check(body,1,500,"评论");post(id);ContentValues row=new ContentValues();row.put("post_id",id);row.put("author_id",SELF);
        row.put("body",body.trim());row.put("created_at",System.currentTimeMillis());db.getWritableDatabase().insertOrThrow("social_comment",null,row);
    }
    /** 按评论标识和操作权限移除评论。 */
    public void deleteComment(long id) { db.getWritableDatabase().delete("social_comment","id=? AND author_id=?",new String[]{""+id,SELF}); }
    /** 按标识删除指定记录。 */
    public void delete(long id) {
        if(db.getWritableDatabase().delete("social_post","id=? AND author_id=?",new String[]{""+id,SELF})!=1)
            throw new IllegalArgumentException("只能删除自己的动态");
    }
    /** 把存储的可见性值转换成界面文字。 */
    public static String visibilityLabel(String value) { return switch(value) {case "FRIENDS"->"好友可见";case "PRIVATE"->"仅自己";default->"公开";}; }
    /** 配置显示文字和排版。 */
    private static String text(Cursor c,String column) {return c.getString(c.getColumnIndexOrThrow(column));}
}
