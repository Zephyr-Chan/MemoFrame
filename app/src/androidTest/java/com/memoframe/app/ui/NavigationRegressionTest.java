package com.memoframe.app.ui;

import android.app.Activity;
import android.content.Intent;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.MediaLibrary;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class NavigationRegressionTest {
    @Test public void guestAndLibraryToolsReturnWithoutExiting() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();var context=inst.getTargetContext();
        var device=UiDevice.getInstance(inst);String pkg=context.getPackageName();
        var prefs=Stores.get(context).preferences;boolean oldEntry=prefs.getBoolean("entry_mode_chosen",false);
        Activity welcome=null, main=null;var monitor=inst.addMonitor(MainActivity.class.getName(),null,false);
        try {
            assertFalse("Test requires a signed-out emulator",new com.memoframe.app.social.CommunityClient(context).signedIn());
            welcome=inst.startActivitySync(new Intent(context,WelcomeActivity.class).putExtra("choose",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"welcome_guest")),8000));
            device.findObject(By.res(pkg,"welcome_guest")).click();main=inst.waitForMonitorWithTimeout(monitor,8000);assertNotNull(main);
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"nav_library")),8000));
            device.findObject(By.res(pkg,"nav_library")).click();
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"media_tools")),8000));
            for(String tool:new String[]{"待清理","相似建议","滑动回顾"}){
                device.findObject(By.res(pkg,"media_tools")).click();
                var option=device.wait(Until.findObject(By.text(tool)),5000);assertNotNull(tool,option);option.click();
                assertTrue(device.wait(Until.gone(By.res(pkg,"media_tools")),5000));
                device.pressBack();assertTrue("Return from "+tool,device.wait(Until.hasObject(By.res(pkg,"media_tools")),10000));
            }
            Activity host=main;
            var calendar=inst.addMonitor(CalendarActivity.class.getName(),null,false);
            try{
                inst.runOnMainSync(()->host.findViewById(R.id.filter).performClick());
                Activity picker=inst.waitForMonitorWithTimeout(calendar,8000);assertNotNull(picker);
                assertTrue(device.wait(Until.hasObject(By.res(pkg,"confirm_date").enabled(true)),8000));
                device.findObject(By.res(pkg,"confirm_date")).click();
                assertTrue(device.wait(Until.hasObject(By.res(pkg,"media_tools")),8000));
                inst.runOnMainSync(()->assertTrue(((android.widget.Button)host.findViewById(R.id.filter)).getText().toString().contains("×")));
            } finally {inst.removeMonitor(calendar);}
        } finally{
            inst.removeMonitor(monitor);Activity a=welcome,b=main;inst.runOnMainSync(()->{if(a!=null&&!a.isFinishing())a.finish();if(b!=null&&!b.isFinishing())b.finish();});
            prefs.edit().putBoolean("entry_mode_chosen",oldEntry).apply();
        }
    }
    @Test public void magazineEmptyRangeStopsAndKeepsDates() throws Exception {
        var inst=InstrumentationRegistry.getInstrumentation();var context=inst.getTargetContext();var stores=Stores.get(context);
        var device=UiDevice.getInstance(inst);String pkg=context.getPackageName(),album="empty-range-"+UUID.randomUUID();
        var file=stores.assets.newImageFile();Activity activity=null;long id=-1;
        try{
            try(var input=context.getAssets().open("demo/coast.jpg")){Files.copy(input,file.toPath());}
            var row=MediaLibrary.asset(null,"CAPTURE",album+".jpg","image/jpeg",file.length(),978307200000L,"TAKEN");
            row.put("private_path",stores.assets.relative(file));row.put("bucket_name",album);row.put("created_at",System.currentTimeMillis());id=stores.db.getWritableDatabase().insertOrThrow("media_asset",null,row);
            activity=inst.startActivitySync(new Intent(context,MagazineActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"tool_menu")),8000));
            org.junit.Assert.assertTrue(device.wait(Until.hasObject(By.textContains("杂志")),8000));
            device.findObject(By.res(pkg,"tool_menu")).click();
            var entry=device.wait(Until.findObject(By.text("按相册和时间选片")),8000);if(entry==null){device.pressBack();device.findObject(By.res(pkg,"tool_menu")).click();entry=device.wait(Until.findObject(By.text("按相册和时间选片")),8000);}assertNotNull(entry);entry.click();
            var option=device.wait(Until.findObject(By.text(album)),8000);assertNotNull(option);option.click();
            var confirm=device.wait(Until.findObject(By.text("筛选照片")),5000);assertNotNull(confirm);confirm.click();
            assertTrue(device.wait(Until.hasObject(By.textContains("0 张照片")),8000));
            assertFalse(device.hasObject(By.text("筛选照片")));
            device.findObject(By.res(pkg,"tool_menu")).click();assertNotNull(device.wait(Until.findObject(By.text("调整日期范围")),5000));
            device.findObject(By.text("调整日期范围")).click();assertTrue(device.wait(Until.hasObject(By.text("筛选照片")),5000));device.pressBack();
        }finally{if(activity!=null){Activity a=activity;inst.runOnMainSync(a::finish);}if(id>0)stores.db.getWritableDatabase().delete("media_asset","id=?",new String[]{""+id});file.delete();}
    }
}
