package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;

public final class CreateFragment extends Fragment {
    public CreateFragment() { super(R.layout.fragment_page); }

    @Override public void onViewCreated(View root, Bundle state) {
        ((TextView) root.findViewById(R.id.title)).setText(R.string.create_title);
        Button create = root.findViewById(R.id.primary);
        create.setText("新建影像故事");
        create.setVisibility(View.VISIBLE);
        create.setOnClickListener(view -> startActivity(StoryActivity.create(requireContext(), 0)));
        Button archive = root.findViewById(R.id.secondary);
        archive.setVisibility(View.VISIBLE);
        archive.setText("作品档案");
        archive.setOnClickListener(view -> startActivity(ArchiveActivity.open(requireContext())));
    }

    @Override public void onResume() {
        super.onResume();
        View root = requireView();
        Stores stores = Stores.get(requireContext());
        stores.io.execute(() -> {
            try {
                var drafts = stores.stories.drafts();
                root.post(() -> {
                    if (getView() != root) return;
                    TextView status = root.findViewById(R.id.detail);
                    status.setText(drafts.isEmpty() ? "还没有草稿" : drafts.size() + " 份草稿");
                    status.setVisibility(View.VISIBLE);
                    Links links = new Links(requireContext());
                    for (var draft : drafts) links.add(draft.title(), "PAIR".equals(draft.template()) ? "双图对照" : "时间轴",
                            () -> startActivity(StoryActivity.edit(requireContext(), draft.id())));
                    FrameLayout body = root.findViewById(R.id.body);
                    body.removeAllViews();
                    body.addView(links.view);
                });
            } catch (Exception error) {
                root.post(() -> {
                    if (getView() != root) return;
                    TextView status = root.findViewById(R.id.detail);
                    status.setVisibility(View.VISIBLE);
                    status.setText(ToolActivity.errorMessage(error));
                });
            }
        });
    }
}
