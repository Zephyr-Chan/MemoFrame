package com.memoframe.app.ui;

import android.app.DatePickerDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.DemoMedia;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.PhotoAccess;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class LibraryFragment extends Fragment {
    private final ActivityResultLauncher<String[]> permissions =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> reload(true));
    private final ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(50), uris -> {
                if (!uris.isEmpty()) task(() -> this.stores.media.importPicked(uris), count -> {
                    if (count > 0) {
                        filter = "";
                        date = null;
                    }
                    reload(false);
                }, this::error);
            });
    private Stores stores;
    private PhotoGrid adapter;
    private TextView status;
    private Button scan, filterButton, emptyAction;
    private View emptyPanel;
    private CancellationSignal signal;
    private String filter = "";
    private LocalDate date;
    private boolean loading, more;
    private int generation;

    public LibraryFragment() { super(R.layout.fragment_library); }

    public static LibraryFragment demo() {
        LibraryFragment page = new LibraryFragment();
        Bundle arguments = new Bundle();
        arguments.putString("filter", DemoMedia.FILTER);
        page.setArguments(arguments);
        return page;
    }

    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        Bundle initial = saved == null ? getArguments() : saved;
        if (initial != null) {
            filter = initial.getString("filter", "");
            if (initial.containsKey("date")) date = LocalDate.parse(initial.getString("date"));
        }
        status = root.findViewById(R.id.status);
        scan = root.findViewById(R.id.scan);
        filterButton = root.findViewById(R.id.filter);
        emptyPanel = root.findViewById(R.id.library_empty);
        emptyAction = root.findViewById(R.id.library_demo);
        scan.setOnClickListener(view -> {
            if (signal != null) {
                signal.cancel();
                return;
            }
            stores.preferences.edit().putBoolean("scan_enabled", true).apply();
            if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.NONE) permissions.launch(PhotoAccess.permissions());
            else reload(true);
        });
        root.findViewById(R.id.import_photos).setOnClickListener(v -> picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        filterButton.setOnClickListener(v -> filters());
        root.findViewById(R.id.media_tools).setOnClickListener(v -> tools());
        RecyclerView grid = root.findViewById(R.id.grid);
        int columns = getResources().getConfiguration().screenWidthDp >= 600 ? 4 : 3;
        adapter = new PhotoGrid(grid, columns, photo -> startActivity(MediaActivity.detail(requireContext(), photo.id())),
                photo -> (photo.favorite() ? "★ " : "") + (photo.privatePath() != null && photo.privatePath().startsWith(DemoMedia.FOLDER)
                        ? photo.name().replaceFirst("^演示 · ", "") : photo.date()));
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView list, int dx, int dy) {
                var manager = (GridLayoutManager) list.getLayoutManager();
                if (dy > 0 && more && !loading && manager.findLastVisibleItemPosition() >= adapter.getItemCount() - 9) {
                    load(false, adapter.getItemCount());
                }
            }
        });
    }

    @Override public void onResume() {
        super.onResume();
        if (PhotoAccess.scope(requireContext()) != PhotoAccess.Scope.FULL) adapter.replace(List.of());
        reload(true);
    }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("filter", filter);
        if (date != null) state.putString("date", date.toString());
    }

    @Override public void onDestroyView() {
        if (signal != null) signal.cancel();
        signal = null;
        generation++;
        super.onDestroyView();
    }

    private void reload(boolean refresh) {
        if (signal != null) signal.cancel();
        load(refresh, 0);
    }

    private void load(boolean refresh, int offset) {
        int request = ++generation;
        String nextFilter = filter;
        LocalDate nextDate = date;
        View root = getView();
        if (root == null) return;
        var pending = new CancellationSignal();
        signal = refresh ? pending : null;
        loading = true;
        if (offset == 0) emptyPanel.setVisibility(View.GONE);
        scan.setText(refresh ? "取消扫描" : getString(R.string.scan));
        if (refresh) status.setText("正在检查照片权限和索引…");
        task(() -> {
            if (refresh) {
                stores.media.checkPickerAccess();
                if (PhotoAccess.scope(stores.app) == PhotoAccess.Scope.NONE || stores.preferences.getBoolean("scan_enabled", false)) {
                    stores.media.scan(pending, count -> root.post(() -> {
                        if (request == generation) status.setText("已扫描 " + count + " 张");
                    }));
                }
            }
            return stores.media.page(nextFilter, nextDate, offset);
        }, page -> {
            if (request != generation) return;
            finishLoad();
            if (offset == 0) adapter.replace(page);
            else adapter.append(page);
            more = page.size() == MediaLibrary.PAGE_SIZE;
            int scope = switch (PhotoAccess.scope(requireContext())) {
                case FULL -> R.string.access_full;
                case SELECTED -> R.string.access_partial;
                case NONE -> R.string.access_none;
            };
            if (DemoMedia.FILTER.equals(nextFilter)) {
                status.setText(getString(R.string.demo_scope, adapter.getItemCount()));
            } else status.setText(scope);
            filterButton.setText(nextDate != null ? nextDate.toString() : switch (nextFilter) {
                case "favorites" -> "珍藏";
                case DemoMedia.FILTER -> getString(R.string.sort_demo);
                default -> getString(R.string.filter);
            });
            if (adapter.getItemCount() == 0) showEmpty(root);
        }, error -> {
            if (request != generation) return;
            finishLoad();
            error(error);
        });
    }

    private void finishLoad() {
        loading = false;
        signal = null;
        scan.setText(R.string.scan);
    }

    private void showEmpty(View root) {
        boolean filtered = date != null || "favorites".equals(filter);
        ((TextView) root.findViewById(R.id.library_empty_title)).setText(filtered ? R.string.filter_empty : R.string.library_empty);
        ((TextView) root.findViewById(R.id.library_empty_note)).setText(filtered ? R.string.filter_clear_note : R.string.demo_detail);
        emptyPanel.setVisibility(View.VISIBLE);
        emptyAction.setEnabled(true);
        emptyAction.setText(filtered ? R.string.filter_clear : R.string.demo_load);
        emptyAction.setOnClickListener(v -> {
            if (filtered) {
                filter = "";
                date = null;
                reload(false);
            } else loadDemo();
        });
    }

    private void loadDemo() {
        emptyAction.setEnabled(false);
        emptyAction.setText(R.string.demo_loading);
        task(() -> stores.demo.load(LocalDate.now()), count -> {
            filter = DemoMedia.FILTER;
            date = null;
            reload(false);
        }, issue -> {
            emptyAction.setEnabled(true);
            emptyAction.setText(R.string.demo_load);
            error(issue);
        });
    }

    private void filters() {
        new AlertDialog.Builder(requireContext()).setTitle("筛选影像")
                .setItems(new String[]{"全部照片", "珍藏", "指定日期", getString(R.string.sort_demo)}, (dialog, which) -> {
                    if (which == 2) {
                        LocalDate initial = date == null ? LocalDate.now() : date;
                        new DatePickerDialog(requireContext(), (view, year, month, day) -> {
                            date = LocalDate.of(year, month + 1, day);
                            filter = "";
                            reload(false);
                        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
                    } else {
                        filter = switch (which) {
                            case 1 -> "favorites";
                            case 3 -> DemoMedia.FILTER;
                            default -> "";
                        };
                        date = null;
                        reload(false);
                    }
                }).show();
    }

    private void tools() {
        String[] modes = {"review", "similar", "trash"};
        new AlertDialog.Builder(requireContext()).setTitle("整理影像")
                .setItems(new String[]{"滑动整理", "相似建议", "待清理", "重选相册访问范围"}, (dialog, which) -> {
                    if (which == 3) {
                        stores.preferences.edit().putBoolean("scan_enabled", true).apply();
                        if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.FULL) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", requireContext().getPackageName(), null)));
                        } else permissions.launch(PhotoAccess.permissions());
                    } else startActivity(MediaActivity.open(requireContext(), modes[which]));
                }).show();
    }

    private <T> void task(Callable<T> work, Consumer<T> done, Consumer<Exception> failed) {
        View view = getView();
        if (view == null) return;
        stores.io.execute(() -> {
            try {
                T result = work.call();
                view.post(() -> { if (getView() == view) done.accept(result); });
            } catch (Exception error) {
                view.post(() -> { if (getView() == view) failed.accept(error); });
            }
        });
    }

    private void error(Exception error) { status.setText(ToolActivity.errorMessage(error)); }
}
