package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.MenuItem;
import android.widget.SeekBar;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.core.content.ContextCompat;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoBitmaps;
import com.memoframe.app.revisit.RevisitStore.Alignment;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** 用旧照作为参照打开相机，保存回访拍摄和对齐结果。 */
public final class RevisitActivity extends ToolActivity {
    private final androidx.activity.result.ActivityResultLauncher<String> askCamera = registerForActivityResult(
            new ActivityResultContracts.RequestPermission(), allowed -> {
                if (allowed) bindCamera();
                else status.setText("未授予相机权限。你仍可查看已保存的回访。");
            });
    private String mode;
    private long event, reference, record;
    private File staged;
    private boolean saving, captured;
    private Bitmap first, second;
    private AlignmentView aligned;
    private PreviewView previewView;
    private ImageCapture camera;
    private MenuItem shutter;
    private ProcessCameraProvider provider;
    private Alignment restored = Alignment.original();
    private int slider = 45;

    /** 构造打开 RevisitActivity 的 Intent，用 mode、event、item 传递入口参数。 */
    public static Intent open(Context context, String mode, long event, long item) {
        return new Intent(context, RevisitActivity.class).putExtra("mode", mode).putExtra("event", event).putExtra("item", item);
    }

    /** 从 Intent 读出入口参数，初始化旧照对齐和相机预览。关联操作可从 camera、compare 的调用处定位。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        mode = getIntent().getStringExtra("mode");
        event = getIntent().getLongExtra("event", -1);
        reference = getIntent().getLongExtra("item", -1);
        if (state != null) {
            restored = new Alignment(state.getFloat("scale", 1), state.getFloat("x"), state.getFloat("y"));
            slider = state.getInt("slider", 45);
        }
        switch (mode) {
            case "camera" -> camera();
            case "compare" -> {
                staged = new File(getCacheDir(), getIntent().getStringExtra("stage"));
                compare();
            }
            case "saved" -> {
                record = reference;
                saved();
            }
            case "list" -> list();
            default -> finish();
        }
    }

    /** 把 scale、x、y、slider 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        Alignment transform = aligned == null ? restored : aligned.alignment();
        state.putFloat("scale", transform.scale());
        state.putFloat("x", transform.x());
        state.putFloat("y", transform.y());
        state.putInt("slider", slider);
        super.onSaveInstanceState(state);
    }

    /** 组件销毁前，丢弃未确认的临时内容、清空不再使用的引用。 */
    @Override protected void onDestroy() {
        if (provider != null) provider.unbindAll();
        if (first != null) first.recycle();
        if (second != null) second.recycle();
        if (isFinishing() && staged != null && !saving) discard(staged);
        super.onDestroy();
    }

    /** 把旧照参考层和相机预览叠在同一取景区，允许拖动、缩放和调节透明度后再拍摄。 */
    private void camera() {
        title("时光复拍");
        status.setText("拖动或双指缩放参考图，调整透明度后拍摄。");
        View layout = getLayoutInflater().inflate(R.layout.view_revisit_camera, body, false);
        content(layout);
        previewView = layout.findViewById(R.id.camera_preview);
        previewView.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        aligned = layout.findViewById(R.id.reference_overlay);
        aligned.align(restored);
        aligned.opacity(slider / 100f);
        run(() -> decode(stores.media.photo(reference)), bitmap -> {
            first = bitmap;
            aligned.images(first, null);
        });
        slider("参考图透明度", value -> aligned.opacity(value / 100f));
        action("切换构图网格", aligned::toggleGrid);
        shutter = action("开启相机", () -> askCamera.launch(Manifest.permission.CAMERA));
        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) bindCamera();
    }

    /** 将 CameraX 用例绑定到当前页面的生命周期。后台结果到达时如果页面已经关闭，就跳过本次界面更新。 */
    private void bindCamera() {
        shutter.setEnabled(false);
        shutter.setTitle("正在开启相机…");
        var pending = ProcessCameraProvider.getInstance(this);
        pending.addListener(() -> {
            if (isFinishing() || isDestroyed()) return;
            try {
                provider = pending.get();
                Preview preview = new Preview.Builder().build();
                preview.setSurfaceProvider(previewView.getSurfaceProvider());
                camera = new ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build();
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, camera);
                shutter.setTitle("拍摄");
                shutter.setOnMenuItemClickListener(item -> { takePhoto(); return true; });
                shutter.setEnabled(true);
            } catch (Exception unavailable) {
                status.setText("相机暂不可用，请检查设备和相机权限");
                shutter.setTitle("重试开启相机");
                shutter.setOnMenuItemClickListener(item -> { bindCamera(); return true; });
                shutter.setEnabled(true);
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /** 通过 CameraX 拍摄当前画面，将成片交给旧照对比页确认。后台结果到达时如果页面已经关闭，就跳过本次界面更新。 */
    private void takePhoto() {
        if (captured || saving || camera == null) return;
        File destination;
        try {
            destination = File.createTempFile("memoframe-revisit-", ".jpg", getCacheDir());
        } catch (IOException error) {
            status.setText(errorMessage(error));
            return;
        }
        saving = true;
        shutter.setEnabled(false);
        camera.setTargetRotation(previewView.getDisplay().getRotation());
        camera.takePicture(new ImageCapture.OutputFileOptions.Builder(destination).build(),
                ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
                    /** 拍摄完成后把刚写入的文件交给对照预览。 */
                    @Override public void onImageSaved(ImageCapture.OutputFileResults output) {
                        saving = false;
                        if (isDestroyed() || isFinishing()) { discard(destination); return; }
                        captured = true;
                        startActivity(open(RevisitActivity.this, "compare", event, reference).putExtra("stage", destination.getName()));
                        finish();
                    }

                    /** 接收异步失败原因，交给调用方决定后续显示。 */
                    @Override public void onError(ImageCaptureException error) {
                        saving = false;
                        discard(destination);
                        if (isDestroyed() || isFinishing()) return;
                        status.setText("拍摄失败，请重试");
                        shutter.setEnabled(true);
                    }
                });
    }

    private record Pair(Bitmap before, Bitmap after) {}

    /** 将原照与新拍照片放在同一界面供用户比较。 */
    private void compare() {
        title("今昔对比");
        status.setText("拖动或缩放新图对齐，使用滑杆切换可见范围。不同视角需手动调整。");
        run(() -> loadPair(stores.media.photo(reference), Uri.fromFile(staged)), pair -> {
            showPair(pair, restored);
            action("保存回访并加入事件", this::save);
        });
    }

    /** 将过去保存的回访记录按原图和复拍照成组展示，点击后回到这对照片的对比页。 */
    private void saved() {
        run(() -> stores.revisits.get(record), revisit -> {
            title("已保存的今昔对比");
            status.setText("滑动分割线查看今昔，或将这组照片用于双图故事。");
            run(() -> loadPair(revisit.reference(), revisit.newer().uri(getFilesDir())), pair -> {
                showPair(pair, revisit.alignment());
                action("用今昔照片创作双图", () -> {
                    long[] selected = {revisit.reference().id(), revisit.newer().id()};
                    startActivity(StoryActivity.create(this, revisit.event()).putExtra("pair", selected));
                });
                action("解除回访关联", () -> new AlertDialog.Builder(this).setTitle("解除这次回访关联？")
                        .setMessage("两张照片会继续保存在事件内。").setNegativeButton("取消", null)
                        .setPositiveButton("解除", (dialog, which) -> run(() -> {
                            stores.revisits.remove(record); return record;
                        }, removed -> finish())).show());
            });
        });
    }

    /** 展示原照片和本次回访照，并让控件恢复这组记录保存的对齐效果。 */
    private void showPair(Pair pair, Alignment initial) {
        first = pair.before();
        second = pair.after();
        aligned = new AlignmentView(this, null);
        aligned.images(first, second);
        aligned.align(initial);
        content(aligned);
        slider("今昔对比分割线", value -> aligned.split(value / 100f));
        aligned.split(slider / 100f);
        action("重置手动对齐", () -> aligned.align(Alignment.original()));
    }

    /** 读取一组已经保存的回访对照记录。 */
    private Pair loadPair(Photo reference, Uri newImage) throws IOException {
        Bitmap before = decode(reference);
        try {
            return new Pair(before, PhotoBitmaps.decode(getContentResolver(), newImage, 1600));
        } catch (IOException | RuntimeException error) {
            before.recycle();
            throw error;
        }
    }

    /** 以保存标记拦截重复提交，在后台关联照片与事件，结果返回后再恢复页面操作。 */
    private void save() {
        if (saving) return;
        saving = true;
        enableActions(false);
        Alignment alignment = aligned.alignment();
        run(() -> stores.revisits.save(event, reference, staged, alignment), saved -> {
            saving = false;
            discard(staged);
            setResult(RESULT_OK);
            finish();
        }, error -> {
            saving = false;
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }

    /** 按本次回访入口查询旧照对比记录，把每对原照和复拍照绑定为可重新打开的预览。 */
    private void list() {
        title("事件回访");
        run(() -> stores.revisits.forEvent(event), revisits -> {
            Links links = new Links(this);
            for (var revisit : revisits) links.add("今昔对比", revisit.newer().date().toString(),
                    () -> startActivity(open(this, "saved", event, revisit.id())));
            content(links.view);
            status.setText(revisits.isEmpty() ? "还没有回访照片" : revisits.size() + " 次回访");
            action("拍摄新回访", () -> run(() -> stores.memories.photos(event), photos ->
                    EventDialogs.photos(this, "选择一张参考图", photos, 1,
                            chosen -> startActivity(open(this, "camera", event, chosen.get(0).id())))));
        });
    }

    /** 将源图像解码为适合当前用途的位图。 */
    private Bitmap decode(Photo photo) throws IOException {
        if (photo == null) throw new IOException("Reference photo is missing");
        return PhotoBitmaps.decode(getContentResolver(), photo.uri(getFilesDir()), 1600);
    }

    /** 为对齐参数建立刻度范围，将滑块数值交给绘图回调更新叠层。 */
    private void slider(String description, java.util.function.IntConsumer changed) {
        action(description, () -> {
            SeekBar seek = new SeekBar(this);
            seek.setContentDescription(description);
            seek.setPadding(28, 24, 28, 24);
            seek.setMax(100);
            seek.setProgress(slider);
            seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                /** 从滑块取得新数值传给编辑回调，界面据此更新当前效果。 */
                @Override public void onProgressChanged(SeekBar bar, int value, boolean fromUser) {
                    slider = value;
                    changed.accept(value);
                }
                /** 开始拖动时不更改媒体，实际处理放在滑块数值改变时。 */
                @Override public void onStartTrackingTouch(SeekBar bar) {}
                /** 进度变化已在拖动回调中同步，松开时无需重复提交。 */
                @Override public void onStopTrackingTouch(SeekBar bar) {}
            });
            new AlertDialog.Builder(this).setTitle(description).setView(seek)
                    .setPositiveButton("完成", null).show();
        });
    }

    /** 放弃尚未确认的临时结果。 */
    private static void discard(File file) {
        try { Files.deleteIfExists(file.toPath()); }
        catch (IOException error) { android.util.Log.w("MemoFrame", "Could not remove a temporary capture"); }
    }
}
