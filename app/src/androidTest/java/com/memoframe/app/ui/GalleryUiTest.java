package com.memoframe.app.ui;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.Until;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.MediaLibrary;
import java.io.File;
import java.nio.file.Files;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class GalleryUiTest {
    @Test public void swipeTargetsCurrentPhotoAndCompareCanLinkOrSeparateZoom() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Context context = inst.getTargetContext();
        String pkg = context.getPackageName();
        UiDevice device = UiDevice.getInstance(inst);
        var stores = Stores.get(context);
        File[] files = {stores.assets.newImageFile(), stores.assets.newImageFile()};
        String tag = UUID.randomUUID().toString();
        long[] ids = new long[2];
        Activity gallery = null, compare = null;
        try {
            for (int i = 0; i < 2; i++) {
                try (var stream = context.getAssets().open(i == 0 ? "demo/tea.jpg" : "demo/street.jpg")) {
                    Files.copy(stream, files[i].toPath());
                }
                var values = MediaLibrary.asset(null, "CAPTURE", tag + "-" + i, "image/jpeg", files[i].length(),
                        1700000000000L - i, "TAKEN");
                values.put("private_path", stores.assets.relative(files[i]));
                values.put("created_at", System.currentTimeMillis());
                ids[i] = stores.db.getWritableDatabase().insertOrThrow("media_asset", null, values);
            }
            var photos = stores.media.selection(ids);
            var share = PhotoShare.request(context, photos);
            assertEquals(Intent.ACTION_SEND_MULTIPLE, share.getAction());
            assertEquals(2, share.getClipData().getItemCount());
            assertEquals("content", share.getClipData().getItemAt(0).getUri().getScheme());
            assertEquals(0, share.getFlags() & Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
            assertNotEquals(0, share.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION);
            gallery = inst.startActivitySync(new Intent(context, GalleryActivity.class).putExtra("query", tag)
                    .putExtra("photo", ids[0]).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(device.wait(Until.hasObject(By.text("1 / 2")), 10000));
            int x = device.getDisplayWidth() / 2, y = device.getDisplayHeight() / 2;
            device.swipe(x * 8 / 5, y, x * 2 / 5, y, 32);
            assertTrue(device.wait(Until.hasObject(By.text("2 / 2")), 5000));
            device.waitForIdle();
            device.findObject(By.res(pkg, "inspect_heart")).click();
            assertTrue(device.wait(Until.hasObject(By.desc("取消珍藏")), 5000));
            assertFalse(stores.media.photo(ids[0]).favorite());
            assertTrue(stores.media.photo(ids[1]).favorite());
            device.swipe(x, y + y/3, x, y - y/3, 33);
            assertTrue(device.wait(Until.hasObject(By.text("1 / 1")), 6000));
            device.findObject(By.res(pkg, "inspect_hint")).click();
            assertTrue(device.wait(Until.hasObject(By.text("2 / 2")), 6000));
            assertTrue(files[1].exists());
            inst.runOnMainSync(gallery::finish);
            inst.waitForIdleSync();
            compare = inst.startActivitySync(CompareActivity.open(context, ids).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            assertTrue(device.wait(Until.hasObject(By.desc("取消珍藏 B")), 8000));
            InspectPhoto a = compare.findViewById(R.id.compare_first).findViewById(R.id.inspect_image);
            InspectPhoto b = compare.findViewById(R.id.compare_second).findViewById(R.id.inspect_image);
            device.waitForIdle();
            var center = device.findObject(By.res(pkg, "compare_first")).getVisibleCenter();
            doubleTap(device, center.x, center.y);
            inst.runOnMainSync(() -> {
                assertEquals(2.5f, a.focus().zoom(), .01f);
                assertEquals(2.5f, b.focus().zoom(), .01f);
            });
            device.findObject(By.res(pkg, "compare_sync")).click();
            doubleTap(device, center.x, center.y);
            inst.runOnMainSync(() -> {
                assertEquals(1f, a.focus().zoom(), .01f);
                assertEquals(2.5f, b.focus().zoom(), .01f);
            });
            device.findObject(By.res(pkg, "compare_reset")).click();
            device.waitForIdle();
            inst.runOnMainSync(() -> assertEquals(1f, b.focus().zoom(), .01f));
            doubleTap(device, center.x, center.y);
            var rotated = inst.addMonitor(CompareActivity.class.getName(), null, false);
            try {
                device.setOrientationLeft();
                var landscape = inst.waitForMonitorWithTimeout(rotated, 10000);
                assertNotNull(landscape);
                assertTrue(device.wait(Until.hasObject(By.desc("取消珍藏 B")), 8000));
                InspectPhoto left = landscape.findViewById(R.id.compare_first).findViewById(R.id.inspect_image);
                InspectPhoto right = landscape.findViewById(R.id.compare_second).findViewById(R.id.inspect_image);
                device.waitForIdle();
                assertTrue(device.getDisplayWidth() > device.getDisplayHeight());
                assertEquals(2.5f, left.focus().zoom(), .01f);
                assertEquals(1f, right.focus().zoom(), .01f);
                inst.runOnMainSync(landscape::finish);
            } finally {
                inst.removeMonitor(rotated);
                device.setOrientationNatural();
                device.unfreezeRotation();
            }
        } finally {
            if (compare != null) inst.runOnMainSync(compare::finish);
            if (gallery != null && !gallery.isFinishing()) inst.runOnMainSync(gallery::finish);
            for (int i = 0; i < 2; i++) {
                if (ids[i] > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(ids[i])});
                Files.deleteIfExists(files[i].toPath());
            }
        }
    }

    @Test public void returnFromAnotherPageFollowsThePhotoAndNotDateHeaders() throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Context context = inst.getTargetContext();
        UiDevice device = UiDevice.getInstance(inst);
        String pkg = context.getPackageName();
        var stores = Stores.get(context);
        String tag = "position-" + UUID.randomUUID();
        var files = new java.util.ArrayList<File>();
        var db = stores.db.getWritableDatabase();
        var bitmap = android.graphics.Bitmap.createBitmap(12, 12, android.graphics.Bitmap.Config.ARGB_8888);
        Activity main = null;
        Activity viewer = null;
        var monitor = inst.addMonitor(GalleryActivity.class.getName(), null, false);
        try {
            for (int i = 0; i < 70; i++) {
                File file = stores.assets.newImageFile();
                files.add(file);
                bitmap.eraseColor(android.graphics.Color.rgb(50, 2 * i, 152));
                try (var output = new java.io.FileOutputStream(file)) {
                    assertTrue(bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, output));
                }
                var row = MediaLibrary.asset(null, "CAPTURE", tag + "-" + i, "image/jpeg", file.length(),
                        1700000000000L - i / 5 * 86400000L - i, "TAKEN");
                row.put("created_at", System.currentTimeMillis());
                row.put("bucket_name", tag);
                row.put("private_path", stores.assets.relative(file));
                db.insertOrThrow("media_asset", null, row);
            }
            main = inst.startActivitySync(new Intent(context, com.memoframe.app.MainActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            device.wait(Until.findObject(By.res(pkg, "nav_library")), 8000).click();
            assertTrue(device.wait(Until.hasObject(By.res(pkg, "library_search")), 8000));
            android.widget.SearchView search = main.findViewById(R.id.library_search);
            inst.runOnMainSync(() -> search.setQuery(tag, true));
            var firstDate=java.time.Instant.ofEpochMilli(1700000000000L).atZone(java.time.ZoneId.systemDefault()).toLocalDate();
            String sleeve=firstDate.getYear()+"年"+firstDate.getMonthValue()+"月"+firstDate.getDayOfMonth()+"日，";
            var dateCard=device.wait(Until.findObject(By.descContains(sleeve)),10000);
            assertNotNull("Search result date sleeve",dateCard);dateCard.click();
            Activity host=main;
            inst.runOnMainSync(()->((androidx.recyclerview.widget.GridLayoutManager)((androidx.recyclerview.widget.RecyclerView)host.findViewById(R.id.grid)).getLayoutManager()).scrollToPositionWithOffset(1,0));
            inst.waitForIdleSync();device.waitForIdle();
            var first = device.wait(Until.findObject(By.desc(tag + "-0")), 10000);
            assertNotNull("First fixture must be fully visible before tapping",first);
            first.click();
            viewer = inst.waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("A photo tap should open the gallery",viewer);
            assertTrue(device.wait(Until.hasObject(By.text("1 / 70")), 10000));
            androidx.viewpager2.widget.ViewPager2 pages = viewer.findViewById(R.id.inspect_pager);
            inst.runOnMainSync(() -> pages.setCurrentItem(64, false));
            assertTrue(device.wait(Until.hasObject(By.text("65 / 70")), 8000));
            device.pressBack();
            assertTrue("Return position should include page 2 and skip date headers",
                    device.wait(Until.hasObject(By.desc(tag + "-64")), 12000));
        } finally {
            inst.removeMonitor(monitor);
            if (viewer != null && !viewer.isFinishing()) inst.runOnMainSync(viewer::finish);
            if (main != null) inst.runOnMainSync(main::finish);
            bitmap.recycle();
            db.delete("media_asset", "bucket_name=?", new String[]{tag});
            for (File file : files) Files.deleteIfExists(file.toPath());
        }
    }

    private static void doubleTap(UiDevice device, int x, int y) {
        device.click(x, y);
        SystemClock.sleep(75);
        device.click(x, y);
        device.waitForIdle();
    }
}
