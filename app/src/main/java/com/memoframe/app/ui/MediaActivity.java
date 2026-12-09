package com.memoframe.app.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.view.MotionEvent;
import android.widget.ImageView;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.SimilarPhotos;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;

public final class MediaActivity extends ToolActivity {
    private final androidx.activity.result.ActivityResultLauncher<IntentSenderRequest> trashPrompt =
            registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result -> {
                long[] ids = this.pendingTrash;
                this.pendingTrash = new long[0];
                if (result.getResultCode() == Activity.RESULT_OK) {
                    run(() -> stores.media.verifyTrash(ids), count -> trash("确认回收 " + count + "/" + ids.length
                            + " 张。未确认项仍留在队列。"));
                } else trash("已取消系统回收");
            });
    private long[] pendingTrash = new long[0];
    private List<Photo> review = List.of();
    private int reviewAt, batch;
    private MediaLibrary.ReviewState previous;
    private CancellationSignal analysis;
    private float touchStart;
    private boolean busy;

    public static Intent open(Context context, String mode) {
        return new Intent(context, MediaActivity.class).putExtra("mode", mode);
    }

    public static Intent detail(Context context, long id) {
        return open(context, "detail").putExtra("photo", id);
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            long[] pending = saved.getLongArray("trash");
            if (pending != null) pendingTrash = pending;
            batch = saved.getInt("batch");
        }
        switch (getIntent().getStringExtra("mode")) {
            case "detail" -> detail();
            case "review" -> loadReview();
            case "similar" -> analyze();
            case "trash" -> trash("");
            default -> finish();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLongArray("trash", pendingTrash);
        state.putInt("batch", batch);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        if (analysis != null) analysis.cancel();
        super.onDestroy();
    }

    private void detail() {
        title("照片详情");
        long id = getIntent().getLongExtra("photo", -1);
        run(() -> stores.media.photo(id), photo -> {
            if (photo == null || !photo.available()) {
                status.setText("照片当前不可访问。请返回影像库检查权限。");
                return;
            }
            status.setText(photo.name() + " · " + photo.date() + ("ADDED".equals(photo.timeSource()) ? "（添加日期）" : ""));
            picture(photo);
            actions.removeAllViews();
            action(photo.favorite() ? "取消珍藏" : "珍藏", () -> {
                enableActions(false);
                run(() -> { stores.media.favorite(id, !photo.favorite()); return id; }, ignored -> detail());
            });
            action("归入记忆事件", () -> startActivity(MemoryActivity.open(this, "attach", id)));
            action("加入待清理", () -> run(() -> stores.media.review(id, "trash"),
                    ignored -> status.setText("已加入待清理，原图仍在系统相册")));
        });
    }

    private ImageView picture(Photo photo) {
        ImageView image = PhotoGrid.largeImage(this);
        PhotoGrid.show(image, photo);
        content(image);
        return image;
    }

    private void loadReview() {
        title("滑动整理");
        run(() -> stores.media.page("unreviewed", null, 0), list -> {
            review = list;
            reviewAt = 0;
            previous = null;
            showReview();
        });
    }

    private void showReview() {
        actions.removeAllViews();
        if (reviewAt >= review.size()) {
            body.removeAllViews();
            status.setText(review.isEmpty() ? "没有待整理照片" : "本轮已浏览 " + reviewAt + " 张");
            if (review.size() == MediaLibrary.PAGE_SIZE) action("重新载入待整理照片", this::loadReview);
        } else {
            Photo photo = review.get(reviewAt);
            status.setText((reviewAt + 1) + " / " + review.size() + " · " + photo.date() + " · 左滑待清理，右滑保留");
            ImageView image = picture(photo);
            image.setOnTouchListener((view, event) -> {
                if (event.getAction() == MotionEvent.ACTION_DOWN) touchStart = event.getX();
                if (event.getAction() == MotionEvent.ACTION_UP) {
                    float distance = (event.getX() - touchStart) / image.getWidth();
                    if (Math.abs(distance) > .2f) review(distance > 0 ? "keep" : "trash");
                    else view.performClick();
                }
                return true;
            });
            action("保留", () -> review("keep"));
            action("珍藏", () -> review("favorite"));
            action("待清理", () -> review("trash"));
            action("跳过", () -> review("skip"));
        }
        if (previous != null) action("撤销上一步", () -> {
            if (busy) return;
            busy = true;
            enableActions(false);
            MediaLibrary.ReviewState undo = previous;
            run(() -> { stores.media.undo(undo); return undo; }, saved -> {
                busy = false;
                previous = null;
                reviewAt--;
                showReview();
            }, this::reviewError);
        });
    }

    private void review(String action) {
        if (busy) return;
        busy = true;
        enableActions(false);
        long id = review.get(reviewAt).id();
        run(() -> stores.media.review(id, action), saved -> {
            busy = false;
            previous = saved;
            reviewAt++;
            showReview();
        }, this::reviewError);
    }

    private void reviewError(Exception error) {
        busy = false;
        status.setText(errorMessage(error));
        enableActions(true);
    }

    private void analyze() {
        title("相似建议");
        actions.removeAllViews();
        body.removeAllViews();
        status.setText("正在计算照片指纹…");
        analysis = new CancellationSignal();
        CancellationSignal signal = analysis;
        action("取消分析", signal::cancel);
        run(() -> new SimilarPhotos(stores.app, stores.db, stores.media).analyze(batch * SimilarPhotos.BATCH, signal,
                count -> runOnUiThread(() -> { if (!isDestroyed()) status.setText("已检查 " + count + " 张"); })),
                result -> {
                    analysis = null;
                    actions.removeAllViews();
                    status.setText("成功读取 " + result.read() + "/" + result.total() + " 张，发现 "
                            + result.groups().size() + " 组。相似照片需要人工确认。");
                    if (!result.groups().isEmpty()) {
                        RecyclerView list = new RecyclerView(this);
                        var covers = result.groups().stream().map(items -> items.get(0)).collect(Collectors.toList());
                        new PhotoGrid(list, 2, photo -> compareGroup(result.groups().get(covers.indexOf(photo))),
                                photo -> "建议代表图 · " + photo.date()).replace(covers);
                        content(list);
                    }
                    if (result.total() == SimilarPhotos.BATCH) action("分析下一批", () -> { batch++; analyze(); });
                }, error -> {
                    analysis = null;
                    actions.removeAllViews();
                    status.setText(errorMessage(error));
                    action("重试", this::analyze);
                });
    }

    private void compareGroup(List<Photo> photos) {
        RecyclerView list = new RecyclerView(this);
        new PhotoGrid(list, 2, photo -> startActivity(detail(this, photo.id())),
                photo -> photo.id() == photos.get(0).id() ? "建议代表图" : photo.name()).replace(photos);
        new AlertDialog.Builder(this).setTitle("组内比较").setView(list).setPositiveButton("返回", null)
                .setNeutralButton("选两张并排查看", (dialog, which) ->
                        EventDialogs.photos(this, "选择两张相似照片", photos, 2, this::sideBySide)).show();
    }

    private void sideBySide(List<Photo> photos) {
        if (photos.size() != 2) {
            status.setText("并排查看需要选择两张照片");
            return;
        }
        android.widget.LinearLayout row = new android.widget.LinearLayout(this);
        int height = Math.round(276 * getResources().getDisplayMetrics().density);
        for (Photo photo : photos) {
            ImageView image = PhotoGrid.largeImage(this);
            PhotoGrid.show(image, photo);
            row.addView(image, new android.widget.LinearLayout.LayoutParams(0, height, 1));
        }
        new AlertDialog.Builder(this).setTitle("并排查看").setView(row).setPositiveButton("返回", null).show();
    }

    private record TrashRows(List<Photo> photos, Map<Long, String> reasons) {}
    private record TrashRequest(long[] ids, android.content.IntentSender sender) {}

    private void trash(String outcome) {
        title("待清理");
        actions.removeAllViews();
        run(() -> {
            List<Photo> queued = stores.media.queued();
            Map<Long, String> reasons = new LinkedHashMap<>();
            for (Photo photo : queued) {
                String reason = stores.media.cleanupBlock(photo);
                if (reason != null) reasons.put(photo.id(), reason);
            }
            return new TrashRows(queued, reasons);
        }, rows -> {
            long bytes = rows.photos().stream().filter(p -> !rows.reasons().containsKey(p.id())).mapToLong(Photo::size).sum();
            status.setText((outcome.isEmpty() ? "" : outcome + "\n") + rows.photos().size() + " 张待处理 · "
                    + rows.reasons().size() + " 张暂不可回收 · " + android.text.format.Formatter.formatFileSize(this, bytes)
                    + "\n系统相册可恢复已回收照片。点击照片可撤销标记。");
            RecyclerView list = new RecyclerView(this);
            new PhotoGrid(list, 2, photo -> new AlertDialog.Builder(this).setTitle("撤销待清理标记？")
                    .setMessage(photo.name()).setNegativeButton("保留标记", null)
                    .setPositiveButton("撤销标记", (dialog, which) -> run(() -> {
                        stores.media.unstage(photo.id()); return photo.id();
                    }, ignored -> trash("标记已撤销"))).show(),
                    photo -> rows.reasons().getOrDefault(photo.id(), photo.name())).replace(rows.photos());
            content(list);
            List<Photo> options = rows.photos().stream().filter(photo -> !rows.reasons().containsKey(photo.id()))
                    .collect(Collectors.toList());
            if (!options.isEmpty()) action("申请移入系统回收站", () ->
                    EventDialogs.photos(this, "选择要回收的照片", options, Math.min(100, options.size()), this::requestTrash));
        });
    }

    private void requestTrash(List<Photo> selected) {
        enableActions(false);
        run(() -> {
            List<Photo> eligible = stores.media.eligibleTrash(selected.stream().map(Photo::id).collect(Collectors.toSet()));
            if (eligible.isEmpty()) throw new IllegalArgumentException("没有可验证的系统相册照片");
            List<Uri> uris = eligible.stream().map(photo -> Uri.parse(photo.source())).collect(Collectors.toList());
            return new TrashRequest(eligible.stream().mapToLong(Photo::id).toArray(),
                    MediaStore.createTrashRequest(getContentResolver(), uris, true).getIntentSender());
        }, request -> {
            pendingTrash = request.ids();
            trashPrompt.launch(new IntentSenderRequest.Builder(request.sender()).build());
        });
    }
}
