package com.memoframe.app.ui;

import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.CancellationSignal;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.media.Photo;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.MemoryWidget;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class RecallActivity extends ToolActivity {
    private String mode;
    private LocalDate day;
    private List<Photo> results = List.of();
    private final Set<Long> seen = new HashSet<>();
    private int position;
    private CancellationSignal loading;

    public static Intent open(Context context, String mode) {
        return new Intent(context, RecallActivity.class).putExtra("mode", mode);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        mode = state == null ? getIntent().getStringExtra("mode") : state.getString("mode");
        if (mode == null) mode = "today";
        if (state != null && state.containsKey("day")) day = LocalDate.parse(state.getString("day"));
        if (state != null) {
            long[] visited = state.getLongArray("seen");
            if (visited != null) for (long id : visited) seen.add(id);
        }
    }

    @Override protected void onResume() { super.onResume(); load(); }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("mode", mode);
        if (day != null) state.putString("day", day.toString());
        state.putLongArray("seen", seen.stream().mapToLong(Long::longValue).toArray());
        super.onSaveInstanceState(state);
    }

    @Override protected void onStop() {
        if (loading != null) loading.cancel();
        super.onStop();
    }

    private void load() {
        title(switch (mode) {
            case "random" -> "随机回顾";
            case "date" -> day.toString();
            default -> "往年今日";
        });
        actions.removeAllViews();
        body.removeAllViews();
        if (!stores.preferences.getBoolean(Recalls.ENABLED, true)) {
            status.setText("回顾已关闭。可在设置中重新开启。");
            return;
        }
        status.setText("正在查找可回顾的照片…");
        if (loading != null) loading.cancel();
        var requested = new CancellationSignal();
        loading = requested;
        String filter = mode;
        LocalDate date = day;
        run(() -> {
            stores.recalls.checkAccess(requested);
            return switch (filter) {
                case "random" -> stores.recalls.random();
                case "date" -> stores.recalls.onDate(date);
                default -> stores.recalls.today(LocalDate.now());
            };
        }, photos -> {
            if (loading != requested || requested.isCanceled()) return;
            results = photos;
            position = 0;
            showNext();
        });
    }

    private void showNext() {
        actions.removeAllViews();
        body.removeAllViews();
        while (position < results.size() && seen.contains(results.get(position).id())) position++;
        if (position >= results.size()) {
            status.setText(results.isEmpty() ? "这个范围没有可回顾的照片" : "本轮已回顾完毕");
            if (!"random".equals(mode)) action("随机回顾", () -> changeMode("random"));
            if (!seen.isEmpty()) action("重新开始本轮", () -> { seen.clear(); load(); });
            action("选择日期", this::chooseDay);
            return;
        }
        Photo photo = results.get(position);
        var image = PhotoGrid.largeImage(this);
        PhotoGrid.show(image, photo);
        content(image);
        status.setText(photo.date() + (photo.favorite() ? " · 已珍藏" : "")
                + ("ADDED".equals(photo.timeSource()) ? "（添加日期）" : ""));
        action("下一张", () -> { seen.add(photo.id()); position++; showNext(); });
        if (!photo.favorite()) action("珍藏", () -> run(() -> {
            stores.media.favorite(photo.id(), true);
            return photo.id();
        }, id -> status.setText(photo.date() + " · 已珍藏")));
        action("归入记忆事件", () -> startActivity(MemoryActivity.open(this, "attach", photo.id())));
        action("回顾选项", () -> new AlertDialog.Builder(this).setTitle("回顾选项")
                .setItems(new String[]{"隐藏这个日期", "选择其他日期"}, (dialog, which) -> {
                    if (which == 1) chooseDay();
                    else new AlertDialog.Builder(this).setTitle("隐藏 " + photo.date() + "？")
                            .setMessage("该日期不会出现在回顾中，可在设置中恢复。")
                            .setNegativeButton("取消", null).setPositiveButton("隐藏", (confirm, button) ->
                                    run(() -> { stores.recalls.hide(photo.date()); return photo.date(); },
                                            hidden -> { MemoryWidget.refresh(this); load(); })).show();
                }).show());
    }

    private void chooseDay() {
        LocalDate initial = day == null ? LocalDate.now() : day;
        new DatePickerDialog(this, (view, y, m, d) -> {
            day = LocalDate.of(y, m + 1, d);
            changeMode("date");
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
    }

    private void changeMode(String next) {
        mode = next;
        seen.clear();
        load();
    }
}
