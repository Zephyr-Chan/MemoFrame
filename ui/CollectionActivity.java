package com.memoframe.app.ui;

import android.content.Context;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import com.bumptech.glide.Glide;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.memory.MemoryCollectionStore;
import com.memoframe.app.memory.MemoryEvent;
import com.memoframe.app.memory.MemoryStore;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Themed memory collections with a month rail and an editorial memory feed. */
public final class CollectionActivity extends ToolActivity {
    private static final String ALL = "全部";
    private long collection;
    private String selectedMonth = ALL;
    private List<MemoryCollectionStore.Item> feed = List.of();
    private LinearLayout monthRail;
    private LinearLayout feedContainer;
    private LinearLayout tiles;
    private boolean addOnOpen;

    public static android.content.Intent open(Context context) { return new android.content.Intent(context, CollectionActivity.class); }

    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        collection = state == null ? getIntent().getLongExtra("collection", 0) : state.getLong("collection", 0);
        addOnOpen = state == null && getIntent().getBooleanExtra("add", false);
        selectedMonth = state == null ? ALL : state.getString("month", ALL);
        findViewById(R.id.back).setOnClickListener(view -> {
            if (collection > 0) { collection = 0; selectedMonth = ALL; showCollections(); }
            else finish();
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (collection > 0) showTimeline(); else showCollections();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLong("collection", collection);
        state.putString("month", selectedMonth);
        super.onSaveInstanceState(state);
    }

    private void showCollections() {
        title("记忆文件夹");
        status.setText("建立自己的主题文件夹，再把记忆事件按时间脉络收进去。 ");
        run(() -> stores.collections.cards(), cards -> {
            ScrollView scroll = new ScrollView(this);
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setPadding(dp(3), dp(4), dp(3), dp(12));
            tiles = column;
            for (int i = 0; i < cards.size(); i += 2) {
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                MemoryCollectionStore.Card first = cards.get(i);
                row.addView(tile(first), new LinearLayout.LayoutParams(0, dp(194), 1));
                if (i + 1 < cards.size()) {
                    View gap = new View(this);
                    row.addView(gap, new LinearLayout.LayoutParams(dp(12), 1));
                    row.addView(tile(cards.get(i + 1)), new LinearLayout.LayoutParams(0, dp(194), 1));
                }
                LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
                rowParams.bottomMargin = dp(12);
                column.addView(row, rowParams);
            }
            if (cards.isEmpty()) {
                TextView empty = text("创建自己的记忆文件夹\n从相册挑照片，按时间保存故事。", 17, R.color.muted);
                empty.setGravity(Gravity.CENTER);
                column.addView(empty, new LinearLayout.LayoutParams(-1, dp(210)));
            }
            scroll.addView(column);
            content(scroll);
            status.setText(cards.isEmpty() ? "文件夹名称和主题由你决定。" : cards.size() + " 个文件夹 · 点开查看月份脉络");
            actions.removeAllViews();
            action("新建记忆文件夹", this::createCollection);
        });
    }

    private View tile(MemoryCollectionStore.Card card) {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(9), dp(9), dp(9), dp(8));
        panel.setBackgroundResource(R.drawable.row_background);
        ImageView cover = new ImageView(this);
        cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
        cover.setBackgroundResource(R.drawable.shape_photo);
        cover.setClipToOutline(true);
        panel.addView(cover, new LinearLayout.LayoutParams(-1, dp(106)));
        if (card.cover() != null) Glide.with(this).load(card.cover().uri(getFilesDir())).centerCrop()
                .placeholder(R.color.surface_variant).error(R.color.surface_variant).into(cover);
        TextView title = text(card.title(), 16, R.color.ink);
        title.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = dp(6);
        panel.addView(title, titleParams);
        TextView meta = text(card.category() + "  ·  " + card.eventCount() + " 条记忆", 12, R.color.muted);
        panel.addView(meta, new LinearLayout.LayoutParams(-1, -2));
        panel.setContentDescription(card.title() + "，" + card.category() + "，" + card.eventCount() + " 条记忆");
        panel.setOnClickListener(view -> { collection = card.id(); selectedMonth = ALL; showTimeline(); });
        return panel;
    }

    private void createCollection() {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), 0, dp(20), 0);
        EditText title = field("记忆文件夹名称");
        EditText category = field("主题备注，可留空");
        form.addView(title);
        form.addView(category);
        new AlertDialog.Builder(this).setTitle("新建记忆文件夹").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("创建", (dialog, which) -> run(() ->
                        stores.collections.create(title.getText().toString(), category.getText().toString().isBlank()
                                ? title.getText().toString() : category.getText().toString(), ""), created -> showCollections()))
                .show();
    }

    private void showTimeline() {
        long selected = collection;
        run(() -> new ProjectFeed(stores.collections.get(selected), stores.collections.timeline(selected),
                stores.memories.cards("")), result -> {
            title(result.project().title());
            var details = new java.util.HashMap<Long, MemoryStore.Card>();
            for (MemoryStore.Card card : result.details()) details.put(card.event().id(), card);
            PhotoTimeline<MemoryCollectionStore.Item> timeline = new PhotoTimeline<>(this, item ->
                    startActivity(MemoryActivity.open(this, "detail", item.event().id())));
            var entries = new ArrayList<PhotoTimeline.Entry<MemoryCollectionStore.Item>>();
            for (MemoryCollectionStore.Item item : result.items()) {
                MemoryEvent event = item.event();
                MemoryStore.Card more = details.get(event.id());
                String tags = event.tags() == null || event.tags().isBlank() ? "" : "  ·  " + event.tags();
                entries.add(new PhotoTimeline.Entry<>(YearMonth.from(event.date()), event.title(),
                        event.date() + "  ·  " + item.photoCount() + " 张" + tags,
                        more == null ? "" : more.place(), PhotoTimeline.previews(item.cover(),
                        more == null ? List.of() : more.previews()), item));
            }
            timeline.replace(entries);
            if (entries.isEmpty()) {
                TextView empty = text("这里还没有照片\n点下方按钮，从相册选一组照片", 16, R.color.muted);
                empty.setGravity(Gravity.CENTER);
                content(empty);
            } else content(timeline);
            status.setText(result.items().size() + " 条记忆  ·  按月份排列");
            actions.removeAllViews();
            action("添加精选照片并写一条记忆", this::addMemory);
            action("项目管理", () -> projectMenu(result.project()));
            if (addOnOpen) { addOnOpen = false; addMemory(); }
        });
    }

    private record ProjectFeed(MemoryCollectionStore.Card project, List<MemoryCollectionStore.Item> items,
                               List<MemoryStore.Card> details) {}

    private void addMemory() {
        long owner = collection;
        run(() -> stores.memories.selectable(), photos -> {
            if (photos.isEmpty()) { status.setText("先在影像库授权、扫描或导入照片。"); return; }
            EventDialogs.photos(this, "为「" + stores.collections.get(owner).title() + "」选精选照片", photos, 1,
                    Math.min(9, photos.size()), selected -> {
                        String suggested = selected.get(0).date().toString() + " 的记忆";
                        EventDialogs.details(this, "创建一条精选记忆",
                                new EventDialogs.Details(suggested, "", ""),
                                "照片会保存应用内副本。原相册照片不会移除。",
                                details -> run(() -> {
                                    long event = stores.memories.create(details.title(), details.description(), details.tags(), selected);
                                    try { stores.collections.addEvent(owner, event); }
                                    catch (RuntimeException error) { stores.memories.delete(event); throw error; }
                                    return event;
                                }, event -> { selectedMonth = ALL; showTimeline(); }));
                    });
        });
    }

    private void projectMenu(MemoryCollectionStore.Card card) {
        new AlertDialog.Builder(this).setTitle(card.title()).setItems(new String[]{"编辑名称与主题", "删除项目"}, (dialog, which) -> {
            if (which == 0) editProject(card);
            if (which == 1) new AlertDialog.Builder(this).setTitle("删除精选项目？")
                    .setMessage("删除项目只会移除项目分组，关联的记忆事件、游记和照片仍留在记忆库。")
                    .setNegativeButton("取消", null).setPositiveButton("删除项目", (confirm, button) -> run(() -> {
                        stores.collections.delete(card.id());
                        return true;
                    }, saved -> { collection = 0; showCollections(); })).show();
        }).show();
    }

    private void editProject(MemoryCollectionStore.Card card) {
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), 0, dp(20), 0);
        EditText title = field("项目名称"); title.setText(card.title());
        EditText category = field("主题分类"); category.setText(card.category());
        form.addView(title); form.addView(category);
        new AlertDialog.Builder(this).setTitle("编辑精选项目").setView(form)
                .setNegativeButton("取消", null).setPositiveButton("保存", (dialog, which) -> run(() -> {
                    stores.collections.rename(card.id(), title.getText().toString(), category.getText().toString());
                    return true;
                }, saved -> showTimeline())).show();
    }

    private EditText field(String hint) {
        EditText field = new EditText(this);
        field.setHint(hint);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        return field;
    }

    private TextView text(String value, int size, int color) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(getColor(color));
        return label;
    }

    private String compactMonth(String value) {
        try { YearMonth month = YearMonth.parse(value); return month.getMonthValue() + "月"; }
        catch (RuntimeException invalid) { return value; }
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String month(long time) {
        return java.time.Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT));
    }
    private static String date(long time) { return java.time.Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString(); }
}
