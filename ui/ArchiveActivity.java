package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.util.TypedValue;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.StaggeredGridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;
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

public final class ArchiveActivity extends ToolActivity {
    private final int[] tabs = {R.id.archive_all, R.id.archive_drafts, R.id.archive_published};
    private Archive archive;
    private View panel;
    private TextView empty;
    private ArchiveAdapter cards;
    private int selected;
    private int mode;
    private long category;
    private GridLayoutManager gridLayout;

    public static Intent open(Context context) { return new Intent(context, ArchiveActivity.class); }

    private record Archive(List<StoryStore.Draft> drafts, List<StoryStore.Export> exports,
                           List<PortfolioStore.Category> categories, java.util.Map<String,Long> assignments) {}

    private record Card(long id, boolean draft, String title, String badge, String note, Uri cover,
                        StoryStore.Export output, String key, long categoryId, String categoryName) implements Row {}
    private interface Row {}
    private record Section(String title, int count) implements Row {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title(getString(R.string.archive_title));
        selected = state == null ? 0 : state.getInt("selected");
        mode = state == null ? storesPreferenceMode() : state.getInt("mode");
        category = state == null ? storesPreferenceCategory() : state.getLong("category", 0);
        panel = getLayoutInflater().inflate(R.layout.view_archive, body, false);
        empty = panel.findViewById(R.id.archive_empty);
        cards = new ArchiveAdapter();
        RecyclerView grid = panel.findViewById(R.id.archive_grid);
        int spans = getResources().getConfiguration().screenWidthDp >= 600 ? 3 : 2;
        gridLayout = new GridLayoutManager(this, spans);
        grid.setLayoutManager(gridLayout);
        grid.setAdapter(cards);
        for (int i = 0; i < tabs.length; i++) {
            final int tab = i;
            panel.findViewById(tabs[i]).setOnClickListener(view -> {
                selected = tab;
                showArchive();
            });
        }
        int[] modes = {R.id.archive_mode_collection, R.id.archive_mode_tile, R.id.archive_mode_masonry};
        for (int i = 0; i < modes.length; i++) {
            final int value = i;
            panel.findViewById(modes[i]).setOnClickListener(view -> {
                mode = value;
                stores.preferences.edit().putInt("portfolio_mode", mode).apply();
                showArchive();
            });
        }
        content(panel);
        showArchive();
    }

    private int storesPreferenceMode() { return stores.preferences.getInt("portfolio_mode", 0); }
    private long storesPreferenceCategory() { return stores.preferences.getLong("portfolio_category", 0); }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("selected", selected);
        state.putInt("mode", mode);
        state.putLong("category", category);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText("正在读取档案…");
        run(() -> new Archive(stores.stories.drafts(), stores.stories.exports(), stores.portfolio.categories(),
                stores.portfolio.assignments()), result -> {
            archive = result;
            status.setText(getString(R.string.archive_counts, result.drafts().size(), result.exports().size()) + " · 长按卡片可归类");
            showArchive();
        });
    }

    private void showArchive() {
        for (int i = 0; i < tabs.length; i++) panel.findViewById(tabs[i]).setSelected(i == selected);
        if (archive == null) return;
        int[] modeIds = {R.id.archive_mode_collection, R.id.archive_mode_tile, R.id.archive_mode_masonry};
        for (int i = 0; i < modeIds.length; i++) panel.findViewById(modeIds[i]).setSelected(i == mode);
        if (category > 0 && archive.categories().stream().noneMatch(item -> item.id() == category)) {
            category = 0;
            stores.preferences.edit().putLong("portfolio_category", 0).apply();
        }
        drawCategories();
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
        cards.setMasonry(mode == 2);
        cards.submitList(rows);
        RecyclerView grid = panel.findViewById(R.id.archive_grid);
        if (mode == 2) grid.setLayoutManager(new StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL));
        else {
            if (grid.getLayoutManager() instanceof StaggeredGridLayoutManager) grid.setLayoutManager(gridLayout);
            gridLayout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
                @Override public int getSpanSize(int position) { return rows.get(position) instanceof Section ? gridLayout.getSpanCount() : 1; }
            });
        }
        empty.setVisibility(result.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText(switch (selected) {
            case 1 -> R.string.archive_no_drafts;
            case 2 -> R.string.archive_no_exports;
            default -> R.string.archive_empty;
        });
        actions.removeAllViews();
        if (archive.drafts().isEmpty() && selected != 2) action(getString(R.string.archive_new_story),
                () -> startActivity(StoryActivity.create(this, 0)));
    }

    private String categoryName(long id) {
        if (id == 0 || archive == null) return "未分类";
        return archive.categories().stream().filter(item -> item.id() == id).map(PortfolioStore.Category::name)
                .findFirst().orElse("未分类");
    }

    private void drawCategories() {
        LinearLayout chips = panel.findViewById(R.id.archive_categories);
        chips.removeAllViews();
        addCategoryChip(chips, "全部分类", 0, false);
        addCategoryChip(chips, "未分类", -1, false);
        for (PortfolioStore.Category item : archive.categories()) {
            TextView chip = addCategoryChip(chips, item.name(), item.id(), false);
            if (!item.builtIn()) chip.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this).setTitle("删除“" + item.name() + "”分类？")
                        .setMessage("已归类的作品会回到未分类，原作品不会删除。")
                        .setNegativeButton("取消", null).setPositiveButton("删除", (dialog, which) -> run(() -> stores.portfolio.delete(item.id()), ignored -> reload()))
                        .show();
                return true;
            });
        }
        TextView add = addCategoryChip(chips, "+ 新分类", Long.MIN_VALUE, true);
        add.setOnClickListener(v -> createCategory());
    }

    private TextView addCategoryChip(LinearLayout parent, String label, long id, boolean add) {
        TextView chip = new TextView(this);
        chip.setText(label);
        chip.setGravity(android.view.Gravity.CENTER);
        chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        chip.setTextColor(getColor((add || (id > 0 ? id == category : (id == 0 ? category == 0 : category == -1)))
                ? R.color.ink : R.color.muted));
        chip.setPadding(dp(14), 0, dp(14), 0);
        chip.setMinHeight(dp(38));
        chip.setBackgroundResource((id > 0 ? id == category : (id == 0 ? category == 0 : category == -1))
                ? R.drawable.action_primary : R.drawable.action_soft);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, 0, dp(7), 0);
        parent.addView(chip, lp);
        if (!add) chip.setOnClickListener(v -> {
            category = id;
            stores.preferences.edit().putLong("portfolio_category", category).apply();
            showArchive();
        });
        return chip;
    }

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

    private void reload() {
        run(() -> new Archive(stores.stories.drafts(), stores.stories.exports(), stores.portfolio.categories(),
                stores.portfolio.assignments()), result -> { archive = result; showArchive(); });
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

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

    private static String day(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }

    private final class ArchiveAdapter extends ListAdapter<Row, RecyclerView.ViewHolder> {
        private boolean masonry;
        ArchiveAdapter() {
            super(new DiffUtil.ItemCallback<>() {
                @Override public boolean areItemsTheSame(Row a, Row b) {
                    if (a instanceof Card left && b instanceof Card right) return left.key().equals(right.key());
                    return a instanceof Section left && b instanceof Section right && left.title().equals(right.title());
                }
                @Override public boolean areContentsTheSame(Row a, Row b) { return a.equals(b); }
            });
        }

        void setMasonry(boolean enabled) { masonry = enabled; }

        @Override public int getItemViewType(int position) { return getItem(position) instanceof Section ? 1 : 0; }

        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            if (viewType == 1) return new SectionHolder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.row_archive_section, parent, false));
            return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_archive, parent, false));
        }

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

        @Override public void onViewRecycled(RecyclerView.ViewHolder row) {
            if (row instanceof Holder holder) Glide.with(holder.cover).clear(holder.cover);
        }
    }

    private static final class SectionHolder extends RecyclerView.ViewHolder {
        final TextView title;
        SectionHolder(View view) { super(view); title = view.findViewById(R.id.archive_section_title); }
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final ImageView cover;
        final TextView title, note, badge;

        Holder(View view) {
            super(view);
            cover = view.findViewById(R.id.archive_cover);
            title = view.findViewById(R.id.archive_name);
            note = view.findViewById(R.id.archive_note);
            badge = view.findViewById(R.id.archive_badge);
        }
    }
}
