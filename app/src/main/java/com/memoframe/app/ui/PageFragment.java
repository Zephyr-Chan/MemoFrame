package com.memoframe.app.ui;

import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.media.PhotoAccess;

public class PageFragment extends Fragment {
    private static final int[] TITLES = {R.string.discover_title, R.string.library_title,
            R.string.memory_title, R.string.create_title};
    private final ActivityResultLauncher<String[]> permissions = registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(), result -> refresh());
    private int tab;

    public PageFragment() {
        super(R.layout.fragment_page);
    }

    public static PageFragment forTab(int tab) {
        PageFragment page = new PageFragment();
        Bundle args = new Bundle();
        args.putInt("tab", tab);
        page.setArguments(args);
        return page;
    }

    @Override public void onViewCreated(View root, Bundle state) {
        tab = requireArguments().getInt("tab");
        ((TextView) root.findViewById(R.id.title)).setText(TITLES[tab]);
        Button primary = root.findViewById(R.id.primary);
        if (tab == 0 || tab == 1) {
            primary.setVisibility(View.VISIBLE);
            primary.setText(tab == 0 ? R.string.open_library : R.string.library_access);
            primary.setOnClickListener(view -> {
                if (tab == 0) ((MainActivity) requireActivity()).open(1);
                else permissions.launch(PhotoAccess.permissions());
            });
        }
    }

    @Override public void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        if (tab != 1 || getView() == null) return;
        TextView detail = requireView().findViewById(R.id.detail);
        detail.setVisibility(View.VISIBLE);
        detail.setText(switch (PhotoAccess.scope(requireContext())) {
            case FULL -> R.string.access_full;
            case SELECTED -> R.string.access_partial;
            case NONE -> R.string.access_none;
        });
    }
}
