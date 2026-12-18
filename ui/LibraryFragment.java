package com.memoframe.app.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Parcelable;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.SearchView;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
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
import com.memoframe.app.media.Photo;
import com.memoframe.app.media.PhotoAccess;
import com.memoframe.app.media.SmartAlbum;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import org.json.JSONArray;

public final class LibraryFragment extends Fragment {
    private final ActivityResultLauncher<String[]> permissions =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> reload(true));
    private final ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(50), uris -> {
                if (!uris.isEmpty()) task(() -> this.stores.media.importPicked(uris), count -> {
                    if (count > 0) clearFilters();
                    else reload(false);
                }, this::error);
            });
    private int loaded = MediaLibrary.PAGE_SIZE;
    private long focusAfterReturn = -1;
    private long openedId = -1;
    private final ActivityResultLauncher<Intent> viewer = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                Intent answer = result.getData();
                if (answer == null) return;
                long id = answer.getLongExtra("photo", -1);
                if (id == openedId || id < 0) return;
                focusAfterReturn = id;
                loaded = Math.max(loaded, answer.getIntExtra("index", 0) + MediaLibrary.PAGE_SIZE);
            });
    private final ActivityResultLauncher<Intent> calendar = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getData() == null) return;
                date = LocalDate.parse(result.getData().getStringExtra("date"));
                changeFilter();
            });
    private Stores stores;
    private LibraryGrid adapter;
    private RecyclerView grid;
    private SearchView search;
    private final List<Long> selected = new ArrayList<>();
    private final OnBackPressedCallback exitSelection = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() { clearSelection(); }
    };
    private final Runnable searchLater = this::changeFilter;
    private String query = "";
    private final int[] tabs = {R.id.library_all, R.id.library_starred, R.id.library_pending, R.id.library_samples};
    private final String[] filters = {"", "favorites", "unreviewed", DemoMedia.FILTER};
    private TextView status;
    private Button scan, filterButton, emptyAction;
    private View emptyPanel;
    private CancellationSignal signal;
    private String filter = "";
    private LocalDate date;
    private boolean loading, more, deferredReload;
    private boolean forceScan;
    private Parcelable scrollState;
    private int generation;

    public LibraryFragment() { super(R.layout.fragment_library); }

    public static LibraryFragment demo() {
        LibraryFragment page = new LibraryFragment();
        Bundle arguments = new Bundle();
        arguments.putString("filter", DemoMedia.FILTER);
        page.setArguments(arguments);
        return page;
    }

    public static LibraryFragment search() {
        LibraryFragment page = new LibraryFragment();
        Bundle arguments = new Bundle();
        arguments.putBoolean("focus_search", true);
        page.setArguments(arguments);
        return page;
    }

    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        Bundle initial = saved == null ? getArguments() : saved;
        if (initial != null) {
            filter = initial.getString("filter", "");
            if (initial.containsKey("date")) date = LocalDate.parse(initial.getString("date"));
            query = initial.getString("query", "");
            loaded = initial.getInt("loaded", MediaLibrary.PAGE_SIZE);
            openedId = initial.getLong("opened", -1);
            long[] ids = initial.getLongArray("selection");
            if (ids != null) for (long id : ids) selected.add(id);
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
            forceScan = true;
            stores.preferences.edit().putBoolean("scan_enabled", true).apply();
            if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.NONE) permissions.launch(PhotoAccess.permissions());
            else reload(true);
        });
        root.findViewById(R.id.import_photos).setOnClickListener(v -> picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        search = root.findViewById(R.id.library_search);
        SearchStyle.apply(search);
        search.setQuery(query, false);
        search.clearFocus();
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override public boolean onQueryTextSubmit(String text) {
                search.clearFocus();
                changeFilter();
                return true;
            }
            @Override public boolean onQueryTextChange(String text) {
                query = text;
                search.removeCallbacks(searchLater);
                search.postDelayed(searchLater, 220);
                return true;
            }
        });
        if (saved == null && getArguments() != null && getArguments().getBoolean("focus_search")) {
            search.post(() -> {
                if (!search.isAttachedToWindow()) return;
                search.requestFocus();
                var keyboard = (android.view.inputmethod.InputMethodManager) requireContext()
                        .getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
                View focus = search.findFocus();
                if (keyboard != null && focus != null) keyboard.showSoftInput(focus,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            });
        }
        for (int i = 0; i < tabs.length; i++) {
            String value = filters[i];
            root.findViewById(tabs[i]).setOnClickListener(v -> {
                filter = value;
                if (value.isEmpty()) date = null;
                changeFilter();
            });
        }
        filterButton.setOnClickListener(v -> pickDate());
        root.findViewById(R.id.album_filter).setOnClickListener(v -> chooseAlbum());
        root.findViewById(R.id.smart_albums).setOnClickListener(v -> albums());
        root.findViewById(R.id.media_tools).setOnClickListener(v -> tools());
        grid = root.findViewById(R.id.grid);
        int columns = getResources().getConfiguration().screenWidthDp >= 600 ? 4 : 2;
        adapter = new LibraryGrid(grid, columns, selected, this::openPhoto, this::toggle);
        root.findViewById(R.id.selection_compare).setOnClickListener(v -> {
            if (selected.size() == 2) startActivity(CompareActivity.open(requireContext(), ids()));
        });
        root.findViewById(R.id.selection_share).setOnClickListener(v -> {
            if (selected.size() > 100) {
                Toast.makeText(requireContext(), "一次最多分享 100 张照片", Toast.LENGTH_SHORT).show();
                return;
            }
            long[] chosen = ids();
            task(() -> stores.media.selection(chosen), photos -> PhotoShare.choose(requireContext(), photos), this::error);
        });
        root.findViewById(R.id.selection_trash).setOnClickListener(v -> queueSelected());
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(), exitSelection);
        root.findViewById(R.id.selection_cancel).setOnClickListener(v -> clearSelection());
        root.findViewById(R.id.selection_attach).setOnClickListener(v -> {
            startActivity(MemoryActivity.open(requireContext(), "attach", -1).putExtra("selection", ids()));
            clearSelection();
        });
        root.findViewById(R.id.selection_story).setOnClickListener(v -> {
            if (selected.size() > 6) {
                Toast.makeText(requireContext(), R.string.selection_too_many, Toast.LENGTH_LONG).show();
                return;
            }
            startActivity(StoryActivity.create(requireContext(), 0).putExtra("selection", ids()));
            clearSelection();
        });
        root.findViewById(R.id.selection_star).setOnClickListener(v -> {
            long[] ids = ids();
            boolean star = !adapter.allStarred();
            v.setEnabled(false);
            task(() -> { stores.media.favoriteAll(ids, star); return star; }, ignored -> {
                v.setEnabled(true);
                clearSelection();
                reload(false);
            }, issue -> { v.setEnabled(true); error(issue); });
        });
        updateSelection();
        updateFilters();
        grid.setItemAnimator(null);
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView list, int dx, int dy) {
                var manager = (GridLayoutManager) list.getLayoutManager();
                if (dy > 0 && more && !loading && manager.findLastVisibleItemPosition() >= adapter.getItemCount() - 9) {
                    load(false, adapter.photoCount());
                }
            }
        });
    }

    @Override public void onPause() {
        if (adapter.photoCount() > 0) scrollState = grid.getLayoutManager().onSaveInstanceState();
        super.onPause();
    }

    @Override public void onResume() {
        super.onResume();
        if (PhotoAccess.scope(requireContext()) != PhotoAccess.Scope.FULL) adapter.replace(List.of());
        reload(true);
    }

    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("filter", filter);
        state.putString("query", query);
        state.putInt("loaded", loaded);
        state.putLong("opened", openedId);
        state.putLongArray("selection", ids());
        if (date != null) state.putString("date", date.toString());
    }

    @Override public void onDestroyView() {
        search.removeCallbacks(searchLater);
        if (signal != null) signal.cancel();
        signal = null;
        generation++;
        super.onDestroyView();
    }

    private void reload(boolean refresh) {
        if (signal != null && !refresh) {
            // Let the permission scan finish before showing results for new filters.
            deferredReload = true;
            return;
        }
        deferredReload = false;
        if (signal != null) signal.cancel();
        load(refresh, 0);
    }

    private void load(boolean refresh, int offset) {
        int request = ++generation;
        String nextFilter = filter;
        LocalDate nextDate = date;
        String nextQuery = query;
        int limit = offset == 0 ? loaded : MediaLibrary.PAGE_SIZE;
        boolean doIndexRefresh = refresh && (forceScan
                || System.currentTimeMillis() - stores.preferences.getLong("last_media_scan_at", 0) > 60_000L);
        boolean forceIndexRefresh = refresh && forceScan;
        if (refresh) forceScan = false;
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
                stores.refreshMediaIndexIfNeeded(pending, count -> root.post(() -> {
                    if (doIndexRefresh) {
                        if (request == generation) status.setText(getString(R.string.scan_progress, count));
                    }
                }), forceIndexRefresh);
            }
            return stores.media.page(nextFilter, nextDate, nextQuery, offset, limit);
        }, page -> {
            if (request != generation) return;
            finishLoad();
            if (deferredReload) {
                reload(false);
                return;
            }
            if (offset == 0) {
                if (!selected.isEmpty()) selected.retainAll(page.stream().map(Photo::id).collect(Collectors.toSet()));
                adapter.replace(page);
                if (scrollState != null) grid.getLayoutManager().onRestoreInstanceState(scrollState);
                scrollState = null;
                if (focusAfterReturn > 0) {
                    int position = adapter.positionOf(focusAfterReturn);
                    focusAfterReturn = -1;
                    if (position >= 0) androidx.core.view.OneShotPreDrawListener.add(grid, () -> {
                        if (getView() != root || generation != request) return;
                        var manager = (GridLayoutManager) grid.getLayoutManager();
                        if (position < manager.findFirstVisibleItemPosition() || position > manager.findLastVisibleItemPosition())
                            manager.scrollToPositionWithOffset(position, grid.getHeight() / 3);
                    });
                }
                updateSelection();
            } else adapter.append(page);
            more = page.size() == limit;
            loaded = Math.max(MediaLibrary.PAGE_SIZE, adapter.photoCount());
            int scope = switch (PhotoAccess.scope(requireContext())) {
                case FULL -> R.string.access_full;
                case SELECTED -> R.string.access_partial;
                case NONE -> R.string.access_none;
            };
            if (DemoMedia.FILTER.equals(nextFilter)) {
                status.setText(getString(R.string.selection_hint, getString(R.string.demo_scope, adapter.photoCount())));
            } else status.setText(getString(R.string.selection_hint, getString(scope)));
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
        boolean filtered = date != null || !query.trim().isEmpty() || (!filter.isEmpty() && !DemoMedia.FILTER.equals(filter));
        ((TextView) root.findViewById(R.id.library_empty_title)).setText(filtered ? R.string.filter_empty : R.string.library_empty);
        ((TextView) root.findViewById(R.id.library_empty_note)).setText(filtered ? R.string.filter_clear_note : R.string.demo_detail);
        emptyPanel.setVisibility(View.VISIBLE);
        emptyAction.setEnabled(true);
        emptyAction.setText(filtered ? R.string.filter_clear : R.string.demo_load);
        emptyAction.setOnClickListener(v -> {
            if (filtered) clearFilters();
            else loadDemo();
        });
    }

    private void loadDemo() {
        emptyAction.setEnabled(false);
        emptyAction.setText(R.string.demo_loading);
        task(() -> stores.demo.load(LocalDate.now()), count -> {
            filter = DemoMedia.FILTER;
            date = null;
            changeFilter();
        }, issue -> {
            emptyAction.setEnabled(true);
            emptyAction.setText(R.string.demo_load);
            error(issue);
        });
    }

    private void clearFilters() {
        filter = "";
        date = null;
        search.setQuery("", false);
        query = "";
        changeFilter();
    }

    private void pickDate() {
        if (date != null) {
            date = null;
            changeFilter();
            return;
        }
        calendar.launch(new Intent(requireContext(), CalendarActivity.class).putExtra("pick", true)
                .putExtra("filter", filter).putExtra("query", query));
    }

    private void albums() {
        var prefs = requireContext().getSharedPreferences("smart_albums", android.content.Context.MODE_PRIVATE);
        String[] names = prefs.getAll().keySet().stream().sorted().toArray(String[]::new);
        var menu = new AlertDialog.Builder(requireContext()).setTitle(R.string.smart_albums)
                .setNeutralButton("保存当前筛选", (d, i) -> saveAlbum(prefs)).setNegativeButton("关闭", null);
        if (names.length == 0) {
            menu.setMessage("先在影像库搜索或筛选，再保存条件。每次打开相册都会重新查找匹配的照片。");
        } else {
            menu.setItems(names, (d, i) -> {
                try {
                    SmartAlbum rule = SmartAlbum.read(prefs, names[i]);
                    filter = rule.filter();
                    date = rule.date();
                    query = rule.query();
                    search.setQuery(query, false);
                    search.clearFocus();
                    changeFilter();
                } catch (IllegalArgumentException issue) { error(issue); }
            });
            menu.setPositiveButton("管理", (d, i) -> new AlertDialog.Builder(requireContext()).setTitle("移除智能相册")
                    .setItems(names, (dialog, index) -> new AlertDialog.Builder(requireContext())
                            .setTitle("移除「" + names[index] + "」？").setMessage("只移除筛选条件，所有照片都会保留。")
                            .setNegativeButton("取消", null).setPositiveButton("移除", (confirm, which) ->
                                    prefs.edit().remove(names[index]).apply()).show()).show());
        }
        menu.show();
    }

    private void saveAlbum(android.content.SharedPreferences prefs) {
        SmartAlbum album = new SmartAlbum(filter, date, query.trim());
        EditText input = new EditText(requireContext());
        input.setSingleLine();
        input.setHint("相册名称");
        input.setText(album.query());
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle("保存为智能相册")
                .setMessage("只保存当前搜索词、分类和日期，不会复制照片。").setView(input)
                .setPositiveButton("保存", null).setNegativeButton("取消", null).create();
        dialog.setOnShowListener(d -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                album.save(prefs, input.getText().toString());
                dialog.dismiss();
                Toast.makeText(requireContext(), "智能相册已保存", Toast.LENGTH_SHORT).show();
            } catch (IllegalArgumentException issue) { input.setError(issue.getMessage()); }
        }));
        dialog.show();
    }

    private void changeFilter() {
        search.removeCallbacks(searchLater);
        loaded = MediaLibrary.PAGE_SIZE;
        scrollState = null;
        updateFilters();
        grid.scrollToPosition(0);
        reload(false);
    }

    private void updateFilters() {
        for (int i = 0; i < tabs.length; i++) requireView().findViewById(tabs[i]).setSelected(filters[i].equals(filter));
        filterButton.setSelected(date != null);
        filterButton.setText(date == null ? getString(R.string.library_date) : date + " ×");
        View album = requireView().findViewById(R.id.album_filter);
        boolean activeAlbum = filter.startsWith("album:") || "screenshots".equals(filter);
        album.setSelected(activeAlbum);
        Button chip = (Button) album;
        chip.setMaxWidth(Math.round(160 * getResources().getDisplayMetrics().density));
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setText("screenshots".equals(filter) ? "截图 ×"
                : filter.startsWith("album:in:") ? "含 " + selectedAlbumNames().size() + " 个来源 ×"
                : filter.startsWith("album:out:") ? "排除 " + selectedAlbumNames().size() + " 个来源 ×"
                : filter.startsWith("album:not:") ? "排除 " + filter.substring("album:not:".length()) + " ×"
                : filter.startsWith("album:") ? filter.substring("album:".length()) + " ×" : "按相簿");
    }

    private long[] ids() { return selected.stream().mapToLong(Long::longValue).toArray(); }

    private void openPhoto(Photo photo) {
        if (search.hasFocus()) search.clearFocus();
        openedId = photo.id();
        Intent intent = new Intent(requireContext(), GalleryActivity.class).putExtra("photo", openedId)
                .putExtra("query", query).putExtra("filter", filter);
        if (date != null) intent.putExtra("date", date.toString());
        viewer.launch(intent);
    }

    private void toggle(Photo photo) {
        if (search.hasFocus()) search.clearFocus();
        if (loading) return;
        if (!selected.remove(Long.valueOf(photo.id()))) selected.add(photo.id());
        updateSelection();
    }

    private void clearSelection() {
        selected.clear();
        updateSelection();
    }

    private void updateSelection() {
        boolean active = !selected.isEmpty();
        exitSelection.setEnabled(active);
        View root = requireView();
        root.findViewById(R.id.library_header).setVisibility(active ? View.GONE : View.VISIBLE);
        root.findViewById(R.id.library_selection).setVisibility(active ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.selection_actions).setVisibility(active ? View.VISIBLE : View.GONE);
        root.findViewById(R.id.selection_compare).setVisibility(selected.size() == 2 ? View.VISIBLE : View.GONE);
        status.setVisibility(active ? View.GONE : View.VISIBLE);
        ((TextView) root.findViewById(R.id.selection_count)).setText(getString(R.string.selection_count, selected.size()));
        ((Button) root.findViewById(R.id.selection_star)).setText(active && adapter.allStarred()
                ? R.string.selection_unstar : R.string.library_favorites);
        adapter.selectionChanged();
    }

    private void tools() {
        ChoiceSheet.show(requireContext(), "整理影像",
                new String[]{"导入照片", "扫描相册", "按相簿浏览", "滑动回顾", "相似建议", "待清理", "重选相册访问范围"}, -1, which -> {
                    if (which == 0) {
                        picker.launch(new PickVisualMediaRequest.Builder()
                                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build());
                    } else if (which == 1) {
                        forceScan = true;
                        stores.preferences.edit().putBoolean("scan_enabled", true).apply();
                        if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.NONE) permissions.launch(PhotoAccess.permissions());
                        else reload(true);
                    } else if (which == 2) {
                        chooseAlbum();
                    } else if (which == 6) {
                        forceScan = true;
                        stores.preferences.edit().putBoolean("scan_enabled", true).apply();
                        if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.FULL) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", requireContext().getPackageName(), null)));
                        } else permissions.launch(PhotoAccess.permissions());
                    } else {
                        int mode = which - 3;
                        Intent intent = mode == 0 ? RecallActivity.open(requireContext(), "filtered")
                                : MediaActivity.open(requireContext(), mode == 1 ? "similar" : "trash");
                        if (mode == 0) {
                            intent.putExtra("filter", filter).putExtra("query", query);
                            if (date != null) intent.putExtra("date", date.toString());
                        }
                        startActivity(intent);
                    }
                });
    }

    private void chooseAlbum() {
        task(() -> stores.media.albumSummary(), albums -> {
            String[] choices = new String[albums.size() + 1];
            choices[0] = "截图 / 截屏";
            for (int i = 0; i < albums.size(); i++) {
                MediaLibrary.Album album = albums.get(i);
                choices[i + 1] = album.name() + " · " + album.count() + " 张 · "
                        + android.text.format.Formatter.formatFileSize(requireContext(), album.bytes());
            }
            boolean[] checked = new boolean[choices.length];
            for (String name : selectedAlbumNames()) {
                if ("@screenshots".equals(name)) checked[0] = true;
                else for (int i = 0; i < albums.size(); i++) if (albums.get(i).name().equals(name)) checked[i + 1] = true;
            }
            new AlertDialog.Builder(requireContext()).setTitle("选择相簿来源")
                    .setMessage("从系统媒体库按相簿名称筛选，例如微信、QQ、截图等。可同时选择多项。")
                    .setMultiChoiceItems(choices, checked, (dialog, which, selected) -> checked[which] = selected)
                    .setPositiveButton("只看所选", (dialog, which) -> applyAlbumFilter(checked, albums, false))
                    .setNeutralButton("排除所选", (dialog, which) -> applyAlbumFilter(checked, albums, true))
                    .setNegativeButton("全部相簿", (dialog, which) -> {
                        if (filter.startsWith("album:") || "screenshots".equals(filter)) filter = "";
                        changeFilter();
                    }).show();
        }, this::error);
    }

    private void applyAlbumFilter(boolean[] checked, List<MediaLibrary.Album> albums, boolean exclude) {
        JSONArray selected = new JSONArray();
        if (checked.length > 0 && checked[0]) selected.put("@screenshots");
        for (int i = 0; i < albums.size(); i++) if (checked[i + 1]) selected.put(albums.get(i).name());
        if (selected.length() == 0) {
            Toast.makeText(requireContext(), "先选择至少一个相簿或来源", Toast.LENGTH_SHORT).show();
            return;
        }
        filter = "album:" + (exclude ? "out:" : "in:") + selected;
        changeFilter();
    }

    private java.util.Set<String> selectedAlbumNames() {
        java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
        if ("screenshots".equals(filter)) names.add("@screenshots");
        else if (filter.startsWith("album:in:") || filter.startsWith("album:out:")) {
            String payload = filter.substring(filter.startsWith("album:out:") ? "album:out:".length() : "album:in:".length());
            try {
                JSONArray saved = new JSONArray(payload);
                for (int i = 0; i < saved.length(); i++) names.add(saved.optString(i));
            } catch (org.json.JSONException ignored) { }
        } else if (filter.startsWith("album:not:")) names.add(filter.substring("album:not:".length()));
        else if (filter.startsWith("album:")) names.add(filter.substring("album:".length()));
        return names;
    }

    private void queueSelected() {
        long[] chosen = ids();
        if (chosen.length == 0) return;
        if (chosen.length > 100) {
            Toast.makeText(requireContext(), "一次最多处理 100 张，请分批选择", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(requireContext()).setTitle("将选中照片加入待清理？")
                .setMessage(chosen.length + " 张系统相册照片将先进入待清理列表，接下来仍需 Android 系统确认回收。")
                .setNegativeButton("取消", null).setPositiveButton("继续", (dialog, which) ->
                        task(() -> {
                            List<Photo> photos = stores.media.selection(chosen);
                            if (photos.stream().anyMatch(photo -> !"MEDIASTORE".equals(photo.kind())))
                                throw new IllegalArgumentException("批量回收只支持系统相册照片，请取消选择样片或应用内照片");
                            stores.media.stageReviewed(chosen);
                            return chosen;
                        }, ids -> {
                            clearSelection();
                            startActivity(MediaActivity.open(requireContext(), "trash").putExtra("review_ids", ids));
                        }, this::error)).show();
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

    private void error(Exception error) {
        status.setVisibility(View.VISIBLE);
        status.setText(ToolActivity.errorMessage(error));
    }
}
