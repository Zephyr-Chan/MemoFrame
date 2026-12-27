package com.memoframe.app.social;

import android.content.ContentValues;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import java.util.List;

/** 在本机数据库增删示例动态，方便游客体验与课堂演示。
 * Clearly labeled fictional examples use only bundled, licensed images. */
public final class SocialExamples {
    private final Stores stores;
    /** 初始化 SocialExamples，将本机数据仓库保存在实例中。 */
    public SocialExamples(Stores stores){this.stores=stores;}
    /**
     * 加入当前集合。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public synchronized void add() throws java.io.IOException {
        stores.demo.loadExpanded(java.time.LocalDate.now());
        List<Photo> photos=stores.media.read("SELECT a.* FROM media_asset a WHERE a.private_path LIKE 'assets/demo-v1/%' ORDER BY a.id");
        if(photos.size()<9)throw new IllegalStateException("Demo photos missing");
        var sql=stores.db.getWritableDatabase();long now=System.currentTimeMillis();sql.beginTransaction();
        try{
            String[] subjects={"demo:lin","demo:yu","demo:zhou"},names={"林间 · 演示","小屿 · 演示","周末散步 · 演示"};
            for(int i=0;i<subjects.length;i++){
                ContentValues account=new ContentValues();account.put("id",subjects[i]);account.put("display_name",names[i]);
                account.put("bio","虚构演示人物");account.put("avatar_asset_id",photos.get(i*3).id());account.put("created_at",now);account.put("updated_at",now);
                sql.insertWithOnConflict("social_account",null,account,android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
                ContentValues friend=new ContentValues();friend.put("owner_id",SocialStore.SELF);friend.put("friend_id",subjects[i]);
                friend.put("status","ACCEPTED");friend.put("updated_at",now);sql.insertWithOnConflict("social_friend",null,friend,android.database.sqlite.SQLiteDatabase.CONFLICT_IGNORE);
            }
            String[] bodies={"海风把一天吹得很慢。沿着潮线走走，才发现光一直在变化。","巷子尽头的石桥，值得停下来等一盏灯亮。",
                    "今天没有特别的事。\n喝一杯茶，把心里的事情放轻一点。","把最后一点晚光留在照片里。下一次再来，想沿着这片草坡走得更远。",
                    "给自己的小记：最近喜欢的蓝色，和一个安静的周末。"};
            String[] authors={subjects[0],subjects[1],subjects[2],subjects[0],SocialStore.SELF};
            int[][] indices={{0,2,8},{3,5},{},{6,7},{8,2}};
            for(int i=0;i<bodies.length;i++){
                String key="example-v1-"+i;
                try(var c=sql.rawQuery("SELECT id FROM social_post WHERE local_key=?",new String[]{key})){if(c.moveToFirst())continue;}
                ContentValues post=new ContentValues();post.put("author_id",authors[i]);post.put("body",bodies[i]);post.put("place",i==0?"海边 · 演示地点":"");
                post.put("visibility",i==4?"PRIVATE":i==3?"FRIENDS":"PUBLIC");post.put("local_key",key);post.put("is_demo",1);
                post.put("created_at",now-i*3_600_000L);post.put("updated_at",now);long id=sql.insertOrThrow("social_post",null,post);
                for(int j=0;j<indices[i].length;j++){
                    ContentValues photo=new ContentValues();photo.put("post_id",id);photo.put("asset_id",photos.get(indices[i][j]).id());photo.put("sort_order",j);
                    sql.insertOrThrow("social_post_photo",null,photo);
                }
                if(i==0){ContentValues comment=new ContentValues();comment.put("post_id",id);comment.put("author_id",subjects[1]);comment.put("body","演示评论：这组海岸的颜色很好看。");comment.put("created_at",now);
                    sql.insertOrThrow("social_comment",null,comment);}
            }
            sql.setTransactionSuccessful();
        }finally{sql.endTransaction();}
        stores.preferences.edit().putBoolean("social_examples_initialized",true).apply();
    }
    /**
     * 移除本机演示动态及其附属记录，保留用户自行创建的帖子。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public synchronized void remove(){
        var sql=stores.db.getWritableDatabase();sql.beginTransaction();
        try{sql.delete("social_post","is_demo=1",null);sql.delete("social_friend","owner_id=? AND friend_id LIKE 'demo:%'",new String[]{SocialStore.SELF});sql.setTransactionSuccessful();}
        finally{sql.endTransaction();}
        stores.preferences.edit().putBoolean("social_examples_initialized",true).apply();
    }
}
