package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.MediaStore;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.view.Gravity;
import android.view.View;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.widget.HorizontalScrollView;
import android.widget.Toast;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.SimilarPhotos;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.ArrayList;

/** 根据入口类型展示整理队列和媒体操作，统一处理选择结果。 */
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
    private int batch;
    private CancellationSignal analysis;
    private final List<SimilarGroup> similarGroups = new ArrayList<>();
    private final List<SimilarRemoval> similarRemoved = new ArrayList<>();
    private boolean similarBusy;

    /** 构造打开 MediaActivity 的 Intent，用 mode 传递入口参数。 */
    public static Intent open(Context context, String mode) {
        return new Intent(context, MediaActivity.class).putExtra("mode", mode);
    }

    /** 按选中项的标识打开详情。 */
    public static Intent detail(Context context, long id) {
        return open(context, "detail").putExtra("photo", id);
    }

    /** 从 Intent 读出入口参数，初始化当前整理队列。关联操作可从 analyze、trash 的调用处定位。 */
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (saved != null) {
            long[] pending = saved.getLongArray("trash");
            if (pending != null) pendingTrash = pending;
            batch = saved.getInt("batch");
        }
        switch (getIntent().getStringExtra("mode")) {
            case "detail" -> detail();
            case "review" -> {
                startActivity(RecallActivity.open(this, "filtered"));
                finish();
            }
            case "similar" -> analyze();
            case "trash" -> {
                long[] ids = getIntent().getLongArrayExtra("review_ids");
                if (saved == null && ids != null && ids.length > 0) {
                    title("待清理");
                    run(() -> stores.media.selection(ids), this::requestTrash, issue -> trash(errorMessage(issue)));
                } else trash("");
            }
            default -> finish();
        }
    }

    /** 把 trash、batch 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLongArray("trash", pendingTrash);
        state.putInt("batch", batch);
        super.onSaveInstanceState(state);
    }

    /** 销毁时取消后台请求，取消后由父页面释放当前界面。 */
    @Override protected void onDestroy() {
        if (analysis != null) analysis.cancel();
        super.onDestroy();
    }

    /** 按选中项的标识打开详情。可从「照片详情」、「取消珍藏」定位这段界面代码。 */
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
            clearActions();
            action(photo.favorite() ? "取消珍藏" : "珍藏", () -> {
                enableActions(false);
                run(() -> { stores.media.favorite(id, !photo.favorite()); return id; }, ignored -> detail());
            });
            action("归入记忆事件", () -> startActivity(MemoryActivity.open(this, "attach", id)));
            action("加入待清理", () -> run(() -> stores.media.review(id, "trash"),
                    ignored -> status.setText("已加入待清理，原图仍在系统相册")));
        });
    }

    /** 创建照片展示控件。 */
    private void picture(Photo photo) {
        ImageView image = PhotoGrid.largeImage(this);
        PhotoGrid.show(image, photo);
        content(image);
    }

    /** 读取本轮需要比较的照片，异步分析后按结果显示近似组和可处理记录。 */
    private void analyze() {
        title("相似与重复");
        clearActions();
        body.removeAllViews();
        status.setText("正在计算照片指纹…");
        analysis = new CancellationSignal();
        CancellationSignal signal = analysis;
        action("取消分析", signal::cancel);
        run(() -> { stores.index.photos(signal); return stores.similar.analyze(batch * SimilarPhotos.BATCH, signal,
                count -> runOnUiThread(() -> { if (!isDestroyed()) status.setText("已检查 " + count + " 张"); })); },
                result -> {
                    analysis = null;
                    clearActions();
                    status.setText("成功读取 " + result.read() + "/" + result.total() + " 张，发现 "
                            + result.groups().size() + " 组。上下两排可独立横向浏览；上滑单张照片加入待清理。");
                    similarGroups.clear();
                    similarRemoved.clear();
                    for (List<Photo> group : result.groups()) similarGroups.add(new SimilarGroup(group));
                    renderSimilarGroups(0);
                    if(!result.groups().isEmpty()) action("批量选择候选照片", this::chooseSimilar);
                    if (result.total() == SimilarPhotos.BATCH) action("分析下一批", () -> { batch++; analyze(); });
                }, error -> {
                    analysis = null;
                    clearActions();
                    status.setText(errorMessage(error));
                    action("重试", this::analyze);
                });
    }

    /** 从候选分组中选择需要继续检查的范围，下一步展示对照内容供用户确认。 */
    private void chooseSimilar() {
        List<Photo> candidates=new ArrayList<>();
        for(SimilarGroup group:similarGroups) {
            Photo keep=group.rows.get(0).isEmpty()?null:group.rows.get(0).get(0);
            for(Photo photo:group.all()) if(photo!=keep && !photo.favorite() && "MEDIASTORE".equals(photo.kind())) candidates.add(photo);
        }
        if(candidates.isEmpty()){status.setText("没有可批量清理的候选照片");return;}
        EventDialogs.photos(this,"勾选要加入待清理的照片",candidates,1,candidates.size(),chosen -> {
            new AlertDialog.Builder(this).setTitle("加入待清理")
                    .setMessage("已选择 "+chosen.size()+" 张，稍后可在待清理中复核。")
                    .setNegativeButton("取消",null).setPositiveButton("确认",(dialog,which)->run(()->{
                        stores.media.stageReviewed(chosen.stream().mapToLong(Photo::id).toArray());return true;
                    },ok->analyze())).show();
        });
    }

    /** 依次列出相似候选的对照行，按组显示用户可以保留或移出的内容。 */
    private void renderSimilarGroups(int scrollY) {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(2), dp(5), dp(2), dp(18));
        scroll.addView(column, new ScrollView.LayoutParams(-1, -2));
        if (similarGroups.isEmpty()) {
            TextView empty = text("当前批次没有相似照片组", 16, 0xff616a7d, true);
            empty.setGravity(Gravity.CENTER);
            column.addView(empty, new LinearLayout.LayoutParams(-1, dp(180)));
        }
        int groupNumber = 0;
        for (SimilarGroup group : similarGroups) {
            if (group.allEmpty()) continue;
            groupNumber++;
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(13), dp(12), dp(13), dp(12));
            card.setBackground(round(0xffffffff, 21, 0xffe2e6f0));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
            cp.setMargins(0, dp(6), 0, dp(10));
            column.addView(card, cp);

            LinearLayout heading = new LinearLayout(this);
            heading.setGravity(Gravity.CENTER_VERTICAL);
            heading.setMinimumHeight(dp(40));
            heading.setPadding(dp(6), dp(6), dp(6), dp(6));
            TextView title = text("相似组 " + String.format(java.util.Locale.ROOT, "%02d", groupNumber), 16, 0xff171c29, true);
            TextView count = text(group.count() + " 张", 12, 0xff616a7d, false);
            heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            heading.addView(count);
            card.addView(heading);
            TextView hint = text("上下滑组标题浏览 · 左右看同排 · 上滑单张整理", 11, 0xff616a7d, false);
            LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-2, -2);
            hp.topMargin = dp(3);
            hp.bottomMargin = dp(7);
            card.addView(hint, hp);
            addSimilarRow(card, group, 0, "A");
            addSimilarRow(card, group, 1, "B");
            List<Photo> all = group.all();
            if (all.size() >= 2) {
                TextView compare = text("并排对比这组照片  ›", 12, 0xff254ad0, true);
                compare.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                compare.setPadding(0, dp(8), 0, dp(3));
                compare.setOnClickListener(v -> startActivity(CompareActivity.open(this,
                        new long[]{all.get(0).id(), all.get(1).id()})));
                card.addView(compare);
            }
        }
        content(scroll);
        scroll.post(() -> scroll.scrollTo(0, Math.max(0, scrollY)));
        addActionIfAbsent("撤销上滑", this::undoSimilar);
        addActionIfAbsent("查看待清理", () -> startActivity(open(this, "trash")));
    }

    /** 把一张候选照片的缩略图、信息和勾选入口绑定到比较行。 */
    private void addSimilarRow(LinearLayout card, SimilarGroup group, int row, String name) {
        LinearLayout rail = new LinearLayout(this);
        rail.setOrientation(LinearLayout.HORIZONTAL);
        rail.setGravity(Gravity.CENTER_VERTICAL);
        TextView label = text(name, 11, 0xff616a7d, true);
        label.setGravity(Gravity.CENTER);
        label.setBackground(round(0xffedf1fa, 11, Color.TRANSPARENT));
        rail.addView(label, new LinearLayout.LayoutParams(dp(24), dp(24)));
        HorizontalScrollView horizontal = new HorizontalScrollView(this);
        horizontal.setHorizontalScrollBarEnabled(false);
        horizontal.setFillViewport(false);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(0, dp(142), 1);
        scrollParams.leftMargin = dp(7);
        rail.addView(horizontal, scrollParams);
        LinearLayout items = new LinearLayout(this);
        items.setOrientation(LinearLayout.HORIZONTAL);
        horizontal.addView(items, new HorizontalScrollView.LayoutParams(-2, -1));
        horizontal.post(() -> horizontal.scrollTo(group.offsets[row], 0));
        int atRow = row;
        for (Photo photo : group.rows.get(row)) {
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(3), dp(3), dp(3), dp(3));
            tile.setBackground(round(0xfff2f4f9, 14, 0xffe5e9f1));
            LinearLayout.LayoutParams tileParams = new LinearLayout.LayoutParams(dp(112), -1);
            tileParams.setMargins(0, 0, dp(7), 0);
            items.addView(tile, tileParams);
            ImageView image = new ImageView(this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setBackground(round(0xffdfe5ef, 11, Color.TRANSPARENT));
            image.setClipToOutline(true);
            LinearLayout.LayoutParams imageParams = new LinearLayout.LayoutParams(-1, 0, 1);
            tile.addView(image, imageParams);
            TextView caption = text(photo.name(), 10, 0xff3f4755, false);
            caption.setMaxLines(1);
            caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            caption.setPadding(dp(4), dp(4), dp(4), dp(1));
            tile.addView(caption);
            PhotoGrid.show(image, photo);
            image.setOnTouchListener(new PhotoSwipeTouch(image,
                    () -> startActivity(detail(this, photo.id())),
                    () -> stageSimilar(group, atRow, photo, scrollYOf(image), horizontalScrollXOf(image))));
        }
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, dp(142));
        card.addView(rail, rowParams);
        if (row == 0) {
            View spacer = new View(this);
            card.addView(spacer, new LinearLayout.LayoutParams(1, dp(5)));
        }
    }

    /** 记录当前纵向滚动位置以便返回时复位。 */
    private int scrollYOf(View view) {
        View parent = (View) view.getParent();
        while (parent != null && !(parent instanceof ScrollView)) {
            if (!(parent.getParent() instanceof View next)) break;
            parent = next;
        }
        return parent instanceof ScrollView scroll ? scroll.getScrollY() : 0;
    }

    /** 记录当前横向滚动位置供列表刷新后恢复。 */
    private int horizontalScrollXOf(View view) {
        android.view.ViewParent parent = view.getParent();
        while (parent != null) {
            if (parent instanceof HorizontalScrollView scroll) return scroll.getScrollX();
            parent = parent.getParent();
        }
        return 0;
    }

    /** 仅将这次复核后确认的项目移到待清理队列，留出撤销机会。 */
    private void stageSimilar(SimilarGroup group, int row, Photo photo, int scrollY, int scrollX) {
        int position = group.rows.get(row).indexOf(photo);
        if (position < 0 || similarBusy) return;
        similarBusy = true;
        enableActions(false);
        run(() -> "MEDIASTORE".equals(photo.kind()) ? stores.media.review(photo.id(), "trash") : null, state -> {
            group.rows.get(row).remove(photo);
            group.offsets[row] = scrollX;
            similarRemoved.add(new SimilarRemoval(group, row, position, photo, scrollY, scrollX, state));
            status.setText(state == null ? photo.name() + " 已从本次相似组移出，原文件未删除。可撤销。"
                    : photo.name() + " 已加入待清理；原图仍保留在系统相册。可撤销或到待清理列表复核。");
            similarBusy = false;
            enableActions(true);
            renderSimilarGroups(scrollY);
        }, error -> {
            similarBusy = false;
            enableActions(true);
            status.setText(errorMessage(error));
            Toast.makeText(this, errorMessage(error), Toast.LENGTH_LONG).show();
        });
    }

    /** 取回最近一次处理的候选组，还原勾选状态并同步待清理数量。 */
    private void undoSimilar() {
        if (similarBusy) return;
        if (similarRemoved.isEmpty()) {
            status.setText("本轮还没有上滑整理的照片");
            return;
        }
        similarBusy = true;
        SimilarRemoval item = similarRemoved.get(similarRemoved.size() - 1);
        enableActions(false);
        run(() -> { if (item.state() != null) stores.media.undo(item.state()); return true; }, ignored -> {
            List<Photo> row = item.group().rows.get(item.row());
            row.add(Math.min(item.position(), row.size()), item.photo());
            item.group().offsets[item.row()] = item.scrollX();
            similarRemoved.remove(similarRemoved.size() - 1);
            similarBusy = false;
            enableActions(true);
            status.setText("已撤销上次整理");
            renderSimilarGroups(item.scrollY());
        }, error -> {
            similarBusy = false;
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }

    /** 创建文字控件并设置字号、文字颜色、字重，返回给上层排版。 */
    private TextView text(String value, int size, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (medium) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return view;
    }
    /** 为控件设置圆角外观。 */
    private GradientDrawable round(int fill, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(fill);
        drawable.setCornerRadius(dp(radius));
        if (stroke != Color.TRANSPARENT) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private static final class SimilarGroup {
        final List<List<Photo>> rows = List.of(new ArrayList<>(), new ArrayList<>());
        final int[] offsets = new int[2];
        /** 初始化 SimilarGroup，将照片集合保存在实例中。 */
        SimilarGroup(List<Photo> photos) {
            for (int i = 0; i < photos.size(); i++) rows.get(i % 2).add(photos.get(i));
        }
        /** 返回当前候选集合的数量。 */
        int count() { return rows.get(0).size() + rows.get(1).size(); }
        /** 判断当前分组是否都没有照片。 */
        boolean allEmpty() { return count() == 0; }
        /** 将分组中的照片合成一个可以连续浏览的列表。 */
        List<Photo> all() { List<Photo> photos = new ArrayList<>(rows.get(0)); photos.addAll(rows.get(1)); return photos; }
    }
    private record SimilarRemoval(SimilarGroup group, int row, int position, Photo photo, int scrollY, int scrollX,
                                 com.memoframe.app.media.MediaLibrary.ReviewState state) {}

    private record TrashRows(List<Photo> photos, Map<Long, String> reasons) {}
    private record TrashRequest(long[] ids, android.content.IntentSender sender) {}

    /** 列出用户之前放入待清理的媒体，勾选后才进入系统复核。 */
    private void trash(String outcome) {
        title("待清理");
        clearActions();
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

    /** 把用户已确认的媒体地址交给系统处理。这里提交的是本次选中的 URI，最终状态要等系统确认后再核对。 */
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
