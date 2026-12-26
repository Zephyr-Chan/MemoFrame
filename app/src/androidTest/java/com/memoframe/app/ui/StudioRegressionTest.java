package com.memoframe.app.ui;

import android.graphics.BitmapFactory;
import android.net.Uri;
import androidx.test.platform.app.InstrumentationRegistry;
import java.io.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudioRegressionTest {
    @Test public void worldMapOnlyShowsManualPlanEntryAndOpensCityBook()throws Exception{
        var inst=InstrumentationRegistry.getInstrumentation();var context=inst.getTargetContext();
        var phone=androidx.test.uiautomator.UiDevice.getInstance(inst);
        var map=inst.startActivitySync(new android.content.Intent(context,TripActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            var cities=phone.wait(androidx.test.uiautomator.Until.findObject(androidx.test.uiautomator.By.text("城市手账")),15000);
            assertNotNull(cities);
            assertTrue(phone.hasObject(androidx.test.uiautomator.By.textContains("我的行程")));
            assertFalse(phone.hasObject(androidx.test.uiautomator.By.text(java.util.regex.Pattern.compile(".*年.*月行程"))));

            var monitor=inst.addMonitor(CityJournalActivity.class.getName(),null,false);
            try{
                cities.click();
                var book=inst.waitForMonitorWithTimeout(monitor,10000);assertNotNull(book);
                try{
                    assertTrue(phone.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.textContains("同一天")),8000));
                }finally{inst.runOnMainSync(book::finish);}
            }finally{inst.removeMonitor(monitor);}
        }finally{inst.runOnMainSync(map::finish);}
    }
    @Test public void journalOpensAndRendersSelectedCover()throws Exception{
        var inst=InstrumentationRegistry.getInstrumentation();
        var context=inst.getTargetContext();
        var stores=com.memoframe.app.data.Stores.get(context);
        if(stores.memories.selectable().isEmpty())stores.demo.load(java.time.LocalDate.now());
        var chosen=stores.memories.selectable().get(0);
        var phone=androidx.test.uiautomator.UiDevice.getInstance(inst);
        var journal=inst.startActivitySync(new android.content.Intent(context,YearJournalActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("selection",new long[]{chosen.id()}));
        try{
            assertTrue(phone.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.text("排成海报")),10000));
            var monitor=inst.addMonitor(EditorialActivity.class.getName(),null,false);
            try{
                var make=phone.findObject(androidx.test.uiautomator.By.text("排成海报"));
                make.click();
                var preview=inst.waitForMonitorWithTimeout(monitor,8000);
                assertNotNull(preview);
                try{
                    assertTrue(phone.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.textContains("点缩略图")),10000));
                }finally{inst.runOnMainSync(preview::finish);}
            }finally{inst.removeMonitor(monitor);}
        }finally{inst.runOnMainSync(journal::finish);}
    }
    @Test public void exportMotionAndConvertItsEmbeddedClipToGif()throws Exception{
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        Uri original=Uri.parse("android.resource://"+context.getPackageName()+"/"+com.memoframe.app.R.raw.lake);
        var signal=new android.os.CancellationSignal();
        var output=File.createTempFile("roundtrip",".MP.jpg",context.getCacheDir());
        try{
            try(var source=new MotionClip(context,original,false);var stream=new FileOutputStream(output)){
                assertTrue(source.duration>=1200);
                source.motion(context,stream,200,1000,700,signal);
            }
            var still=BitmapFactory.decodeFile(output.getPath());
            assertNotNull(still);still.recycle();
            try(var embedded=new MotionClip(context,Uri.fromFile(output),true);var stream=new ByteArrayOutputStream()){
                assertEquals(1000,embedded.duration,100);
                embedded.gif(stream,100,600,signal);
                byte[] gif=stream.toByteArray();
                assertEquals("GIF89a",new String(gif,0,6,java.nio.charset.StandardCharsets.US_ASCII));
                var animation=android.graphics.ImageDecoder.decodeDrawable(android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(gif)));
                assertTrue(animation instanceof android.graphics.drawable.AnimatedImageDrawable);
            }
        }finally{output.delete();}
    }
    @Test public void itineraryIsManualAndGuideImportIsAtomic(){
        var context=InstrumentationRegistry.getInstrumentation().getTargetContext();
        String file="itinerary-"+java.util.UUID.randomUUID()+".db";
        try(var db=new com.memoframe.app.data.MemoryDb(context,file)){
            var store=new com.memoframe.app.trip.TripStore(db,new com.memoframe.app.media.AssetStore(context));
            long id=store.create("沿江",10,20);
            db.getWritableDatabase().execSQL("UPDATE trip SET auto_key='legacy' WHERE id=?",new Object[]{id});
            assertTrue(store.manual().isEmpty());assertEquals(1,store.legacy().size());
            store.adopt(id);assertEquals(1,store.manual().size());
            store.importGuide(id,"轮渡 | 买票\n江滩\n\n东湖 | 租车");
            assertEquals(2,store.stops(id).get(2).day());assertEquals("买票",store.stops(id).get(0).note());
            assertThrows(IllegalArgumentException.class,()->store.importGuide(id,"甲\n| 无地点"));
            assertEquals(3,store.stops(id).size());
            store.delete(id);assertTrue(store.stops(id).isEmpty());
        }finally{context.deleteDatabase(file);}
    }
}
