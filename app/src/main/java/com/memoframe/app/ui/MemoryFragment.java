package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.SearchView;
import android.widget.TextView;
import android.view.Gravity;
import androidx.fragment.app.Fragment;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.memory.MemoryStore;
import java.time.YearMonth;

/** 按用户选择的文件夹加载记忆时间线，提供新建与地图入口。 */
public final class MemoryFragment extends Fragment {
    private Stores stores;
    private String query = "";
    private int revision;
    private PhotoTimeline<MemoryStore.Card> timeline;
    private TextView empty;
    private final Runnable searchLater = this::refresh;
    private FrameLayout container;
    private TextView status;
    private long folder;
    private TextView folderTitle;

    /** 把 fragment_page.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public MemoryFragment() { super(R.layout.fragment_page); }

    /** 在视图创建后连接按用户选择的文件夹加载记忆时间线的操作入口。具体入口见 chooseFolder。 */
    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        if (saved != null) query = saved.getString("query", "");
        if (saved != null) folder = saved.getLong("folder", 0);
        folderTitle = root.findViewById(R.id.title);
        folderTitle.setText("全部记忆  ⌄");
        folderTitle.setTextColor(requireContext().getColor(R.color.timeline_ink));
        folderTitle.setOnClickListener(view -> chooseFolder());
        status = root.findViewById(R.id.detail);
        status.setTextColor(requireContext().getColor(R.color.timeline_muted));
        status.setVisibility(View.VISIBLE);
        Button create = root.findViewById(R.id.primary);
        create.setVisibility(View.VISIBLE);
        create.setText("添加照片");
        create.setOnClickListener(view -> {
            if (folder > 0) startActivity(CollectionActivity.open(requireContext()).putExtra("collection", folder).putExtra("add", true));
            else startActivity(MemoryActivity.open(requireContext(), "new", -1));
        });
        root.findViewById(R.id.memory_candidates).setOnClickListener(view ->
                startActivity(MemoryActivity.open(requireContext(), "candidate", -1)));
        root.findViewById(R.id.memory_projects).setOnClickListener(view ->
                startActivity(new android.content.Intent(requireContext(), CollectionActivity.class)));
        root.findViewById(R.id.memory_trips).setOnClickListener(view ->
                startActivity(new android.content.Intent(requireContext(), TripActivity.class)));
        container = root.findViewById(R.id.body);
        timeline = new PhotoTimeline<>(requireContext(), card ->
                startActivity(MemoryActivity.open(requireContext(), "detail", card.event().id())));
        container.addView(timeline);
        empty = new TextView(requireContext());
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(requireContext().getColor(R.color.timeline_muted));
        empty.setTextSize(16);
        empty.setVisibility(View.GONE);
        container.addView(empty);
        SearchView search = root.findViewById(R.id.memory_search);
        SearchStyle.apply(search);
        search.setQuery(query, false);
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            /** 用户确认搜索时处理当前关键词并返回是否接管了该事件。 */
            @Override public boolean onQueryTextSubmit(String text) { search.clearFocus(); return true; }
            /** 输入变化时按当前关键词更新查询条件。 */
            @Override public boolean onQueryTextChange(String text) {
                query = text;
                revision++;
                root.removeCallbacks(searchLater);
                root.postDelayed(searchLater, 250);
                return true;
            }
        });
    }

    /** 每次返回前台都调用 refresh，保证显示的是本次返回时的内容。 */
    @Override public void onResume() { super.onResume(); refresh(); }

    /** 把 query、folder 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("query", query);
        state.putLong("folder", folder);
    }

    /** 按当前文件夹和搜索条件刷新事件时间线。回调要核对本轮 revision，较早发起的任务不能覆盖后来的结果。 */
    private void refresh() {
        View root = getView();
        if (root == null || container == null) return;
        int request = ++revision;
        String search = query;
        stores.io.execute(() -> {
            try {
                var results = stores.memories.cards(search);
                var folders = stores.collections.cards();
                String folderName = "全部记忆";
                if (folder > 0) {
                    var chosen = folders.stream().filter(item -> item.id() == folder).findFirst();
                    if (chosen.isPresent()) {
                        folderName = chosen.get().title();
                        var ids = stores.collections.timeline(folder).stream().map(item -> item.event().id())
                                .collect(java.util.stream.Collectors.toSet());
                        results.removeIf(item -> !ids.contains(item.event().id()));
                    } else folder = 0;
                }
                String heading = folderName;
                root.post(() -> {
                    if (getView() != root || request != revision) return;
                    status.setText(results.isEmpty() ? (search.isEmpty() ? "还没有记忆事件" : "没有匹配的事件")
                            : results.size() + " 个记忆事件");
                    folderTitle.setText(heading + "  ⌄");
                    timeline.replace(results.stream().map(card -> {
                        String tags = card.event().tags();
                        String meta = card.event().date() + "  ·  " + card.count() + " 张"
                                + (tags == null || tags.isBlank() ? "" : "  ·  " + tags);
                        return new PhotoTimeline.Entry<>(YearMonth.from(card.event().date()), card.event().title(), meta,
                                card.place(), PhotoTimeline.previews(card.cover(), card.previews()), card);
                    }).collect(java.util.stream.Collectors.toList()));
                    timeline.setVisibility(results.isEmpty() ? View.GONE : View.VISIBLE);
                    empty.setText(search.isEmpty() ? "还没有记忆\n从一组照片开始创建" : "没有匹配的记忆");
                    empty.setVisibility(results.isEmpty() ? View.VISIBLE : View.GONE);
                });
            } catch (Exception error) {
                root.post(() -> { if (getView() == root && request == revision) status.setText(ScreenTasks.errorMessage(error)); });
            }
        });
    }

    /** 显示现有记忆文件夹，选中后只查询该文件夹的事件。 */
    private void chooseFolder() {
        View root = getView();
        stores.io.execute(() -> {
            var folders = stores.collections.cards();
            if (root == null) return;
            root.post(() -> {
                if (getView() != root) return;
                String[] labels = new String[folders.size() + 2];
                labels[0] = "全部记忆";
                for (int i = 0; i < folders.size(); i++) labels[i + 1] = folders.get(i).title();
                labels[labels.length - 1] = "＋ 新建记忆文件夹";
                ChoiceSheet.show(requireContext(), "记忆文件夹", labels, -1, index -> {
                    if (index == labels.length - 1) createFolder();
                    else { folder = index == 0 ? 0 : folders.get(index - 1).id(); refresh(); }
                });
            });
        });
    }

    /** 收集文件夹名称和说明，创建后在记忆首页按新分组显示。 */
    private void createFolder() {
        android.widget.EditText name = new android.widget.EditText(requireContext());
        name.setSingleLine(true);
        name.setHint("输入你想用的文件夹名称");
        name.setPadding(24, 14, 24, 14);
        new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("新建记忆文件夹")
                .setView(name).setNegativeButton("取消", null).setPositiveButton("创建", (dialog, which) -> {
                    String title = name.getText().toString().trim();
                    if (title.isEmpty()) return;
                    stores.io.execute(() -> {
                        try {
                            long created = stores.collections.create(title, title, "");
                            View root = getView();
                            if (root != null) root.post(() -> { if (getView() == root) { folder = created; refresh(); } });
                        } catch (Exception error) {
                            View root = getView();
                            if (root != null) root.post(() -> { if (getView() == root) status.setText(ScreenTasks.errorMessage(error)); });
                        }
                    });
                }).show();
    }

    /** 视图销毁前，移除排队的界面回调、清空不再使用的引用。 */
    @Override public void onDestroyView() {
        if (getView() != null) getView().removeCallbacks(searchLater);
        revision++;
        super.onDestroyView();
    }
}
