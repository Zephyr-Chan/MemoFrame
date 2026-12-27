package com.memoframe.app.ui;

import android.content.Intent;
import android.app.Activity;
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
import org.json.JSONArray;

/** 管理图库授权、扫描与筛选，分批加载照片并处理多选。 */
public final class LibraryFragment extends Fragment {
    private final ActivityResultLauncher<String[]> permissions =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> reload(true));
    private final ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(50), uris -> {
                if (!uris.isEmpty()) ScreenTasks.run(this, () -> this.stores.media.importPicked(uris), count -> {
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
                if (result.getResultCode() != Activity.RESULT_OK || answer == null) return;
                long id = answer.getLongExtra("photo", -1);
                if (id == openedId || id < 0) return;
                focusAfterReturn = id;
                loaded = Math.max(loaded, answer.getIntExtra("index", 0) + MediaLibrary.PAGE_SIZE);
                if (isResumed() && getView() != null) reload(false);
            });
    private final ActivityResultLauncher<Intent> calendar = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(), result -> {
                if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) return;
                String value = result.getData().getStringExtra("date");
                if (value == null) return;
                try { date = LocalDate.parse(value); }
                catch (java.time.DateTimeException invalid) { return; }
                if (getView() != null) changeFilter();
            });
    private Stores stores;
    private LibraryGrid adapter;
    private RecyclerView grid;
    private SearchView search;
    private final List<Long> selected = new ArrayList<>();
    private final OnBackPressedCallback exitSelection = new OnBackPressedCallback(false) {
        /** 先处理当前页面的选择或子层级，再决定是否交给系统返回。 */
        @Override public void handleOnBackPressed() { clearSelection(); }
    };
    private final Runnable searchLater = this::changeFilter;
    private String query = "";
    private final int[] tabs = {R.id.library_all, R.id.library_starred, R.id.library_pending, R.id.library_samples};
    private final String[] filters = {"", "favorites", "unreviewed", DemoMedia.FILTER};
    private TextView status;
    private Button filterButton, emptyAction;
    private View emptyPanel;
    private CancellationSignal signal;
    private String filter = "";
    private LocalDate date;
    private boolean loading, more, deferredReload;
    private boolean forceScan;
    private Parcelable scrollState;
    private int generation;

    /** 把 fragment_library.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public LibraryFragment() { super(R.layout.fragment_library); }

    /** 使用演示数据构造当前入口，便于游客在没有真实相册时浏览。 */
    public static LibraryFragment demo() {
        LibraryFragment page = new LibraryFragment();
        Bundle arguments = new Bundle();
        arguments.putString("filter", DemoMedia.FILTER);
        page.setArguments(arguments);
        return page;
    }

    /** 绑定图库和管理工具，先区分选择模式的返回动作，再把筛选、导入与翻页接到同一份数据上。 */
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
            if (ids != null) { selected.clear(); for (long id : ids) if (!selected.contains(id)) selected.add(id); }
        }
        status = root.findViewById(R.id.status);
        filterButton = root.findViewById(R.id.filter);
        emptyPanel = root.findViewById(R.id.library_empty);
        emptyAction = root.findViewById(R.id.library_demo);
        root.findViewById(R.id.import_photos).setOnClickListener(v -> picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.ImageOnly.INSTANCE).build()));
        search = root.findViewById(R.id.library_search);
        SearchStyle.apply(search);
        search.setQuery(query, false);
        search.clearFocus();
        search.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            /** 用户确认搜索时处理当前关键词并返回是否接管了该事件。 */
            @Override public boolean onQueryTextSubmit(String text) {
                search.clearFocus();
                changeFilter();
                return true;
            }
            /** 输入变化时按当前关键词更新查询条件。 */
            @Override public boolean onQueryTextChange(String text) {
                query = text;
                search.removeCallbacks(searchLater);
                search.postDelayed(searchLater, 220);
                return true;
            }
        });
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
            ScreenTasks.run(this, () -> stores.media.selection(chosen), photos -> PhotoShare.choose(requireContext(), photos), this::error);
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
            ScreenTasks.run(this, () -> { stores.media.favoriteAll(ids, star); return star; }, ignored -> {
                v.setEnabled(true);
                clearSelection();
                reload(false);
            }, issue -> { v.setEnabled(true); error(issue); });
        });
        updateSelection();
        updateFilters();
        grid.setItemAnimator(null);
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            /** 观察列表滚动位置，判断当前可见项目以及是否需要继续加载。 */
            @Override public void onScrolled(RecyclerView list, int dx, int dy) {
                var manager = (GridLayoutManager) list.getLayoutManager();
                if (dy > 0 && more && !loading && manager.findLastVisibleItemPosition() >= adapter.getItemCount() - 9) {
                    load(false, adapter.photoCount());
                }
            }
        });
    }

    /** 失去焦点时，清空不再使用的引用。 */
    @Override public void onPause() {
        if (adapter != null && grid != null && adapter.photoCount() > 0) scrollState = grid.getLayoutManager().onSaveInstanceState();
        super.onPause();
    }

    /** 页面恢复时重新核对照片分组和勾选控件。 */
    @Override public void onResume() {
        super.onResume();
        if (PhotoAccess.scope(requireContext()) != PhotoAccess.Scope.FULL) adapter.replace(List.of());
        reload(true);
    }

    /** 把 filter、query、loaded、opened 等值写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override public void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("filter", filter);
        state.putString("query", query);
        state.putInt("loaded", loaded);
        state.putLong("opened", openedId);
        state.putLongArray("selection", ids());
        if (date != null) state.putString("date", date.toString());
    }

    /** 视图销毁前，取消尚未完成的任务、移除排队的界面回调、解除列表绑定。 */
    @Override public void onDestroyView() {
        if (search != null) search.removeCallbacks(searchLater);
        if (signal != null) signal.cancel();
        signal = null;
        loading = false;
        deferredReload = false;
        exitSelection.setEnabled(false);
        generation++;
        if (grid != null) { grid.clearOnScrollListeners(); grid.setAdapter(null); }
        super.onDestroyView();
    }

    /** 从第一页重新读取当前图库筛选结果，保留刷新时需要恢复的位置。 */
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

    /** 根据本轮筛选和翻页位置发起查询，返回时核对当前请求，再决定替换还是追加图库行。 */
    private void load(boolean refresh, int offset) {
        int request = ++generation;
        String nextFilter = filter;
        LocalDate nextDate = date;
        String nextQuery = query;
        int limit = offset == 0 ? loaded : MediaLibrary.PAGE_SIZE;
        boolean doIndexRefresh = refresh && (forceScan || stores.index.photosDue());
        boolean forceIndexRefresh = refresh && forceScan;
        if (refresh) forceScan = false;
        View root = getView();
        if (root == null) return;
        var pending = new CancellationSignal();
        signal = refresh ? pending : null;
        loading = true;
        if (offset == 0) emptyPanel.setVisibility(View.GONE);

        if (refresh) status.setText("正在检查照片权限和索引…");
        ScreenTasks.run(this, () -> {
            if (refresh) {
                stores.index.photos(pending, count -> root.post(() -> {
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
            if (deferredReload) { reload(false); return; }
            if (!(error instanceof android.os.OperationCanceledException)) error(error);
        });
    }

    /** 结束本轮加载，恢复按钮与翻页状态。 */
    private void finishLoad() {
        loading = false;
        signal = null;

    }

    /** 根据当前筛选条件展示空状态和可用操作。 */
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

    /** 读取演示样片并刷新当前图库，供没有真实相册的课堂环境使用。 */
    private void loadDemo() {
        emptyAction.setEnabled(false);
        emptyAction.setText(R.string.demo_loading);
        ScreenTasks.run(this, () -> stores.demo.load(LocalDate.now()), count -> {
            filter = DemoMedia.FILTER;
            date = null;
            changeFilter();
        }, issue -> {
            emptyAction.setEnabled(true);
            emptyAction.setText(R.string.demo_load);
            error(issue);
        });
    }

    /** 还原筛选的默认选项，再按完整范围重新查询。 */
    private void clearFilters() {
        filter = "";
        date = null;
        search.setQuery("", false);
        query = "";
        changeFilter();
    }

    /** 打开日期控件，读取用户确认的年月日。 */
    private void pickDate() {
        if (date != null) {
            ChoiceSheet.show(requireContext(), "日期筛选", new String[]{"更改日期", "清除日期"}, 0, choice -> {
                if (choice == 1) { date = null; changeFilter(); }
                else openCalendar();
            });
        } else openCalendar();
    }

    /**
     * 将当前时间范围交给日历页，使日历从用户正在浏览的时间开始。
     * 通过 Intent 的 pick、filter、query、selected_date 传递这次操作所需参数。
     */
    private void openCalendar() {
        Intent intent = new Intent(requireContext(), CalendarActivity.class).putExtra("pick", true)
                .putExtra("filter", filter).putExtra("query", query);
        if (date != null) intent.putExtra("selected_date", date.toString());
        calendar.launch(intent);
    }

    /** 从图库可见范围取得相册摘要，在选择面板恢复上一次的勾选条件。 */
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

    /** 持久化当前选中的相册范围。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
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

    /** 修改筛选条件并从起点刷新。 */
    private void changeFilter() {
        if (getView() == null || grid == null || adapter == null) return;
        search.removeCallbacks(searchLater);
        loaded = MediaLibrary.PAGE_SIZE;
        scrollState = null;
        updateFilters();
        grid.scrollToPosition(0);
        reload(false);
    }

    /** 用当前相册和日期范围生成可点击的筛选标签，选项变化后同步重置条件。 */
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

    /** 从勾选集合提取标识数组，供批量操作使用。 */
    private long[] ids() { return selected.stream().mapToLong(Long::longValue).toArray(); }

    /**
     * 从列表进入指定照片并传递当前浏览位置。
     * 通过 Intent 的 photo、query、filter、date 传递这次操作所需参数。
     */
    private void openPhoto(Photo photo) {
        if (search.hasFocus()) search.clearFocus();
        openedId = photo.id();
        Intent intent = new Intent(requireContext(), GalleryActivity.class).putExtra("photo", openedId)
                .putExtra("query", query).putExtra("filter", filter);
        if (date != null) intent.putExtra("date", date.toString());
        viewer.launch(intent);
    }

    /** 切换当前项目的选中状态，随后同步依赖该状态的按钮。 */
    private void toggle(Photo photo) {
        if (search.hasFocus()) search.clearFocus();
        if (loading) return;
        if (!selected.remove(Long.valueOf(photo.id()))) selected.add(photo.id());
        updateSelection();
    }

    /** 清空已选照片并同步退出多选模式，重置底部操作栏。 */
    private void clearSelection() {
        selected.clear();
        updateSelection();
    }

    /** 对照已选项目数同步标题和可执行操作，空选择时退出批量状态。 */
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

    /** 已有任务时请求取消，空闲时按当前授权启动扫描。 */
    private void scanOrCancel() {
        if (signal != null) {
            signal.cancel();
            return;
        }
        forceScan = true;
        stores.preferences.edit().putBoolean("scan_enabled", true).apply();
        if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.NONE) permissions.launch(PhotoAccess.permissions());
        else reload(true);
    }

    /**
     * 根据当前图库状态生成工具菜单，将相册筛选和媒体整理交给各自入口。
     * 通过 Intent 的 filter、query、date 传递这次操作所需参数。
     */
    private void tools() {
        ChoiceSheet.show(requireContext(), "整理影像",
                new String[]{signal == null ? "扫描相册" : "取消扫描", "滑动回顾", "相似建议", "待清理", "重选相册访问范围", "智能相册"}, -1, which -> {
                    if (which == 0) {
                        scanOrCancel();
                    } else if (which == 5) {
                        albums();
                    } else if (which == 4) {
                        forceScan = true;
                        stores.preferences.edit().putBoolean("scan_enabled", true).apply();
                        if (PhotoAccess.scope(requireContext()) == PhotoAccess.Scope.FULL) {
                            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", requireContext().getPackageName(), null)));
                        } else permissions.launch(PhotoAccess.permissions());
                    } else {
                        int mode = which - 1;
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

    /** 在相册列表标出当前选择，用户确定后按所选相册继续筛选。 */
    private void chooseAlbum() {
        ScreenTasks.run(this, () -> stores.media.albumSummary(), albums -> {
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

    /** 将用户勾选的相册转换为包含或排除集合，重置翻页位置并重新查询。 */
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

    /** 从当前相册筛选规则解析勾选名称，供选择面板恢复状态。 */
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

    /** 把已选照片加入待清理记录，方便一次性复核。 */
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
                        ScreenTasks.run(this, () -> {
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

    /** 根据本次异常恢复界面并给出可操作的失败原因。 */
    private void error(Exception error) {
        status.setVisibility(View.VISIBLE);
        status.setText(ScreenTasks.errorMessage(error));
    }
}
