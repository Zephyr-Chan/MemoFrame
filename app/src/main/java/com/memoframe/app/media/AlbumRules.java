package com.memoframe.app.media;

import android.content.Context;
import android.content.ContentValues;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import com.memoframe.app.data.MemoryDb;
import java.util.*;

/** 使用相册规则限制可参与索引和回顾的媒体范围。
 * Source folders are identified by volume + relative path, not display name alone. */
public final class AlbumRules {
    public record Album(String key,String name,String path,int photos,int videos,boolean excluded) {}
    private final Context context;
    private final MemoryDb db;
    /** 保存数据库入口，查询和写入时复用这个连接管理器。 */
    public AlbumRules(Context context,MemoryDb db){this.context=context;this.db=db;}
    /** 用存储卷和相对路径区分同名相册，缺少路径时改用系统分组编号。 */
    public static String key(String volume,String path,String bucket){return volume+":"+(path==null||path.isBlank()?"bucket:"+bucket:path);}
    /** 判断照片是否属于排除的相册。 */
    public Set<String> excluded(){
        Set<String> keys=new HashSet<>();
        try(var c=db.getReadableDatabase().rawQuery("SELECT album_key FROM album_exclusion",null)){while(c.moveToNext())keys.add(c.getString(0));}
        return keys;
    }
    /** 遍历可见媒体并以相册键合并记录。排除集合单独读取，已排除的相册仍能在筛选页重新启用。 */
    public List<Album> discover(CancellationSignal cancel){
        Set<String> blocked=excluded();Map<String,Album> groups=new TreeMap<>();
        for(boolean video:new boolean[]{false,true}){
            if (video ? !VideoStore.allowed(context) : PhotoAccess.scope(context) == PhotoAccess.Scope.NONE) continue;
            for(String volume:MediaStore.getExternalVolumeNames(context)){
                var collection=video?MediaStore.Video.Media.getContentUri(volume):MediaStore.Images.Media.getContentUri(volume);
                try(var c=context.getContentResolver().query(collection,new String[]{"bucket_display_name","relative_path","bucket_id"},(android.os.Bundle)null,cancel)){
                    if(c==null)continue;
                    while(c.moveToNext()){
                        cancel.throwIfCanceled();String path=c.getString(1),key=key(volume,path,c.getString(2));
                        String name=c.getString(0)==null?"未命名相册":c.getString(0);
                        Album old=groups.getOrDefault(key,new Album(key,name,path==null?"":path,0,0,blocked.contains(key)));
                        groups.put(key,new Album(key,name,old.path(),old.photos()+(video?0:1),old.videos()+(video?1:0),old.excluded()));
                    }
                }
            }
        }
        try(var c=db.getReadableDatabase().rawQuery("SELECT album_key,display_name FROM album_exclusion",null)){
            while(c.moveToNext()){String key=c.getString(0);groups.putIfAbsent(key,new Album(key,c.getString(1),"当前不可见的相册",0,0,true));}
        }
        return List.copyOf(groups.values());
    }
    /**
     * 保存排除范围，让后续扫描和抽组共用这次相册选择。
     * 只有执行到 setTransactionSuccessful 才提交，提前抛错时 finally 结束事务并回滚。
     */
    public void save(List<Album> albums,Set<String> excluded){
        var sql=db.getWritableDatabase();sql.beginTransaction();
        try{
            sql.delete("album_exclusion",null,null);
            for(Album album:albums)if(excluded.contains(album.key())){
                ContentValues row=new ContentValues();row.put("album_key",album.key());row.put("display_name",album.name());row.put("updated_at",System.currentTimeMillis());
                sql.insertOrThrow("album_exclusion",null,row);
            }
            sql.setTransactionSuccessful();
        }finally{sql.endTransaction();}
    }
}
