package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.memoframe.app.R;
import com.memoframe.app.story.StoryExport;
import com.memoframe.app.story.StoryStore;
import com.memoframe.app.story.StoryTemplate;
import com.memoframe.app.story.PortfolioStore;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/** 合并草稿与导出记录，按标签和分类筛选，再按选定布局渲染。 */
public final class ArchiveActivity extends ToolActivity {
    private final int[] tabs = {R.id.archive_all, R.id.archive_drafts, R.id.archive_published};
    private final int[] modes = {R.id.archive_mode_collection, R.id.archive_mode_tile, R.id.archive_mode_masonry};
    private TextView categoryButton;
    private TextView resetFilter;
    private int shownMode = -1;
    private int requestId;
    private Archive archive;
    private View panel;
    private TextView empty;
    private ArchiveAdapter cards;
    private int selected;
    private int mode;
    private long category;
    private GridLayoutManager gridLayout;

    /** 构造打开 ArchiveActivity 的 Intent，供其他页面或系统组件发起跳转。 */
    public static Intent open(Context context) { return new Intent(context, ArchiveActivity.class); }

    private record Archive(List<StoryStore.Draft> drafts, List<StoryStore.Export> exports,
                           List<PortfolioStore.Category> categories, java.util.Map<String,Long> assignments) {}

    private record Card(long id, boolean draft, String title, String badge, String note, Uri cover,
                        StoryStore.Export output, String key, long categoryId, String categoryName) implements Row {}
    private interface Row {}
    private record Section(String title, int count) implements Row {}

    /** 读取已保存的分类与视图，设置作品卡片占用的列数，再为筛选和视图按钮绑定操作。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title(getString(R.string.archive_title));
        selected = state == null ? 0 : state.getInt("selected");
        mode = state == null ? stores.preferences.getInt("portfolio_mode", 0) : state.getInt("mode");
        category = state == null ? stores.preferences.getLong("portfolio_category", 0) : state.getLong("category", 0);
        panel = getLayoutInflater().inflate(R.layout.view_archive, body, false);
        empty = panel.findViewById(R.id.archive_empty);
        cards = new ArchiveAdapter();
        RecyclerView grid = panel.findViewById(R.id.archive_grid);
        int spans = getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2;
        gridLayout = new GridLayoutManager(this, spans);
        grid.setLayoutManager(gridLayout);
        grid.setItemAnimator(null);
        gridLayout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            /** 根据这一行的类型分配宽度，分组标题跨满网格，普通卡片只占一列。 */
            @Override public int getSpanSize(int position) {
                return cards.getItemViewType(position)==1 ? gridLayout.getSpanCount() : 1;
            }
        });
        categoryButton = panel.findViewById(R.id.archive_categories);
        categoryButton.setOnClickListener(v -> chooseCategory());
        resetFilter = panel.findViewById(R.id.archive_reset);
        resetFilter.setOnClickListener(v -> selectCategory(0));
        panel.findViewById(R.id.archive_add_category).setOnClickListener(v -> createCategory());
        mode = Math.max(0, Math.min(mode, modes.length - 1));
        selected = Math.max(0, Math.min(selected, tabs.length - 1));
        for (int i = 0; i < tabs.length; i++) {
            final int tab = i;
            panel.findViewById(tabs[i]).setOnClickListener(view -> {
                if (selected == tab) return;
                selected = tab;
                showArchive();
            });
        }
        for (int i = 0; i < modes.length; i++) {
            final int value = i;
            panel.findViewById(modes[i]).setOnClickListener(view -> {
                if (mode == value) return;
                mode = value;
                stores.preferences.edit().putInt("portfolio_mode", mode).apply();
                showArchive();
            });
        }
        content(panel);
        showArchive();
    }


    /** 把 selected、mode、category 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("selected", selected);
        state.putInt("mode", mode);
        state.putLong("category", category);
        super.onSaveInstanceState(state);
    }

    /** 从作品编辑器返回后重读草稿和导出记录，首次读取时才显示等待提示。 */
    @Override protected void onResume() {
        super.onResume();
        if (archive == null) status.setText("正在读取档案…");
        reload();
    }

    // 先按草稿和导出类型筛选，再套用分类；视图切换只影响结果的排列。
    /** 校验已选分类是否还存在，按作品类型和分类筛出卡片，再同步分组、统计和空状态。 */
    private void showArchive() {
        for (int i = 0; i < tabs.length; i++) panel.findViewById(tabs[i]).setSelected(i == selected);
        if (archive == null) return;
        for (int i = 0; i < modes.length; i++) panel.findViewById(modes[i]).setSelected(i == mode);
        if (category > 0 && archive.categories().stream().noneMatch(item -> item.id() == category)) {
            category = 0;
            stores.preferences.edit().putLong("portfolio_category", 0).apply();
        }
        categoryButton.setText(category == 0 ? "全部分类" : categoryName(category));
        categoryButton.setContentDescription("筛选分类，当前"+categoryButton.getText());
        categoryButton.setSelected(category != 0);
        List<Card> result = new ArrayList<>();
        if (selected != 2) {
            for (var draft : archive.drafts()) {
                Uri cover = draft.cover() == null ? null : draft.cover().uri(getFilesDir());
                String key = "draft:" + draft.id();
                long categoryId = archive.assignments().getOrDefault(key, 0L);
                String categoryName = categoryName(categoryId);
                result.add(new Card(draft.id(), true, draft.title(), "草稿 · " + StoryTemplate.valueOf(draft.template()).title + " · " + categoryName,
                        day(draft.updated()), cover, null, key, categoryId, categoryName));
            }
        }
        if (selected != 1) {
            for (var export : archive.exports()) {
                String key = "export:" + export.uri();
                long categoryId = archive.assignments().getOrDefault(key, 0L);
                String categoryName = categoryName(categoryId);
                result.add(new Card(export.id(), false, export.title(),
                        "作品 · " + ("image/png".equals(export.mime()) ? "PNG" : "JPEG") + " · " + categoryName, day(export.created()),
                        export.uri(), export, key, categoryId, categoryName));
            }
        }
        long selectedCategory = category == -1 ? 0 : category;
        result.removeIf(card -> category != 0 && card.categoryId() != selectedCategory);
        List<Row> rows = new ArrayList<>();
        if (mode == 0) {
            java.util.Map<Long,List<Card>> groups = new java.util.LinkedHashMap<>();
            result.stream().sorted(java.util.Comparator.comparing(Card::categoryName).thenComparing(Card::title,
                    String.CASE_INSENSITIVE_ORDER)).forEach(card -> groups.computeIfAbsent(card.categoryId(), ignored -> new ArrayList<>()).add(card));
            for (var entry : groups.entrySet()) {
                String heading = entry.getKey() == 0 ? "未分类" : categoryName(entry.getKey());
                rows.add(new Section(heading, entry.getValue().size()));
                rows.addAll(entry.getValue());
            }
        } else rows.addAll(result);
        RecyclerView grid = panel.findViewById(R.id.archive_grid);
        boolean layoutChanged = mode != shownMode;
        if (layoutChanged) {
            // Sections and masonry use different spans. Rebind even when the underlying cards match.
            if(grid.getAdapter()!=null) grid.setAdapter(null);
            if (mode == 2) grid.setLayoutManager(new StaggeredGridLayoutManager(
                    gridLayout.getSpanCount(),StaggeredGridLayoutManager.VERTICAL));
            else grid.setLayoutManager(gridLayout);
            cards.setMasonry(mode == 2);
            shownMode = mode;
        }
        cards.submitList(rows);
        if (layoutChanged) grid.setAdapter(cards);
        boolean filtered = category != 0 && result.isEmpty();
        empty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(filtered ? "「"+categoryName(category)+"」中暂无"+new String[]{"作品","草稿","已导出作品"}[selected]
                : getString(switch (selected) {
                    case 1 -> R.string.archive_no_drafts;
                    case 2 -> R.string.archive_no_exports;
                    default -> R.string.archive_empty;
                }));
        resetFilter.setVisibility(filtered ? View.VISIBLE : View.GONE);
        status.setText(getString(R.string.archive_counts,archive.drafts().size(),archive.exports().size())
                + (result.isEmpty() ? "" : "  ·  长按归类"));
        clearActions();
        action(getString(R.string.archive_new_story), () -> startActivity(StoryActivity.create(this,0)));
        if (archive.categories().stream().anyMatch(c -> !c.builtIn())) action("管理分类",this::manageCategories);
    }

    /** 根据分类标识取得显示名称。 */
    private String categoryName(long id) {
        if (id == 0 || archive == null) return "未分类";
        return archive.categories().stream().filter(item -> item.id() == id).map(PortfolioStore.Category::name)
                .findFirst().orElse("未分类");
    }

    /** 保存选定分类并重新筛选已装载的草稿和成品。 */
    private void selectCategory(long id) {
        if (category == id) return;
        category = id;
        stores.preferences.edit().putLong("portfolio_category",id).apply();
        showArchive();
    }

    /** 列出全部、未分类和用户分类，选好后更新当前分类。 */
    private void chooseCategory() {
        if (archive == null) return;
        var options = archive.categories();
        String[] labels = new String[options.size()+2];
        labels[0] = "全部分类";
        labels[1] = "未分类";
        int checked = category == -1 ? 1 : 0;
        for (int i=0; i<options.size(); i++) {
            var option = options.get(i);
            labels[i+2] = option.name();
            if (option.id()==category) checked = i+2;
        }
        ChoiceSheet.show(this,"筛选作品分类",labels,checked,at ->
                selectCategory(at == 0 ? 0 : at == 1 ? -1 : options.get(at-2).id()));
    }

    /** 列出允许修改的自建分类，删除时交给分类仓库维护已有作品归属。 */
    private void manageCategories() {
        var custom = archive.categories().stream().filter(c -> !c.builtIn()).collect(java.util.stream.Collectors.toList());
        ChoiceSheet.show(this,"删除自建分类",custom.stream().map(PortfolioStore.Category::name).toArray(String[]::new),-1,at -> {
            var entry = custom.get(at);
            new AlertDialog.Builder(this).setTitle("删除“"+entry.name()+"”分类？")
                    .setMessage("已归类的作品会回到未分类，原作品不会删除。")
                    .setNegativeButton("取消",null)
                    .setPositiveButton("删除",(d,w)->run(()->stores.portfolio.delete(entry.id()),ignored -> reload()))
                    .show();
        });
    }

    /** 读取分类名后交给分类仓库，返回作品列表时让刚创建的分类可供选择。 */
    private void createCategory() {
        EditText input = new EditText(this);
        input.setSingleLine(true);
        input.setHint("例如：人文、街拍、家庭");
        new AlertDialog.Builder(this).setTitle("新建作品分类").setView(input)
                .setNegativeButton("取消", null).setPositiveButton("创建", (dialog, which) -> run(() -> {
                    stores.portfolio.create(input.getText().toString());
                    return true;
                }, ignored -> reload())).show();
    }

    /** 读取作品、分类和归属，核对请求序号后再显示，防止旧查询覆盖新选择。 */
    private void reload() {
        int ticket = ++requestId;
        run(() -> new Archive(stores.stories.drafts(), stores.stories.exports(), stores.portfolio.categories(),
                stores.portfolio.assignments()), result -> { if (ticket == requestId) { archive = result; showArchive(); } });
    }


    /** 把用户所选分类写回对应草稿或导出记录，完成后重载列表。 */
    private void assign(Card card) {
        List<PortfolioStore.Category> values = archive.categories();
        String[] labels = new String[values.size() + 1];
        labels[0] = "未分类";
        for (int i = 0; i < values.size(); i++) labels[i + 1] = values.get(i).name();
        String title = card.categoryId() == 0 ? "未分类" : card.categoryName();
        int current = card.categoryId() == 0 ? 0 : 1 + java.util.stream.IntStream.range(0, values.size())
                .filter(index -> values.get(index).id() == card.categoryId()).findFirst().orElse(0);
        ChoiceSheet.show(this, "移动到分类 · 当前 " + title, labels, current, at -> run(() -> {
            stores.portfolio.assign(card.key(), at == 0 ? null : values.get(at - 1).id());
            return true;
        }, ignored -> reload()));
    }

    /** 从已导出记录取得实际文件地址，按选择走预览或系统分享流程。 */
    private void openExport(StoryStore.Export export) {
        run(() -> {
            try (var input = getContentResolver().openInputStream(export.uri())) { return input != null; }
            catch (IOException | SecurityException removed) { return false; }
        }, exists -> {
            if (!exists) {
                status.setText("此作品已移出系统相册。可以从原草稿再次导出。");
                if (export.story() > 0) new AlertDialog.Builder(this).setTitle("重新打开原草稿？")
                        .setPositiveButton("打开草稿", (dialog, which) -> startActivity(StoryActivity.edit(this, export.story())))
                        .setNegativeButton("取消", null).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle(export.title()).setItems(
                    new String[]{"查看作品", "分享作品"}, (dialog, which) -> {
                        if (which == 1) StoryExport.share(this, export.uri(), export.mime());
                        else {
                            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(export.uri(), export.mime())
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try { startActivity(view); }
                            catch (android.content.ActivityNotFoundException noViewer) { status.setText("未找到可查看该图片的应用"); }
                        }
                    }).show();
        });
    }

    /** 按本地时区计算照片日期。 */
    private static String day(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }

    private final class ArchiveAdapter extends ListAdapter<Row, RecyclerView.ViewHolder> {
        private boolean masonry;
        /** 保存列表行的控件和操作入口，数据变化时复用这行的视图。 */
        ArchiveAdapter() {
            super(new DiffUtil.ItemCallback<>() {
                /** 比较新旧位置的稳定标识，用来判断是否仍然是同一项。 */
                @Override public boolean areItemsTheSame(Row a, Row b) {
                    if (a instanceof Card left && b instanceof Card right) return left.key().equals(right.key());
                    return a instanceof Section left && b instanceof Section right && left.title().equals(right.title());
                }
                /** 比较同一条记录前后的可见内容，决定是否需要重新绑定。 */
                @Override public boolean areContentsTheSame(Row a, Row b) { return java.util.Objects.equals(a, b); }
            });
        }

        /** 根据当前显示模式设置瀑布流或普通网格，保持已选分类与作品类型。 */
        void setMasonry(boolean enabled) { masonry = enabled; }

        /** 按当前位置区分不同类型的行，决定应创建哪一种布局。 */
        @Override public int getItemViewType(int position) { return getItem(position) instanceof Section ? 1 : 0; }

        /** 加载 row_archive_section.xml，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == 1) return new SectionHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.row_archive_section, parent, false));
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_archive, parent, false));
        }

        /** 取当前位置的列表记录重新填充复用的卡片，为本次内容绑定点击回调。短按与长按分别绑定，查看内容和管理操作共用同一张卡片。 */
        @Override public void onBindViewHolder(RecyclerView.ViewHolder row, int position) {
            Row item = getItem(position);
            if (item instanceof Section section) {
                ((SectionHolder) row).title.setText(section.title() + "  ·  " + section.count());
                return;
            }
            Holder holder = (Holder) row;
            Card card = (Card) item;
            holder.badge.setText(card.badge());
            holder.title.setText(card.title());
            holder.note.setText(card.note());
            ViewGroup.LayoutParams coverLayout = holder.cover.getLayoutParams();
            coverLayout.height = dp(masonry ? 130 + (position % 3) * 42 : 120);
            holder.cover.setLayoutParams(coverLayout);
            Glide.with(holder.cover).load(card.cover()).centerCrop().placeholder(R.color.surface_variant)
                    .error(R.color.surface_variant).diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true)
                    .into(holder.cover);
            holder.itemView.setOnClickListener(view -> {
                if (card.draft()) startActivity(StoryActivity.edit(ArchiveActivity.this, card.id()));
                else openExport(card.output());
            });
            holder.itemView.setOnLongClickListener(view -> { assign(card); return true; });
        }

        /** 解除 holder.cover 的旧图请求，让这行可以绑定下一项。 */
        @Override public void onViewRecycled(RecyclerView.ViewHolder row) {
            if (row instanceof Holder holder) PhotoGrid.clear(holder.cover);
        }
    }

    private static final class SectionHolder extends RecyclerView.ViewHolder {
        final TextView title;
        /** 缓存 SectionHolder 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        SectionHolder(View view) { super(view); title = view.findViewById(R.id.archive_section_title); }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView title, note, badge;

        /** 缓存 Holder 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        Holder(View view) {
            super(view);
            cover = view.findViewById(R.id.archive_cover);
            title = view.findViewById(R.id.archive_name);
            note = view.findViewById(R.id.archive_note);
            badge = view.findViewById(R.id.archive_badge);
        }
    }
}
