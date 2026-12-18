package com.memoframe.app.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import android.widget.TextView;
import android.widget.Spinner;
import android.widget.ArrayAdapter;
import androidx.recyclerview.widget.RecyclerView;
import java.util.LinkedHashMap;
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
        photos(context, title, photos, 1, max, next);
    }

    public static void photos(Context context, String title, List<Photo> photos, int min, int max, Consumer<List<Photo>> next) {
        select(context, title, photos, min, max, false, next);
    }

    public static void select(Context context, String title, List<Photo> photos, int min, int max,
                              boolean preselect, Consumer<List<Photo>> next) {
        if (photos.isEmpty()) {
            new AlertDialog.Builder(context).setTitle(title).setMessage("没有可选照片。请先在影像库扫描或导入。")
                    .setPositiveButton("返回", null).show();
            return;
        }
        View content = LayoutInflater.from(context).inflate(R.layout.dialog_photos, null);
        TextView count = content.findViewById(R.id.photo_selection_count);
        RecyclerView grid = content.findViewById(R.id.photo_selection_grid);
        var metrics = context.getResources().getDisplayMetrics();
        grid.getLayoutParams().height = Math.min(Math.round(330 * metrics.density), Math.round(metrics.heightPixels * .44f));
        var selected = new LinkedHashMap<Long, Photo>();
        if (preselect) for (Photo photo : photos) selected.put(photo.id(), photo);
        AlertDialog dialog = new AlertDialog.Builder(context).setTitle(title).setView(content)
                .setPositiveButton(preselect ? "申请回收" : "继续", (d, which) -> next.accept(new ArrayList<>(selected.values())))
                .setNegativeButton("取消", null).create();
        count.setText(context.getString(R.string.photo_selection_count, selected.size(), max));
        PhotoGrid adapter = new PhotoGrid(grid, 2, photo -> {
            if (selected.remove(photo.id()) == null) {
                if (selected.size() >= max) {
                    count.setText(context.getString(R.string.photo_selection_limit, max));
                    return;
                }
                selected.put(photo.id(), photo);
            }
            count.setText(context.getString(R.string.photo_selection_count, selected.size(), max));
            ((PhotoGrid) grid.getAdapter()).updateSelection(photo);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(selected.size() >= min);
        }, photo -> (photo.favorite() ? "★ " : "") + photo.name(), photo -> selected.containsKey(photo.id()));
        adapter.replace(photos);
        Spinner albums = content.findViewById(R.id.photo_selection_album);
        var names = new java.util.TreeSet<String>();
        for (Photo photo : photos) names.add(photo.bucket() == null || photo.bucket().isBlank() ? "未分类" : photo.bucket());
        List<String> options = new ArrayList<>();
        options.add("全部相簿");
        options.addAll(names);
        ArrayAdapter<String> albumAdapter = new ArrayAdapter<>(context, android.R.layout.simple_spinner_item, options);
        albumAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        albums.setAdapter(albumAdapter);
        albums.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position == 0) adapter.replace(photos);
                else {
                    String chosen = options.get(position);
                    adapter.replace(photos.stream().filter(photo -> chosen.equals(photo.bucket() == null || photo.bucket().isBlank()
                            ? "未分类" : photo.bucket())).collect(java.util.stream.Collectors.toList()));
                }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(selected.size() >= min));
        dialog.show();
    }
}
