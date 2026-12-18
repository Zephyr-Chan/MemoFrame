package com.memoframe.app;

import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AlbumRules;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.revisit.ReviewLibrary;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class AlbumRulesStoreTest {
    @Test public void excludesFoldersBeforeGroupingAndRestoresWithoutDeletingAssets(){
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="album-rules-"+UUID.randomUUID()+".db";
        String camera="external_primary:DCIM/Camera/",wechat="external_primary:Pictures/Images/",sd="sdcard:Pictures/Images/";
        try(MemoryDb db=new MemoryDb(context,name)){
            var sql=db.getWritableDatabase();long now=LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli();
            for(int i=0;i<3;i++){
                var row=MediaLibrary.asset("content://fixture/"+i,"PICKER","test-"+i+".jpg","image/jpeg",40,now,"TAKEN");
                row.put("album_key",i==0?camera:i==1?wechat:sd);row.put("bucket_name",i==0?"Camera":"Images");
                row.put("created_at",now);row.put("source_access","AVAILABLE");
                sql.insertOrThrow("media_asset",null,row);
            }
            var media=new MediaLibrary(context,db);var review=new ReviewLibrary(context,db,media);var rules=new AlbumRules(context,db);
            List<AlbumRules.Album> albums=List.of(new AlbumRules.Album(camera,"Camera","DCIM/Camera/",1,0,false),
                    new AlbumRules.Album(wechat,"Images","Pictures/Images/",1,0,false),new AlbumRules.Album(sd,"Images","Pictures/Images/",1,0,false));
            assertEquals(3,media.galleryIds("",null,"").length);
            rules.save(albums,Set.of(wechat));
            assertEquals(2,review.group(ReviewLibrary.Category.ALL,LocalDate.now(),20).size());
            assertArrayEquals(new long[]{3,1},media.galleryIds("",null,""));
            assertEquals(2,review.restore(new long[]{1,2,3}).size());
            assertEquals(3,android.database.DatabaseUtils.longForQuery(sql,"SELECT count(*) FROM media_asset",null));
            rules.save(albums,Set.of());
            assertEquals(3,review.group(ReviewLibrary.Category.ALL,LocalDate.now(),20).size());
            assertTrue(rules.excluded().isEmpty());
        }finally{context.deleteDatabase(name);}
    }
}
