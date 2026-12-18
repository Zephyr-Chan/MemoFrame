package com.memoframe.app;

import android.content.ContentValues;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.*;
import com.memoframe.app.revisit.ReviewLibrary;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class OrganizerTest {
    @Test public void calendarMatchesGalleryAndTotalsSeparatePendingFromConfirmed() throws Exception {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = UUID.randomUUID() + ".db";
        try (var db = new MemoryDb(context,name)) {
            var organ = new Organizer(db);
            var media = new MediaLibrary(context,db);
            var review = new ReviewLibrary(context,db,media);
            var videos = new VideoStore(context,db);
            LocalDate leap = LocalDate.of(2024,2,29);
            int i=0;
            for (LocalDate date : List.of(leap,leap,leap.plusDays(1),leap.minusDays(2))) {
                long at = date.atTime(23,59).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
                var values = MediaLibrary.asset("content://synthetic/" + ++i,"MEDIASTORE","image","image/png",125,at,"TAKEN");
                values.put("created_at",at);
                if (i==4) values.put("source_access","UNAVAILABLE");
                db.getWritableDatabase().insertOrThrow("media_asset",null,values);
            }
            var days=organ.calendar(YearMonth.of(2024,2));
            assertEquals(1,days.size());
            assertEquals(2,days.get(leap).count());
            assertEquals(media.galleryIds("",leap,"")[0],days.get(leap).cover());
            assertEquals(YearMonth.of(2024,3),organ.latestMonth());
            review.seen(1);
            media.favorite(1,true);
            var matching = new Organizer(db,"favorites","image");
            assertEquals(List.of(YearMonth.of(2024,2)),matching.months());
            assertEquals(YearMonth.of(2024,2),matching.latestMonth());
            assertEquals(1,matching.calendar(YearMonth.of(2024,2)).get(leap).count());
            media.review(2,"trash");
            var totals=organ.totals(false);
            assertEquals(3,totals.total());
            assertEquals(1,totals.favorite());
            assertEquals(1,totals.viewed());
            assertEquals(1,totals.pending());
            assertEquals(125,totals.pendingBytes());
            assertEquals(0,totals.trashed());
            assertEquals(0,totals.trashBytes());
            assertTrue(videos.feed("all").isEmpty());
            videos.demos();
            var first=videos.feed("demo").get(0);
            videos.seen(first.id());
            videos.favorite(first.id(),true);
            videos.demos();
            assertEquals(2,organ.totals(true).total());
            assertEquals(1,organ.totals(true).viewed());
            assertEquals(1,organ.totals(true).favorite());
            assertEquals(3,media.galleryIds("",null,"").length);
            assertEquals(1,videos.feed("favorites").size());
            try { videos.mark(first.id(),true); fail("demo is protected"); } catch (IllegalArgumentException expected) { }
        } finally { context.deleteDatabase(name); }
    }

    @Test public void mediaStoreVideoAndPhotoIndexesNeverMix() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();
        var context=inst.getTargetContext();
        String name=UUID.randomUUID()+".db";
        var resolver=context.getContentResolver();
        var values=new ContentValues();
        values.put("_display_name","memo-video-"+UUID.randomUUID()+".mp4");
        values.put("mime_type","video/mp4");
        values.put("relative_path","Movies/MemoFrameFixtures");
        values.put("is_pending",1);
        var uri=resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),values);
        assertNotNull(uri);
        try (var db=new MemoryDb(context,name)) {
            try (var source=context.getResources().openRawResource(R.raw.sail);
                 var stream=resolver.openOutputStream(uri)) {
                byte[] buffer=new byte[16384];
                for(int n; (n=source.read(buffer))!=-1;) stream.write(buffer,0,n);
            }
            values.clear();
            values.put("is_pending",0);
            resolver.update(uri,values,null,null);
            var videos=new VideoStore(context,db);
            if(!videos.allowed()) inst.getUiAutomation().grantRuntimePermission(context.getPackageName(),VideoStore.permissions()[0]);
            videos.scan(new CancellationSignal());
            var clip=videos.feed("all").stream().filter(item->item.uri().equals(uri)).findFirst().orElseThrow();
            assertEquals(0,new MediaLibrary(context,db).galleryIds("",null,"").length);
            videos.favorite(clip.id(),true);
            try { videos.mark(clip.id(),true); fail("favorite is protected"); } catch (IllegalArgumentException expected) { }
            videos.favorite(clip.id(),false);
            videos.mark(clip.id(),true);
            assertEquals(1,videos.feed("queue").size());
            assertFalse(videos.confirm(clip.id()));
            videos.mark(clip.id(),false);
            assertTrue(videos.feed("queue").isEmpty());
            assertTrue(videos.feed("all").stream().anyMatch(item->item.id()==clip.id()));
        } finally {
            resolver.delete(uri,null,null);
            context.deleteDatabase(name);
        }
    }
}
