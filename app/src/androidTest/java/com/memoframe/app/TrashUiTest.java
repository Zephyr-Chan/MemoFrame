package com.memoframe.app;

import android.content.Context;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.PhotoAccess;
import com.memoframe.app.ui.MediaActivity;
import java.util.Set;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrashUiTest {
    @Test public void onlySelectedTestPhotoIsTrashedAfterSystemConfirmation() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        var device = UiDevice.getInstance(instrumentation);
        var stores = Stores.get(context);
        if (PhotoAccess.scope(context) != PhotoAccess.Scope.FULL) {
            instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(), PhotoAccess.permissions()[0]);
        }

        var resolver = context.getContentResolver();
        String name = "MemoFrame-trash-fixture-" + UUID.randomUUID() + ".png";
        Uri target = insertImage(resolver, name);
        Uri untouched = null;
        long targetId = -1, untouchedId = -1;
        try {
            untouched = insertImage(resolver, "MemoFrame-untouched-fixture-" + UUID.randomUUID() + ".png");
            stores.media.scan(new CancellationSignal(), count -> {});
            targetId = stores.media.read("SELECT * FROM media_asset WHERE source_uri=?", target.toString()).get(0).id();
            untouchedId = stores.media.read("SELECT * FROM media_asset WHERE source_uri=?", untouched.toString()).get(0).id();
            stores.media.review(targetId, "trash");
            stores.media.review(untouchedId, "trash");
            var eligible = stores.media.eligibleTrash(Set.of(targetId));
            assertEquals(1, eligible.size());
            assertEquals(target.toString(), eligible.get(0).source());

            context.startActivity(MediaActivity.open(context, "trash").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            selectTarget(device, context, name);
            confirmButton(device, "button2").click();
            assertNotNull(device.wait(Until.findObject(By.textContains("已取消系统回收")), 10000));
            assertEquals(0, trashState(context, target));
            assertEquals(0, trashState(context, untouched));
            assertTrue(queued(stores, targetId));

            selectTarget(device, context, name);
            confirmButton(device, "button1").click();
            assertNotNull(device.wait(Until.findObject(By.textContains("确认回收 1/1")), 10000));
            assertEquals(1, trashState(context, target));
            assertEquals(0, trashState(context, untouched));
            assertFalse(queued(stores, targetId));
            assertTrue(queued(stores, untouchedId));
        } finally {
            resolver.delete(target, null, null); // Disposable rows created by this test.
            if (untouched != null) resolver.delete(untouched, null, null);
            if (targetId > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(targetId)});
            if (untouchedId > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(untouchedId)});
        }
    }

    @Test public void pagingAndUndoKeepOriginalsUntilExplicitReview() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        var device = UiDevice.getInstance(instrumentation);
        var stores = Stores.get(context);
        String pkg = context.getPackageName();
        if (PhotoAccess.scope(context) != PhotoAccess.Scope.FULL) {
            instrumentation.getUiAutomation().grantRuntimePermission(pkg, PhotoAccess.permissions()[0]);
        }
        var resolver = context.getContentResolver();
        Uri first = insertImage(resolver, "MemoFrame-page-" + UUID.randomUUID() + ".png");
        Uri second = null;
        long a = -1, b = -1;
        try {
            second = insertImage(resolver, "MemoFrame-swipe-" + UUID.randomUUID() + ".png");
            stores.media.scan(new CancellationSignal(), count -> {});
            a = stores.media.read("SELECT * FROM media_asset WHERE source_uri=?", first.toString()).get(0).id();
            b = stores.media.read("SELECT * FROM media_asset WHERE source_uri=?", second.toString()).get(0).id();
            context.startActivity(com.memoframe.app.ui.RecallActivity.open(context, "group")
                    .putExtra("ids", new long[]{a,b}).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            find(device, "1 / 2");
            int x = device.getDisplayWidth() / 2, y = device.getDisplayHeight() / 2;
            device.swipe(x * 8 / 5, y, x * 2 / 5, y, 35);
            find(device, "2 / 2");
            device.waitForIdle();
            device.click(x, y);
            android.os.SystemClock.sleep(75);
            device.click(x, y);
            assertTrue(device.wait(Until.hasObject(By.desc("取消珍藏")), 5000));
            device.waitForIdle();
            assertTrue(stores.media.photo(b).favorite());
            assertFalse(stores.media.photo(a).favorite());
            assertFalse(queued(stores, a));
            device.click(x, y);
            assertTrue(device.wait(Until.gone(By.res(pkg, "reader_top")), 5000));
            device.pressBack();
            find(device, "2 / 2");
            find(device, "回到那天").click();
            assertTrue(device.wait(Until.hasObject(By.textContains("左右滑动，长按整理")), 10000));
            assertFalse(queued(stores, a));
            assertFalse(queued(stores, b));
            device.pressBack();
            find(device, "2 / 2");
            device.waitForIdle();
            device.swipe(x * 2 / 5, y, x * 8 / 5, y, 35);
            find(device, "1 / 2");
            device.waitForIdle();
            device.swipe(x, y + y/3, x, y - y/3, 36);
            find(device, "1 / 1");
            assertFalse(queued(stores, a));
            device.findObject(By.res(pkg, "reader_undo")).click();
            find(device, "1 / 2");
            device.waitForIdle();
            device.findObject(By.res(pkg, "reader_trash")).click();
            find(device, "1 / 1");
            device.pressBack();
            find(device, "复核照片").click();
            find(device, "申请回收").click();
            assertTrue(device.wait(Until.gone(By.text("申请回收")), 5000));
            confirmButton(device, "button2").click();
            assertNotNull(device.wait(Until.findObject(By.textContains("已取消系统回收")), 10000));
            assertEquals(0, trashState(context, first));
            assertEquals(0, trashState(context, second));
            assertTrue(queued(stores, a));
            assertFalse(queued(stores, b));
        } finally {
            resolver.delete(first, null, null);
            if (second != null) resolver.delete(second, null, null);
            if (a > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(a)});
            if (b > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(b)});
        }
    }

    private static boolean queued(Stores stores, long photo) {
        return stores.media.queued().stream().anyMatch(item -> item.id() == photo);
    }

    private static Uri insertImage(ContentResolver resolver, String name) throws Exception {
        var values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MemoFrameTest");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri fixture = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        assertNotNull(fixture);
        Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
        try {
            bitmap.eraseColor(Color.rgb(58, 108, 141));
            try (var stream = resolver.openOutputStream(fixture)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
            }
            values.clear();
            values.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(fixture, values, null, null);
            return fixture;
        } catch (Exception | AssertionError failure) {
            resolver.delete(fixture, null, null);
            throw failure;
        } finally { bitmap.recycle(); }
    }

    private static void selectTarget(UiDevice device, Context context, String name) {
        assertTrue(device.wait(Until.hasObject(By.textContains("张待处理")), 10000));
        device.findObject(By.res(context.getPackageName(), "tool_menu")).click();
        find(device, "申请移入系统回收站").click();
        var grid = device.wait(Until.findObject(By.res(context.getPackageName(), "photo_selection_grid")), 12000);
        assertNotNull("Selection grid did not appear", grid);
        var target = grid.findObject(By.text(name));
        assertNotNull("The test photo was not visible", target);
        target.click();
        find(device, "继续").click();
        assertTrue("Selection dialog did not close", device.wait(Until.gone(By.text("继续")), 5000));
    }

    private static UiObject2 confirmButton(UiDevice device, String id) {
        var button = device.wait(Until.findObject(By.res("android", id)), 12000);
        assertNotNull("System trash confirmation did not appear", button);
        return button;
    }

    private static int trashState(Context context, Uri fixture) {
        Bundle query = new Bundle();
        query.putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE);
        try (var c = context.getContentResolver().query(fixture, new String[]{MediaStore.Images.Media.IS_TRASHED}, query, null)) {
            assertNotNull(c);
            assertTrue(c.moveToFirst());
            return c.getInt(0);
        }
    }

    private static UiObject2 find(UiDevice device, String label) {
        var control = device.wait(Until.findObject(By.text(label)), 12000);
        assertNotNull("Missing control: " + label, control);
        return control;
    }
}
