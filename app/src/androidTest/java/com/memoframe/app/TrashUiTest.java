package com.memoframe.app;

import android.content.Context;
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
import java.util.UUID;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class TrashUiTest {
    @Test public void cancelsSystemTrashThenVerifiesConfirmedTrashForATestImage() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        var device = UiDevice.getInstance(instrumentation);
        var stores = Stores.get(context);
        if (PhotoAccess.scope(context) != PhotoAccess.Scope.FULL) {
            instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(), PhotoAccess.permissions()[0]);
        }
        var resolver = context.getContentResolver();
        var values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "MemoFrame-trash-fixture-" + UUID.randomUUID() + ".png");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/MemoFrameTest");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri fixture = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values);
        assertNotNull(fixture);
        long asset = -1;
        try {
            Bitmap bitmap = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.rgb(58, 108, 141));
            try (var stream = resolver.openOutputStream(fixture)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
            } finally { bitmap.recycle(); }
            ContentValues publish = new ContentValues();
            publish.put(MediaStore.Images.Media.IS_PENDING, 0);
            resolver.update(fixture, publish, null, null);
            stores.media.scan(new CancellationSignal(), count -> {});
            asset = stores.media.read("SELECT * FROM media_asset WHERE source_uri=?", fixture.toString()).get(0).id();
            stores.media.review(asset, "trash");
            assertEquals(List.of(fixture.toString()), stores.media.eligibleTrash().stream().map(p -> p.source())
                    .collect(java.util.stream.Collectors.toList()));

            context.startActivity(MediaActivity.open(context, "trash").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            find(device, "申请移入系统回收站").click();
            UiObject2 cancel = device.wait(Until.findObject(By.res("android", "button2")), 12000);
            assertNotNull("System confirmation dialog did not show a negative action", cancel);
            cancel.click();
            assertNotNull(device.wait(Until.findObject(By.textContains("已取消系统回收")), 10000));
            assertEquals(0, trashState(context, fixture));
            assertEquals(1, stores.media.queued().stream().filter(p -> fixture.toString().equals(p.source())).count());

            find(device, "申请移入系统回收站").click();
            UiObject2 accept = device.wait(Until.findObject(By.res("android", "button1")), 12000);
            assertNotNull("System confirmation dialog did not show a positive action", accept);
            accept.click();
            assertNotNull(device.wait(Until.findObject(By.textContains("确认回收 1/1")), 10000));
            assertEquals(1, trashState(context, fixture));
            assertEquals(0, stores.media.queued().stream().filter(p -> fixture.toString().equals(p.source())).count());
        } finally {
            resolver.delete(fixture, null, null); // Created and owned by this test.
            if (asset > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(asset)});
        }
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
