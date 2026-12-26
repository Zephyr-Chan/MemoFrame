package com.memoframe.app.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.MediaLibrary;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class ReviewLayoutTest {
    @Test public void timelineArrowsMoveMonthsAndModeUsesOneToggle() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();var context=inst.getTargetContext();
        var device=UiDevice.getInstance(inst);String pkg=context.getPackageName();
        Activity activity=inst.startActivitySync(new Intent(context,CalendarActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"month_title").text(java.util.regex.Pattern.compile("[0-9]{2}"))),8000));
            var month=device.findObject(By.res(pkg,"month_title"));int before=Integer.parseInt(month.getText());
            device.findObject(By.res(pkg,"date_next")).click();
            String expected=String.format(java.util.Locale.ROOT,"%02d",before%12+1);
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"month_title").text(expected)),5000));
            assertTrue(device.hasObject(By.res(pkg,"month_now").text("年份")));
            device.findObject(By.res(pkg,"month_now")).click();
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"month_now").text("月份")),5000));
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"year_months")),5000));
            assertFalse(device.hasObject(By.res(pkg,"month_jump")));
            assertFalse(device.hasObject(By.res(pkg,"mode_year")));
            assertFalse(device.hasObject(By.res(pkg,"mode_month")));
        } finally {inst.runOnMainSync(activity::finish);}
    }
    @Test public void nearbyDayGridOpensAndHeatmapPaintsCalendar() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();var context=inst.getTargetContext();
        var stores=Stores.get(context);var file=stores.assets.newImageFile();long id=-1;Activity day=null,stats=null,recall=null;
        var device=UiDevice.getInstance(inst);
        // Clean only fixtures left by a previous process crash, never album files.
        try(var rows=stores.db.getReadableDatabase().rawQuery("SELECT id,private_path FROM media_asset WHERE source_kind='CAPTURE' AND display_name LIKE 'regression-%'",null)) {
            while(rows.moveToNext()) {
                String path=rows.getString(1);
                if(path!=null)new java.io.File(context.getFilesDir(),path).delete();
                stores.db.getWritableDatabase().delete("media_asset","id=?",new String[]{rows.getString(0)});
            }
        }
        try {
            try(var input=context.getAssets().open("demo/tea.jpg")){Files.copy(input,file.toPath());}
            var row=MediaLibrary.asset(null,"CAPTURE","regression-"+UUID.randomUUID(),"image/jpeg",file.length(),System.currentTimeMillis(),"TAKEN");
            row.put("private_path",stores.assets.relative(file));row.put("created_at",System.currentTimeMillis());
            id=stores.db.getWritableDatabase().insertOrThrow("media_asset",null,row);
            var monitor=inst.addMonitor(DayStackActivity.class.getName(),null,false);
            recall=inst.startActivitySync(new Intent(context,RecallActivity.class).putExtra("ids",new long[]{id}).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                assertTrue(device.wait(Until.hasObject(By.res(context.getPackageName(),"photo")),8000));
                device.waitForIdle();
                device.findObject(new androidx.test.uiautomator.UiSelector().resourceId(context.getPackageName()+":id/photo")).pinchIn(70,30);
                day=inst.waitForMonitorWithTimeout(monitor,8000);
                assertNotNull("pinch must open the nearby day grid",day);
            } finally {inst.removeMonitor(monitor);}
            assertTrue("day grid remains open",device.wait(Until.hasObject(By.textContains("个日期")),8000));
            assertFalse(day.isFinishing());
            inst.runOnMainSync(day::finish);
            stats=inst.startActivitySync(new Intent(context,StatsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(device.wait(Until.hasObject(By.textContains("次")),8000));
            device.waitForIdle();inst.waitForIdleSync();
            var view=(ContributionView)stats.findViewById(R.id.stats_heatmap);
            inst.runOnMainSync(()->{
                assertTrue("heatmap width="+view.getWidth(),view.getWidth()>0);
                assertTrue("heatmap height="+view.getHeight(),view.getHeight()>0);
                Bitmap bitmap=Bitmap.createBitmap(view.getWidth(),view.getHeight(),Bitmap.Config.ARGB_8888);
                view.draw(new Canvas(bitmap));
                int cells=0;for(int y=0;y<bitmap.getHeight();y+=3)for(int x=0;x<bitmap.getWidth();x+=3)
                    if(bitmap.getPixel(x,y)==0xffedf0f2)cells++;
                bitmap.recycle();assertTrue("empty calendar cells must still be visible",cells>500);
            });
        } finally {
            Activity a=day,b=stats,c=recall;inst.runOnMainSync(()->{if(a!=null)a.finish();if(b!=null)b.finish();if(c!=null)c.finish();});
            inst.waitForIdleSync();
            if(id>0){stores.db.getWritableDatabase().delete("review_activity","media_kind='PHOTO' AND asset_id=?",new String[]{""+id});stores.db.getWritableDatabase().delete("media_asset","id=?",new String[]{""+id});}
            file.delete();
        }
    }
}
