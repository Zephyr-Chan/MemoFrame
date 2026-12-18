package com.memoframe.app.ui;

import android.content.Intent;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import com.memoframe.app.MainActivity;
import com.memoframe.app.data.Stores;
import org.junit.Test;
import static org.junit.Assert.*;

public class VideoUiTest {
    @Test public void verticalPagingPausesAndRemembersLastVideoWithoutEnteringPhotoIndex() throws Exception {
        var inst = InstrumentationRegistry.getInstrumentation();
        var context = inst.getTargetContext();
        var device = UiDevice.getInstance(inst);
        var config = androidx.test.uiautomator.Configurator.getInstance();
        long was = config.getWaitForIdleTimeout();
        String pkg = context.getPackageName();
        var stores = Stores.get(context);
        String scope = stores.preferences.getString("video_scope","all");
        String recallMode = stores.preferences.getString("recall_entry","photo");
        long last = stores.preferences.getLong("video_id_demo",-1);
        stores.preferences.edit().putString("video_scope","demo").remove("video_id_demo").commit();
        var activity = inst.startActivitySync(new Intent(context,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        try {
            // The seek bar is continuously publishing playback position, so the window is never idle for a full second.
            config.setWaitForIdleTimeout(300);
            var video = By.res(pkg,"review_videos");
            device.wait(Until.findObject(video),10000).click();
            device.wait(Until.findObject(By.text("开始视频回顾")),10000).click();
            assertTrue(device.wait(Until.hasObject(By.text("落日航线")),10000));
            var progress = new java.util.concurrent.atomic.AtomicInteger(0);
            long timeout = android.os.SystemClock.elapsedRealtime()+10000;
            while (progress.get() == 0 && android.os.SystemClock.elapsedRealtime() < timeout) {
                inst.runOnMainSync(() -> progress.set(((android.widget.SeekBar)activity.findViewById(
                        com.memoframe.app.R.id.video_seek)).getProgress()));
                android.os.SystemClock.sleep(120);
            }
            assertTrue("Playback clock should advance",progress.get()>0);
            assertFalse(device.hasObject(By.res(pkg,"fan")));
            int x = device.getDisplayWidth()/2, y = device.getDisplayHeight()/2;
            device.click(x,y);
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"video_pause")),5000));
            var seek = device.findObject(By.res(pkg,"video_seek")).getVisibleBounds();
            device.click(seek.left + seek.width()*2/3,seek.centerY());
            device.waitForIdle();
            inst.runOnMainSync(() -> progress.set(((android.widget.SeekBar)activity.findViewById(
                    com.memoframe.app.R.id.video_seek)).getProgress()));
            assertTrue("Paused seek landed at "+progress.get(),Math.abs(progress.get()-4000)<650);
            device.click(x,y);
            assertTrue(device.wait(Until.gone(By.res(pkg,"video_pause")),5000));
            assertTrue(device.swipe(x, y*7/5, x, y/3, 40));
            assertTrue(device.wait(Until.hasObject(By.text("月下湖畔")),7000));
            assertTrue(device.wait(Until.hasObject(By.textStartsWith("2 / 2")),7000));
            device.findObject(By.res(pkg,"video_home")).click();
            assertTrue(device.wait(Until.hasObject(By.res(pkg,"home_calendar")),6000));
            assertFalse(device.hasObject(By.res(pkg,"video_pager")));
            device.findObject(video).click();
            device.wait(Until.findObject(By.text("开始视频回顾")),10000).click();
            assertTrue(device.wait(Until.hasObject(By.text("月下湖畔")),8000));
            assertTrue(device.wait(Until.hasObject(By.textStartsWith("2 / 2")),7000));
            assertEquals(2,stores.videos.feed("demo").size());
        } finally {
            config.setWaitForIdleTimeout(was);
            inst.runOnMainSync(activity::finish);
            inst.waitForIdleSync();
            stores.preferences.edit().putString("video_scope",scope).putLong("video_id_demo",last).putString("recall_entry",recallMode).commit();
        }
    }
}
