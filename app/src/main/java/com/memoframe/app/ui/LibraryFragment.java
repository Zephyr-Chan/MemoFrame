package com.memoframe.app.ui;

import android.app.DatePickerDialog;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.MediaLibrary;
import com.memoframe.app.media.PhotoAccess;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class LibraryFragment extends Fragment {
    private final androidx.activity.result.ActivityResultLauncher<String[]> permissions =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> reload(true));
    private final androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(50), uris -> {
                if (!uris.isEmpty()) task(() -> this.stores.media.importPicked(uris), count -> {
                    reload(false);
                    this.status.setText(count + " 张照片已导入");
                }, this::error);
            });
    private Stores stores;
    private PhotoGrid adapter;
    private TextView status;
    private Button scan;
    private CancellationSignal signal;
    private String filter = "";
    private LocalDate date;
    private boolean loading, more;
    private int generation;

    public LibraryFragment() { super(R.layout.fragment_library); }

    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        if (saved != null) {
            filter = saved.getString("filter", "");
            if (saved.containsKey("date")) date = LocalDate.parse(saved.getString("date"));
        }
        status = root.findViewById(R.id.status);
        scan = root.findViewById(R.id.scan);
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
        root.findViewById(R.id.filter).setOnClickListener(v -> filters());
        root.findViewById(R.id.media_tools).setOnClickListener(v -> tools());
        RecyclerView grid = root.findViewById(R.id.grid);
        adapter = new PhotoGrid(grid, 3, photo -> startActivity(MediaActivity.detail(requireContext(), photo.id())),
                photo -> (photo.favorite() ? "★ " : "") + photo.date());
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
            status.setText(getString(scope) + (adapter.getItemCount() == 0 ? " · 没有符合条件的照片" : "")
                    + ("favorites".equals(nextFilter) ? " · 珍藏" : "") + (nextDate == null ? "" : " · " + nextDate));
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

    private void filters() {
        new AlertDialog.Builder(requireContext()).setTitle("筛选影像")
                .setItems(new String[]{"全部", "珍藏", "指定日期"}, (dialog, which) -> {
                    if (which == 2) {
                        LocalDate initial = date == null ? LocalDate.now() : date;
                        new DatePickerDialog(requireContext(), (view, year, month, day) -> {
                            date = LocalDate.of(year, month + 1, day);
                            filter = "";
                            reload(false);
                        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth()).show();
                    } else {
                        filter = which == 1 ? "favorites" : "";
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
                            startActivity(new android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    android.net.Uri.fromParts("package", requireContext().getPackageName(), null)));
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
