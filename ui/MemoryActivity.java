package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import com.memoframe.app.memory.MemoryEvent;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class MemoryActivity extends ToolActivity {
    private final Set<Long> ignored = new HashSet<>();
    private long id;
    private boolean screenshots;

    public static Intent open(Context context, String mode, long id) {
        return new Intent(context, MemoryActivity.class).putExtra("mode", mode).putExtra("id", id);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = getIntent().getLongExtra("id", -1);
        switch (getIntent().getStringExtra("mode")) {
            case "new" -> manual();
            case "candidate" -> candidates();
            case "attach" -> attach();
            case "detail" -> detail();
            default -> finish();
        }
    }

    private void manual() {
        title("创建记忆事件");
        status.setText("选取照片，为一段经历写下标题和故事。");
        long preset = id;
        action("选择照片", () -> run(() -> preset > 0 ? List.of(stores.media.photo(preset)) : stores.memories.selectable(),
                available -> {
                    if (preset > 0) newEvent(available, "");
                    else EventDialogs.photos(this, "选择记忆照片", available, Math.max(1, available.size()),
                            chosen -> newEvent(chosen, ""));
                }));
        if (preset > 0) run(() -> stores.media.photo(preset), photo -> {
            if (photo != null) newEvent(List.of(photo), "");
        });
    }

    private void attach() {
        title("归入记忆事件");
        long[] selection = getIntent().getLongArrayExtra("selection");
        long[] ids = selection == null ? new long[]{id} : selection;
        run(() -> stores.memories.search(""), events -> {
            status.setText(getString(events.isEmpty() ? R.string.attach_new : R.string.attach_existing, ids.length));
            Links list = new Links(this);
            for (MemoryEvent event : events) list.add(event.title(), event.date().toString(), () ->
                    new AlertDialog.Builder(this).setTitle("归入「" + event.title() + "」？")
                            .setMessage("系统将保留原图，并为记忆事件保存一份应用内副本。")
                            .setNegativeButton("取消", null).setPositiveButton("加入", (dialog, which) ->
                                    run(() -> {
                                        stores.memories.add(event.id(), stores.media.selection(ids));
                                        return event.id();
                                    }, this::openEvent)).show());
            content(list.view);
            action("新建事件", () -> run(() -> stores.media.selection(ids), photos -> newEvent(photos, "")));
        });
    }

    private void newEvent(List<Photo> selected, String suggested) {
        EventDialogs.details(this, "新建记忆事件", new EventDialogs.Details(suggested, "", ""),
                "保存一份应用内照片副本，供授权变更后继续访问。卸载应用可能丢失副本。",
                info -> run(() -> stores.memories.create(info.title(), info.description(), info.tags(), selected), this::openEvent));
    }

    private void candidates() {
        title("候选记忆");
        actions.removeAllViews();
        status.setText("正在按拍摄时间整理候选…");
        run(() -> stores.memories.candidates(screenshots), groups -> {
            Links list = new Links(this);
            int count = 0;
            for (List<Photo> group : groups) {
                Photo cover = group.get(0);
                if (ignored.contains(cover.id())) continue;
                count++;
                list.add(cover.date() + " 的记忆", group.size() + " 张照片", cover, () -> candidate(group));
            }
            content(list.view);
            status.setText(count == 0 ? "暂无候选。至少三张同日且相邻间隔不超过三小时的未归档照片可生成候选。"
                    : "选定照片并确认后，候选才会成为正式记忆事件。");
            action(screenshots ? "排除截图" : "包含截图", () -> { screenshots = !screenshots; candidates(); });
        });
    }

    private void candidate(List<Photo> group) {
        new AlertDialog.Builder(this).setTitle(group.get(0).date() + " 的记忆")
                .setItems(new String[]{"使用这 " + group.size() + " 张", "重新选择照片", "本次忽略"}, (dialog, which) -> {
                    String suggested = group.get(0).date() + " 的记忆";
                    if (which == 0) newEvent(group, suggested);
                    if (which == 1) EventDialogs.photos(this, "选择候选照片", group, group.size(), chosen -> newEvent(chosen, suggested));
                    if (which == 2) { ignored.add(group.get(0).id()); candidates(); }
                }).show();
    }

    private record EventPage(MemoryEvent event, List<Photo> photos) {}

    private void detail() {
        run(() -> new EventPage(stores.memories.get(id), stores.memories.photos(id)), page -> {
            MemoryEvent event = page.event();
            List<Photo> photos = page.photos();
            title(event.title());
            status.setText(event.date() + " · " + photos.size() + " 张照片"
                    + (event.tags().isEmpty() ? "" : " · " + event.tags())
                    + (event.description().isEmpty() ? "" : "\n" + event.description()));
            RecyclerView list = new RecyclerView(this);
            new PhotoGrid(list, 3, photo -> photoMenu(photo, photos.size()),
                    photo -> photo.id() == event.cover() ? "封面" : photo.date().toString()).replace(photos);
            content(list);
            actions.removeAllViews();
            action("添加照片", () -> run(() -> stores.memories.selectable(), available -> {
                List<Photo> choices = available.stream().filter(photo -> photos.stream().noneMatch(p -> p.id() == photo.id()))
                        .collect(java.util.stream.Collectors.toList());
                EventDialogs.photos(this, "添加到事件", choices, Math.max(1, choices.size()), chosen ->
                        new AlertDialog.Builder(this).setTitle("保存应用内副本？").setNegativeButton("取消", null)
                                .setPositiveButton("添加", (dialog, which) -> update(() -> stores.memories.add(id, chosen))).show());
            }));
            if (!photos.isEmpty()) action("创作影像故事", () -> startActivity(StoryActivity.create(this, id)));
            if (!photos.isEmpty()) action("时光回访", () -> startActivity(RevisitActivity.open(this, "list", id, 0)));
            action("管理事件", () -> manage(event, photos));
        });
    }

    private void photoMenu(Photo photo, int size) {
        new AlertDialog.Builder(this).setTitle(photo.name())
                .setItems(new String[]{"查看照片", "设为封面", "移出事件"}, (dialog, which) -> {
                    if (which == 0) startActivity(MediaActivity.detail(this, photo.id()));
                    if (which == 1) update(() -> stores.memories.setCover(id, photo.id()));
                    if (which == 2) {
                        if (size == 1) new AlertDialog.Builder(this).setTitle("移出最后一张照片？")
                                .setMessage("这条记忆会保留为空事件，照片仍可在影像库查看。")
                                .setNegativeButton("取消", null).setPositiveButton("移出",
                                        (confirm, button) -> update(() -> stores.memories.remove(id, photo.id()))).show();
                        else update(() -> stores.memories.remove(id, photo.id()));
                    }
                }).show();
    }

    private void manage(MemoryEvent event, List<Photo> photos) {
        new AlertDialog.Builder(this).setTitle("管理事件")
                .setItems(new String[]{"编辑标题、故事与标签", "合并到另一事件", "拆分照片为新事件", "删除事件", event.hidden() ? "恢复回顾" : "从回顾中隐藏"},
                        (dialog, which) -> {
                            if (which == 0) EventDialogs.details(this, "编辑事件",
                                    new EventDialogs.Details(event.title(), event.description(), event.tags()), null,
                                    info -> update(() -> stores.memories.update(id, info.title(), info.description(), info.tags())));
                            if (which == 1) merge();
                            if (which == 2) {
                                if (photos.size() < 2) { status.setText("至少两张照片才能拆分"); return; }
                                EventDialogs.photos(this, "选择要拆出的照片", photos, photos.size() - 1, chosen ->
                                        EventDialogs.details(this, "新事件", new EventDialogs.Details("", "", ""), null,
                                                info -> run(() -> stores.memories.split(id, info.title(), info.description(), info.tags(), chosen),
                                                        created -> startActivity(open(this, "detail", created)))));
                            }
                            if (which == 4) update(() -> {
                                stores.memories.hidden(id, !event.hidden());
                                com.memoframe.app.revisit.MemoryWidget.refresh(stores.app);
                            });
                            if (which == 3) new AlertDialog.Builder(this).setTitle("删除这个事件？")
                                    .setMessage("原图和创作草稿仍会保留，当前事件的照片关联及回访记录将移除。")
                                    .setNegativeButton("取消", null).setPositiveButton("删除事件",
                                            (confirm, button) -> run(() -> { stores.memories.delete(id); return id; }, ignored -> finish())).show();
                        }).show();
    }

    private void merge() {
        run(() -> stores.memories.search(""), events -> {
            var targets = events.stream().filter(event -> event.id() != id).collect(java.util.stream.Collectors.toList());
            if (targets.isEmpty()) { status.setText("暂时没有另一个事件可以合并"); return; }
            String[] labels = targets.stream().map(MemoryEvent::title).toArray(String[]::new);
            new AlertDialog.Builder(this).setTitle("选择保留的事件").setItems(labels, (dialog, which) -> {
                MemoryEvent target = targets.get(which);
                new AlertDialog.Builder(this).setTitle("合并到「" + target.title() + "」？")
                        .setMessage("保留目标标题和故事，并把当前照片加入目标事件。")
                        .setNegativeButton("取消", null).setPositiveButton("合并", (confirm, button) ->
                                run(() -> { stores.memories.merge(id, target.id()); return target.id(); }, this::openEvent)).show();
            }).show();
        });
    }

    private void openEvent(long event) {
        startActivity(open(this, "detail", event));
        finish();
    }

    @Override protected void onRestart() {
        super.onRestart();
        if ("detail".equals(getIntent().getStringExtra("mode"))) detail();
    }

    @FunctionalInterface private interface Change { void apply() throws Exception; }

    private void update(Change change) {
        enableActions(false);
        run(() -> { change.apply(); return id; }, changed -> detail());
    }
}
