package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.fragment.app.Fragment;
import com.bumptech.glide.Glide;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import java.time.LocalDate;

public final class DiscoverFragment extends Fragment {
    private boolean loading;

    public DiscoverFragment() { super(R.layout.fragment_discover); }

    @Override public void onViewCreated(View root, Bundle state) {
        Glide.with(this).load("file:///android_asset/demo/coast.jpg").centerCrop()
                .into((ImageView) root.findViewById(R.id.discover_hero));
        LocalDate today = LocalDate.now();
        ((TextView) root.findViewById(R.id.discover_date))
                .setText(getString(R.string.discover_date, today.getMonthValue(), today.getDayOfMonth()));
        root.findViewById(R.id.discover_settings).setOnClickListener(v -> startActivity(SettingsActivity.open(requireContext())));
        root.findViewById(R.id.discover_today).setOnClickListener(v -> startActivity(RecallActivity.open(requireContext(), "today")));
        root.findViewById(R.id.discover_random).setOnClickListener(v -> startActivity(RecallActivity.open(requireContext(), "random")));
        root.findViewById(R.id.discover_candidates).setOnClickListener(v -> startActivity(MemoryActivity.open(requireContext(), "candidate", -1)));
        root.findViewById(R.id.discover_trash).setOnClickListener(v -> startActivity(MediaActivity.open(requireContext(), "trash")));
        root.findViewById(R.id.discover_archive).setOnClickListener(v -> startActivity(ArchiveActivity.open(requireContext())));
        Button demo = root.findViewById(R.id.discover_demo);
        demo.setOnClickListener(v -> openDemo(root, demo));
    }

    @Override public void onResume() {
        super.onResume();
        View root = requireView();
        Stores stores = Stores.get(requireContext());
        stores.io.execute(() -> {
            boolean available = stores.demo.count() > 0;
            root.post(() -> {
                if (getView() == root && !loading) {
                    ((Button) root.findViewById(R.id.discover_demo)).setText(available ? R.string.demo_open : R.string.demo_load);
                }
            });
        });
    }

    private void openDemo(View root, Button button) {
        loading = true;
        button.setEnabled(false);
        button.setText(R.string.demo_loading);
        Stores stores = Stores.get(requireContext());
        stores.io.execute(() -> {
            try {
                stores.demo.load(LocalDate.now());
                root.post(() -> {
                    if (getView() != root) return;
                    loading = false;
                    button.setEnabled(true);
                    button.setText(R.string.demo_open);
                    ((MainActivity) requireActivity()).openDemoLibrary();
                });
            } catch (Exception error) {
                root.post(() -> {
                    if (getView() != root) return;
                    loading = false;
                    button.setEnabled(true);
                    button.setText(R.string.demo_load);
                    android.widget.Toast.makeText(requireContext(), ToolActivity.errorMessage(error), android.widget.Toast.LENGTH_LONG).show();
                });
            }
        });
    }
}
