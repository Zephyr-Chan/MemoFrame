package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.SearchView;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;

public final class MemoryFragment extends Fragment {
    private Stores stores;
    private String query = "";
    private int revision;
    private Links links;
    private FrameLayout container;
    private TextView status;

    public MemoryFragment() { super(R.layout.fragment_page); }

    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        if (saved != null) query = saved.getString("query", "");
        ((TextView) root.findViewById(R.id.title)).setText(R.string.memory_title);
        status = root.findViewById(R.id.detail);
        status.setVisibility(View.VISIBLE);
        Button create = root.findViewById(R.id.primary);
        create.setVisibility(View.VISIBLE);
        create.setText("新建记忆");
        create.setOnClickListener(view -> startActivity(MemoryActivity.open(requireContext(), "new", -1)));
        Button candidates = root.findViewById(R.id.secondary);
        candidates.setVisibility(View.VISIBLE);
        candidates.setText("候选记忆");
        candidates.setOnClickListener(view -> startActivity(MemoryActivity.open(requireContext(), "candidate", -1)));
        FrameLayout body = root.findViewById(R.id.body);
        android.widget.LinearLayout panel = new android.widget.LinearLayout(requireContext());
        panel.setOrientation(android.widget.LinearLayout.VERTICAL);
        SearchView search = new SearchView(requireContext());
        search.setIconifiedByDefault(false);
        search.setQueryHint("搜索标题和标签");
        search.setQuery(query, false);
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String text) { search.clearFocus(); return true; }
            @Override public boolean onQueryTextChange(String text) { query = text; refresh(); return true; }
        });
        panel.addView(search);
        container = new FrameLayout(requireContext());
        panel.addView(container, new android.widget.LinearLayout.LayoutParams(-1, 0, 1));
        body.addView(panel);
    }

    @Override public void onResume() { super.onResume(); refresh(); }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("query", query);
    }

    private void refresh() {
        View root = getView();
        if (root == null || container == null) return;
        int request = ++revision;
        String search = query;
        stores.io.execute(() -> {
            try {
                var results = stores.memories.search(search);
                root.post(() -> {
                    if (getView() != root || request != revision) return;
                    status.setText(results.isEmpty() ? (search.isEmpty() ? "还没有记忆事件" : "没有匹配的事件")
                            : results.size() + " 个记忆事件");
                    links = new Links(requireContext());
                    for (var event : results) links.add(event.title(), event.date() + (event.tags().isEmpty() ? "" : " · " + event.tags()),
                            () -> startActivity(MemoryActivity.open(requireContext(), "detail", event.id())));
                    container.removeAllViews();
                    container.addView(links.view);
                });
            } catch (Exception error) {
                root.post(() -> { if (getView() == root && request == revision) status.setText(ToolActivity.errorMessage(error)); });
            }
        });
    }
}
