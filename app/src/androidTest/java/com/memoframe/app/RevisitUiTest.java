package com.memoframe.app;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.ui.RevisitActivity;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import org.junit.Test;
import static org.junit.Assert.*;

public class RevisitUiTest {
    @Test public void capturesThroughCameraXAndSavesTheComparisonToTheEvent() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        var device = UiDevice.getInstance(instrumentation);
        var stores = Stores.get(context);
        String marker = "MemoFrame-camera-fixture-" + UUID.randomUUID();
        var permission = Manifest.permission.CAMERA;
        boolean granted = context.checkSelfPermission(permission) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!granted) instrumentation.getUiAutomation().grantRuntimePermission(context.getPackageName(), permission);
        File reference = stores.assets.newImageFile();
        File captured = null;
        long asset = -1, event = -1, captureId = -1;
        try {
            Bitmap bitmap = Bitmap.createBitmap(96, 72, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.rgb(122, 58, 71));
            try (var out = new FileOutputStream(reference)) {
                assertTrue(bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out));
            } finally { bitmap.recycle(); }
            byte[] original = Files.readAllBytes(reference.toPath());
            long now = System.currentTimeMillis();
            var values = MediaLibrary.asset(null, "CAPTURE", marker, "image/jpeg", reference.length(), now, "USER");
            values.put("private_path", stores.assets.relative(reference));
            values.put("created_at", now);
            asset = stores.db.getWritableDatabase().insertOrThrow("media_asset", null, values);
            event = stores.memories.create(marker, "", "", List.of(stores.media.photo(asset)));
            Intent launch = RevisitActivity.open(context, "camera", event, asset).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(launch);
            openMenu(device);
            UiObject2 shutter = find(device, "拍摄", 20000);
            evidence(device, context, "camera");
            shutter.click();
            find(device, "今昔对比", 25000);
            device.waitForIdle();
            openMenu(device);
            find(device, "今昔对比分割线", 10000).click();
            UiObject2 slider = device.wait(Until.findObject(By.desc("今昔对比分割线")), 10000);
            assertNotNull("Comparison slider did not appear", slider);
            slider.click();
            evidence(device, context, "comparison");
            find(device, "完成", 5000).click();
            openMenu(device);
            find(device, "保存回访并加入事件", 10000).click();
            long limit = android.os.SystemClock.elapsedRealtime() + 10000L;
            while (stores.revisits.forEvent(event).isEmpty() && android.os.SystemClock.elapsedRealtime() < limit) {
                android.os.SystemClock.sleep(150);
            }
            var result = stores.revisits.forEvent(event);
            assertEquals(1, result.size());
            captureId = result.get(0).newer().id();
            captured = new File(context.getFilesDir(), result.get(0).newer().privatePath());
            assertTrue(captured.length() > 1000);
            assertEquals(asset, result.get(0).reference().id());
            assertEquals(2, stores.memories.photos(event).size());
            assertArrayEquals(original, Files.readAllBytes(reference.toPath()));
            assertFalse(java.util.Arrays.equals(original, Files.readAllBytes(captured.toPath())));
        } finally {
            if (event > 0) stores.memories.delete(event);
            if (captureId > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(captureId)});
            if (asset > 0) stores.db.getWritableDatabase().delete("media_asset", "id=?", new String[]{Long.toString(asset)});
            if (captured != null) Files.deleteIfExists(captured.toPath());
            Files.deleteIfExists(reference.toPath());
        }
    }

    private static void openMenu(UiDevice device) {
        UiObject2 menu = device.wait(Until.findObject(By.desc("工具菜单")), 10000);
        assertNotNull(menu);
        menu.click();
    }

    private static void evidence(UiDevice device, Context context, String name) {
        if (!"true".equals(InstrumentationRegistry.getArguments().getString("saveEvidence"))) return;
        File screenshots = context.getExternalFilesDir("memoframe-evidence");
        assertNotNull(screenshots);
        assertTrue(device.takeScreenshot(new File(screenshots, name + ".png")));
    }
    private static UiObject2 find(UiDevice device, String label, long timeout) {
        var view = device.wait(Until.findObject(By.text(label)), timeout);
        assertNotNull("Missing screen control: " + label, view);
        return view;
    }
}
