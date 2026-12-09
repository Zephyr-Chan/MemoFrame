package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;

public final class DiscoverFragment extends Fragment {
    public DiscoverFragment() { super(R.layout.fragment_page); }

    @Override public void onViewCreated(View root, Bundle state) {
        ((TextView) root.findViewById(R.id.title)).setText(R.string.discover_title);
        TextView detail = root.findViewById(R.id.detail);
        detail.setVisibility(View.VISIBLE);
        detail.setText("回看一张照片，补写一段故事。");
        Button primary = root.findViewById(R.id.primary);
        primary.setVisibility(View.VISIBLE);
        primary.setText("往年今日");
        primary.setOnClickListener(v -> startActivity(RecallActivity.open(requireContext(), "today")));
        FrameLayout body = root.findViewById(R.id.body);
        Links links = new Links(requireContext());
        links.add("随机回顾", "从可访问的影像中发现一段回忆", () -> startActivity(RecallActivity.open(requireContext(), "random")));
        links.add("候选记忆", "", () -> startActivity(MemoryActivity.open(requireContext(), "candidate", -1)));
        links.add("待清理照片", "", () -> startActivity(MediaActivity.open(requireContext(), "trash")));
        links.add("打开影像库", "", () -> ((MainActivity) requireActivity()).open(1));
        links.add("继续创作", "", () -> ((MainActivity) requireActivity()).open(3));
        links.add("作品档案", "", () -> startActivity(ArchiveActivity.open(requireContext())));
        links.add("设置与统计", "", () -> startActivity(SettingsActivity.open(requireContext())));
        body.addView(links.view);
    }
}
