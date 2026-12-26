package com.memoframe.app;

import androidx.test.platform.app.InstrumentationRegistry;
import com.memoframe.app.ai.LocalVision;
import com.memoframe.app.data.MemoryDb;
import com.memoframe.app.media.AssetStore;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.MediaOutput;
import com.memoframe.app.media.VideoStore;
import com.memoframe.app.revisit.ReviewRange;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import java.io.IOException;
import java.time.LocalDate;
import com.memoframe.app.memory.MemoryStore;
import com.memoframe.app.trip.PlaceIndexer;
import com.memoframe.app.social.CommunityClient;
import java.nio.file.Files;
import java.util.UUID;
import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class NewFeaturesTest {
    @Test public void postSearchKeepsVisibilityAndTreatsPunctuationLiterally() throws Exception {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "post-search-" + UUID.randomUUID() + ".db";
        try (var db = new MemoryDb(context, name)) {
            var feed = new com.memoframe.app.social.SocialStore(db, new MediaLibrary(context, db), new AssetStore(context));
            feed.profile("LightKeeper", "", "", "", null);
            feed.publish("Morning walk", "宁波", "PUBLIC", java.util.List.of());
            feed.publish("Private draft", "宁波", "PRIVATE", java.util.List.of());
            assertEquals(1, feed.feed("all", 0, "lightkeeper").size());
            assertEquals(1, feed.feed("all", 0, "宁波").size());
            assertEquals(2, feed.feed("mine", 0, "宁波").size());
            assertTrue(feed.feed("all", 0, "Private").isEmpty());
            assertTrue(feed.feed("all", 0, "' OR 1=1 --").isEmpty());
        } finally {
            context.deleteDatabase(name);
        }
    }

    @Test public void videoPreviewAndPlayerIncludeBothDateBoundaries() {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name = "video-range-" + UUID.randomUUID() + ".db";
        var day = LocalDate.of(2026, 1, 31);
        var range = new ReviewRange(day, day.plusDays(1));
        try (var db = new MemoryDb(context, name)) {
            var videos = new VideoStore(context, db);
            for (long time : new long[]{range.fromMillis() - 1, range.fromMillis(), range.untilMillis() - 1, range.untilMillis()}) {
                db.getWritableDatabase().execSQL("INSERT INTO video_asset(uri,source,name,captured_at) VALUES(?,'PICKER','clip',?)",
                        new Object[]{"content://fixture/" + time, time});
            }
            assertEquals(4, videos.feed("all", ReviewRange.all()).size());
            var selected = videos.feed("all", range);
            assertEquals(2, selected.size());
            assertEquals(range.untilMillis() - 1, selected.get(0).captured());
            assertEquals(range.fromMillis(), selected.get(1).captured());
        } finally {
            context.deleteDatabase(name);
        }
    }

    @Test public void failedOrCancelledPublicationRemovesOnlyItsPendingEntry() throws Exception {
        var context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        var collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        for (boolean cancel : new boolean[]{false, true}) {
            String name = "output-test-" + UUID.randomUUID() + ".jpg";
            var signal = new CancellationSignal();
            try {
                MediaOutput.publish(context, collection, "Pictures/MemoFrame", name, "image/jpeg", signal, stream -> {
                    stream.write(1);
                    if (cancel) signal.cancel();
                    else throw new IOException("fixture");
                });
                fail("A partial file must not be published");
            } catch (android.os.OperationCanceledException expected) {
                assertTrue(cancel);
            } catch (IOException expected) {
                assertFalse(cancel);
                assertEquals("fixture", expected.getMessage());
            }
            var query = new android.os.Bundle();
            query.putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE);
            query.putString(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION, MediaStore.MediaColumns.DISPLAY_NAME + "=?");
            query.putStringArray(android.content.ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, new String[]{name});
            try (var rows = context.getContentResolver().query(collection,
                    new String[]{MediaStore.MediaColumns._ID}, query, null)) {
                assertNotNull(rows);
                assertEquals(0, rows.getCount());
            }
        }
    }

    @Test public void gpsCheckpointsAndManualLocationSurviveRescan() throws Exception {
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String name="gps-test-"+UUID.randomUUID()+".db";var assets=new AssetStore(context);
        var located=assets.newImageFile();var untagged=assets.newImageFile();
        try(MemoryDb db=new MemoryDb(context,name)) {
            android.graphics.Bitmap plain=android.graphics.Bitmap.createBitmap(48,48,android.graphics.Bitmap.Config.ARGB_8888);
            try(var out=new java.io.FileOutputStream(located)){plain.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,out);}
            try(var out=new java.io.FileOutputStream(untagged)){plain.compress(android.graphics.Bitmap.CompressFormat.JPEG,90,out);}
            plain.recycle();var exif=new androidx.exifinterface.media.ExifInterface(located.getAbsolutePath());exif.setLatLong(31.2,121.5);exif.saveAttributes();
            long[] ids=new long[2];int index=0;
            for(var file:new java.io.File[]{located,untagged}){
                var row=MediaLibrary.asset(null,"CAPTURE","gps-fixture.jpg","image/jpeg",file.length(),System.currentTimeMillis(),"TAKEN");row.put("private_path",assets.relative(file));row.put("created_at",System.currentTimeMillis());ids[index++]=db.getWritableDatabase().insertOrThrow("media_asset",null,row);
            }
            var media=new MediaLibrary(context,db);var indexer=new PlaceIndexer(context,db,new MemoryStore(db,media,assets));
            var first=indexer.scan(new android.os.CancellationSignal(),ignored->{},false);
            assertEquals(2,first.examined());assertEquals(1,first.found());assertEquals(0,first.unreadable());
            var again=indexer.scan(new android.os.CancellationSignal(),ignored->{},false);assertEquals(0,again.examined());
            var places=new com.memoframe.app.media.PhotoPlaceStore(db,media);places.save(ids[0],40,116,"manual");
            indexer.scan(new android.os.CancellationSignal(),ignored->{},true);
            var item=places.album().located().get(0);assertEquals(40,item.latitude(),.001);assertEquals("manual",item.label());
        }finally{context.deleteDatabase(name);located.delete();untagged.delete();}
    }
    @Test public void exactCopiesMatchAcrossDatesAndAlbums()throws Exception{
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();String name="similar-"+UUID.randomUUID()+".db";
        var assets=new AssetStore(context);var files=new java.io.File[]{assets.newImageFile(),assets.newImageFile()};
        try(MemoryDb db=new MemoryDb(context,name)){
            for(int i=0;i<2;i++){
                try(var input=context.getAssets().open("demo/coast.jpg")){Files.copy(input,files[i].toPath());}
                var row=MediaLibrary.asset(null,"CAPTURE","copy-"+i,"image/jpeg",files[i].length(),System.currentTimeMillis()-i*10L*86400000,"TAKEN");
                row.put("private_path",assets.relative(files[i]));row.put("bucket_name",i==0?"Camera":"Downloads");row.put("created_at",System.currentTimeMillis());db.getWritableDatabase().insertOrThrow("media_asset",null,row);
            }
            var scanner=new com.memoframe.app.media.SimilarPhotos(context,db,new MediaLibrary(context,db));
            var signal=new android.os.CancellationSignal();var first=scanner.analyze(1,signal,ignored->{});assertTrue(first.groups().isEmpty());
            var next=scanner.analyze(0,signal,ignored->{});assertEquals(1,next.groups().size());assertEquals(2,next.groups().get(0).size());
        }finally{context.deleteDatabase(name);for(var file:files)file.delete();}
    }

    @Test public void localDetectorRunsWithBundledModel()throws Exception{
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();int count=0;
        try(var vision=new LocalVision(context)){
            for(String name:new String[]{"street.jpg","tea.jpg","coast.jpg","field.jpg","night.jpg"}){
                try(var input=context.getAssets().open("demo/"+name)){
                    var image=android.graphics.BitmapFactory.decodeStream(input);
                    var scaled=android.graphics.Bitmap.createScaledBitmap(image,512,Math.max(1,image.getHeight()*512/image.getWidth()),true);
                    try{var result=vision.detect(scaled);count+=result.size();android.util.Log.i("MemoFrameVisionTest",name+": "+LocalVision.describe(result));}finally{if(scaled!=image)scaled.recycle();image.recycle();}
                }
            }
        }
        assertTrue("At least one supported subject expected in bundled photos",count>0);
    }
    @Test public void androidClientRegistersAuthenticatesAndPublishes()throws Exception{
        var original=InstrumentationRegistry.getInstrumentation().getTargetContext();String suffix=UUID.randomUUID().toString();
        var context=new android.content.ContextWrapper(original){@Override public android.content.SharedPreferences getSharedPreferences(String name,int mode){return original.getSharedPreferences(name+suffix,mode);}};
        var client=new CommunityClient(context);client.endpoint("http://10.0.2.2:8766");
        try{
            String user="android-"+suffix;client.authenticate(true,user,"test-password-123","Device Fixture");assertTrue(client.signedIn());
            assertEquals(client.id(),client.request("GET","/me",null).getString("id"));
            long post=client.request("POST","/posts",new JSONObject().put("body","device fixture").put("visibility","PRIVATE").put("key",suffix)).getLong("id");
            assertEquals(post,client.request("GET","/posts?scope=mine",null).getJSONArray("items").getJSONObject(0).getLong("id"));
            client.request("DELETE","/posts/"+post,null);
            long album=client.request("POST","/albums",new JSONObject().put("title","Android Integration")).getLong("id");
            String path="/albums/"+album;
            try{
                byte[] raw;
                try(var input=original.getAssets().open("demo/coast.jpg")){raw=input.readAllBytes();}
                var encoded=android.util.Base64.encodeToString(raw,android.util.Base64.NO_WRAP);
                client.request("POST",path+"/photos",new JSONObject().put("photos",new org.json.JSONArray().put(encoded)));
                JSONObject result=client.request("GET",path,null);
                assertEquals("OWNER",result.getString("role"));
                var image=result.getJSONArray("photos").getJSONObject(0);
                assertEquals(client.id(),image.getString("actor"));
                assertArrayEquals(raw,client.albumPhoto(album,image.getLong("id")));
                client.request("DELETE",path+"/photos/"+image.getLong("id"),null);
                assertEquals(0,client.request("GET",path,null).getJSONArray("photos").length());
            }finally{client.request("DELETE",path,null);}
            client.logout();assertFalse(client.signedIn());
            client.authenticate(false,user,"test-password-123","");assertTrue(client.signedIn());client.logout();
        }finally{client.clearSession();original.deleteSharedPreferences("online_community"+suffix);}
    }
}
