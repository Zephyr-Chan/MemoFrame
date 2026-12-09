package com.memoframe.app.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public final class EventDialogs {
    private EventDialogs() {}

    public record Details(String title, String description, String tags) {}

    public static void details(Context context, String header, Details initial, String note, Consumer<Details> save) {
        View content = LayoutInflater.from(context).inflate(R.layout.dialog_event, null);
        EditText title = content.findViewById(R.id.event_name);
        EditText story = content.findViewById(R.id.event_story);
        EditText tags = content.findViewById(R.id.event_tags);
        title.setText(initial.title());
        story.setText(initial.description());
        tags.setText(initial.tags());
        AlertDialog dialog = new AlertDialog.Builder(context).setTitle(header).setView(content)
                .setMessage(note).setNegativeButton("取消", null).setPositiveButton("保存", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String name = title.getText().toString().trim();
            if (name.isEmpty() || name.codePointCount(0, name.length()) > 80) {
                title.setError("请输入 1–80 个字符");
                return;
            }
            dialog.dismiss();
            save.accept(new Details(name, story.getText().toString(), tags.getText().toString()));
        }));
        dialog.show();
    }

    public static void photos(Context context, String title, List<Photo> photos, int max, Consumer<List<Photo>> next) {
        if (photos.isEmpty()) {
            new AlertDialog.Builder(context).setTitle(title).setMessage("没有可选照片。请先在影像库扫描或导入。")
                    .setPositiveButton("返回", null).show();
            return;
        }
        String[] labels = photos.stream().map(photo -> (photo.favorite() ? "★ " : "") + photo.name() + " · " + photo.date())
                .toArray(String[]::new);
        boolean[] selected = new boolean[photos.size()];
        AlertDialog dialog = new AlertDialog.Builder(context).setTitle(title + "（最多 " + max + " 张）")
                .setMultiChoiceItems(labels, selected, (d, which, checked) -> selected[which] = checked)
                .setPositiveButton("继续", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            List<Photo> chosen = new ArrayList<>();
            for (int i = 0; i < selected.length; i++) if (selected[i]) chosen.add(photos.get(i));
            if (chosen.isEmpty() || chosen.size() > max) {
                dialog.setTitle("请选择 1–" + max + " 张照片");
                return;
            }
            dialog.dismiss();
            next.accept(chosen);
        }));
        dialog.show();
    }
}
