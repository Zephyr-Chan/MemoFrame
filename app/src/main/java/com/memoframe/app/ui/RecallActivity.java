package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import android.transition.AutoTransition;
import android.transition.TransitionManager;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.revisit.MemoryWidget;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.ReviewLibrary.Category;
import java.time.LocalDate;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** 浏览回忆中的照片，并按当前照片打开相邻日期。 */
public final class RecallActivity extends AppCompatActivity {
    private final List<Photo> original = new ArrayList<>();
    private final List<Photo> pages = new ArrayList<>();
    private final List<Long> removed = new ArrayList<>();
    private final Set<Long> favorites = new HashSet<>();
    private final Set<Long> viewed = new HashSet<>();
    private Stores stores;
    private ViewPager2 pager;
    private ReviewPager adapter;
    private TextView hint, counter, date, relative, place, extra, endTitle, endAction;
    private View top, bottom, end, undo, share, metaHandle;
    private ViewGroup metaPanel;
    private ImageButton heart;
    private ProgressBar progress;
    private Category category;
    private int index;
    private boolean busy, full, finishingGroup;
    private boolean metaExpanded;
    private long metaPhoto = -1;
    private int placeGeneration;
    Mood mood;

    /** 构造打开 RecallActivity 的 Intent，用 mode 传递入口参数。 */
    public static Intent open(Context context, String mode) {
        return new Intent(context, RecallActivity.class).putExtra("mode", mode);
    }

    /**
     * 从 activity_recall.xml 绑定页面控件。
     * 关联操作可从 bindMetaDrag、settled 的调用处定位。
     */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_recall);
        View root = findViewById(R.id.root);
        PhotoViews.inset(root);
        mood = new Mood(root);
        var bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        stores = Stores.get(this);
        String value = getIntent().getStringExtra("category");
        category = "today".equals(getIntent().getStringExtra("mode")) ? Category.TODAY
                : value == null ? Category.ALL : Category.valueOf(value);
        top = findViewById(R.id.reader_top);
        bottom = findViewById(R.id.reader_bottom);
        counter = findViewById(R.id.reader_index);
        progress = findViewById(R.id.reader_progress);
        hint = findViewById(R.id.reader_hint);
        date = findViewById(R.id.reader_date);
        relative = findViewById(R.id.reader_relative);
        place = findViewById(R.id.reader_place);
        extra = findViewById(R.id.reader_extra);
        metaPanel = findViewById(R.id.reader_meta_panel);
        metaHandle = findViewById(R.id.reader_sheet_handle);
        bindMetaDrag();
        heart = findViewById(R.id.reader_heart);
        undo = findViewById(R.id.reader_undo);
        share = findViewById(R.id.reader_share);
        end = findViewById(R.id.end_panel);
        endTitle = findViewById(R.id.end_title);
        endAction = findViewById(R.id.end_action);
        pager = findViewById(R.id.pager);
        adapter = new ReviewPager(this, pages);
        pager.setAdapter(adapter);
        pager.setOffscreenPageLimit(1);
        pager.setPageTransformer((page, p) -> {
            float offset = Math.min(1, Math.abs(p));
            page.setScaleY(1 - .075f * offset);
            page.setAlpha(1 - .32f * offset);
        });
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            /** 把翻页目标记为当前照片，后续根据它的拍摄日展开邻近日历。 */
            @Override public void onPageSelected(int position) {
                index = position;
                update();
            }
            /** 区分拖动和翻页完成，确定何时可以处理新页。 */
            @Override public void onPageScrollStateChanged(int state) {
                if (state == ViewPager2.SCROLL_STATE_IDLE) settled();
            }
        });
        findViewById(R.id.back).setOnClickListener(v -> exit());
        findViewById(R.id.end_home).setOnClickListener(v -> exit());
        findViewById(R.id.reader_day).setOnClickListener(v -> day());
        findViewById(R.id.reader_next).setOnClickListener(v -> {
            if (index < pages.size() && !busy) pager.setCurrentItem(index + 1, true);
        });
        findViewById(R.id.reader_trash).setOnClickListener(v -> remove());
        heart.setOnClickListener(v -> favorite(false));
        share.setOnClickListener(v -> share());
        undo.setOnClickListener(v -> undo());
        date.setOnClickListener(v -> info());
        endAction.setOnClickListener(v -> {
            if (!pending().isEmpty()) confirm();
            else if (pages.isEmpty() && removed.isEmpty()) finish();
            else load(null, false);
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            /** 先处理当前页面的选择或子层级，再决定是否交给系统返回。 */
            @Override public void handleOnBackPressed() { exit(); }
        });
        load(state, true);
    }

    /** 根据当前选片和入口恢复回顾组，加载期间阻止重复提交，完成后定位到目标照片。 */
    private void load(Bundle state, boolean initial) {
        if (busy) return;
        busy = true;
        finishingGroup = false;
        bottom.setVisibility(View.INVISIBLE);
        counter.setText(R.string.review_wait);
        end.setVisibility(View.GONE);
        long[] ids = state != null ? state.getLongArray("ids") : initial ? getIntent().getLongArrayExtra("ids") : null;
        run(() -> {
            if (!stores.preferences.getBoolean(Recalls.ENABLED, true)) return List.<Photo>of();
            if (ids != null && ids.length > 0) return stores.review.restore(ids);
            if ("filtered".equals(getIntent().getStringExtra("mode"))) {
                String day = getIntent().getStringExtra("date");
                String query = getIntent().getStringExtra("query");
                return stores.review.filtered(getIntent().getStringExtra("filter"),
                        day == null ? null : LocalDate.parse(day), query == null ? "" : query,
                        stores.preferences.getInt("batch_size", 20));
            }
            var range=com.memoframe.app.revisit.ReviewRange.parse(getIntent().getStringExtra("range_start"),getIntent().getStringExtra("range_end"));
            var batch = stores.review.group(category, LocalDate.now(), stores.preferences.getInt("batch_size", 20),false,range);
            if (!initial) java.util.Collections.shuffle(batch);
            return batch;
        }, list -> {
            original.clear();
            original.addAll(list);
            removed.clear();
            viewed.clear();
            favorites.clear();
            for (Photo photo : list) if (photo.favorite()) favorites.add(photo.id());
            if (state != null) {
                Set<Long> available = list.stream().map(Photo::id).collect(Collectors.toSet());
                for (long id : state.getLongArray("removed")) if (available.contains(id)) removed.add(id);
                for (long id : state.getLongArray("viewed")) viewed.add(id);
            }
            pages.clear();
            for (Photo photo : list) if (!removed.contains(photo.id())) pages.add(photo);
            index = state == null ? 0 : Math.min(pages.size(), state.getInt("at"));
            metaPhoto = -1;
            setMetaExpanded(false, false);
            adapter.notifyDataSetChanged();
            pager.setCurrentItem(index, false);
            busy = false;
            update();
            pager.post(this::settled);
        });
    }

    /** 把 ids、removed、viewed、at 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putLongArray("ids", original.stream().mapToLong(Photo::id).toArray());
        state.putLongArray("removed", removed.stream().mapToLong(Long::longValue).toArray());
        state.putLongArray("viewed", viewed.stream().mapToLong(Long::longValue).toArray());
        state.putInt("at", index);
        super.onSaveInstanceState(state);
    }

    /** 组件销毁前，停止持续更新。 */
    @Override protected void onDestroy() { placeGeneration++; mood.stop(); super.onDestroy(); }

    /** 查找目标位置对应的结果。 */
    boolean at(long id) { return index < pages.size() && pages.get(index).id() == id; }

    /** 格式化当前日期。 */
    static String date(Photo item) {
        var d = item.date();
        return d.getYear() + "年" + d.getMonthValue() + "月" + d.getDayOfMonth() + "日";
    }

    /** 把拍摄日期转换成标题文字。 */
    static String dateLabel(LocalDate d) {
        return d.getYear() + "年" + d.getMonthValue() + "月" + d.getDayOfMonth() + "日";
    }

    /** 创建当前翻页项使用的视图。 */
    private View pageView() {
        var holder = ((RecyclerView) pager.getChildAt(0)).findViewHolderForAdapterPosition(index);
        return holder == null ? null : holder.itemView;
    }

    /** 在翻页停止后确定当前照片，同步日期、点赞和附近日期入口。 */
    private void settled() {
        if (isDestroyed() || busy) return;
        if (index >= pages.size()) {
            if (!pending().isEmpty() && !finishingGroup) confirm();
            return;
        }
        Photo item = pages.get(index);
        if (viewed.add(item.id())) run(() -> { stores.review.seen(item.id()); return true; }, ignored -> {});
        View view = pageView();
        if (view != null && ((ImageView) view.findViewById(R.id.photo)).getDrawable() instanceof BitmapDrawable bd)
            mood.update(bd.getBitmap());
    }

    /** 用当前位置判断这一轮是否已看完。末尾收起全屏模式，仍在浏览时才继续显示当前照片的说明与操作。 */
    private void update() {
        boolean finished = index >= pages.size();
        if (finished && full) {
            full = false;
            adapter.fullscreen((RecyclerView) pager.getChildAt(0), false);
        }
        top.setVisibility(full ? View.GONE : View.VISIBLE);
        end.setVisibility(finished ? View.VISIBLE : View.GONE);
        bottom.setVisibility(full ? View.GONE : View.VISIBLE);
        metaPanel.setVisibility(finished ? View.GONE : View.VISIBLE);
        if (finished) placeGeneration++;
        share.setVisibility(finished ? View.INVISIBLE : View.VISIBLE);
        undo.setEnabled(!removed.isEmpty());
        undo.setAlpha(removed.isEmpty() ? .35f : 1f);
        for (int id : new int[]{R.id.reader_heart, R.id.reader_trash, R.id.reader_next, R.id.reader_day})
            findViewById(id).setVisibility(finished ? View.INVISIBLE : View.VISIBLE);
        int current = Math.min(index + 1, pages.size());
        progress.setMax(Math.max(1, pages.size()));
        progress.setProgress(current, true);
        counter.setText(getString(R.string.review_counter, current, pages.size()));
        int marked = pending().size();
        hint.setText(marked > 0 ? getString(R.string.review_marked, marked)
                : finished ? "" : getString(index < 2 ? R.string.review_tip : R.string.review_hint_day));
        if (finished) {
            boolean empty = original.isEmpty();
            endTitle.setText(empty ? R.string.review_empty_range : R.string.review_done_title);
            endAction.setText(marked > 0 ? R.string.review_pending : empty ? R.string.review_back : R.string.review_next);
            findViewById(R.id.end_home).setVisibility(empty ? View.GONE : View.VISIBLE);
            return;
        }
        Photo item = pages.get(index);
        String stamp = date(item);
        if (item.taken() > 0) {
            stamp += "   " + Instant.ofEpochMilli(item.taken()).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT));
        }
        date.setText(stamp);
        date.setContentDescription(date(item) + "，查看照片信息");
        relative.setText(relative(item));
        extra.setText(extra(item));
        if (metaPhoto != item.id()) bindPlace(item);
        boolean liked = favorites.contains(item.id());
        heart.setImageResource(liked ? R.drawable.ic_hearted : R.drawable.ic_heart);
        heart.setColorFilter(liked ? 0xffff6780 : 0xffffffff);
        heart.setContentDescription(liked ? "取消珍藏" : "珍藏");
        boolean removable = "MEDIASTORE".equals(item.kind());
        ImageButton trash = findViewById(R.id.reader_trash);
        trash.setImageResource(removable ? R.drawable.ic_trash : R.drawable.ic_close);
        trash.setContentDescription(removable ? "加入待清理" : "移出本组");
        if (!removable && marked == 0 && index < 2) hint.setText(R.string.tip_remove);
    }

    /** 让用户拖动信息区域并在结束时确定展开程度。 */
    private void bindMetaDrag() {
        metaHandle.setOnClickListener(view -> setMetaExpanded(!metaExpanded, true));
        metaHandle.setOnTouchListener((view, event) -> {
            final float threshold = getResources().getDisplayMetrics().density * 34f;
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN -> {
                    view.setTag(new float[]{event.getRawY(), 0, 0});
                    return true;
                }
                case MotionEvent.ACTION_MOVE -> {
                    float[] drag = (float[]) view.getTag();
                    drag[1] = event.getRawY() - drag[0];
                    if (Math.abs(drag[1]) > 6) drag[2] = 1;
                    if (drag[2] == 1 && ((!metaExpanded && drag[1] < 0) || (metaExpanded && drag[1] > 0))) {
                        metaPanel.setTranslationY(Math.max(-dp(9), Math.min(dp(9), drag[1] * .16f)));
                    }
                    return true;
                }
                case MotionEvent.ACTION_UP -> {
                    float[] drag = (float[]) view.getTag();
                    float distance = drag == null ? 0 : drag[1];
                    boolean moved = drag != null && drag[2] == 1;
                    if (moved && ((!metaExpanded && distance < -threshold) || (metaExpanded && distance > threshold))) {
                        setMetaExpanded(!metaExpanded, true);
                        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    } else if (!moved) view.performClick();
                    settleMetaPanel();
                    return true;
                }
                case MotionEvent.ACTION_CANCEL -> { settleMetaPanel(); return true; }
                default -> { return true; }
            }
        });
    }

    /** 改变说明面板的展开状态，同步拖动位置和当前照片可用的说明内容。 */
    private void setMetaExpanded(boolean expanded, boolean animate) {
        if (metaExpanded == expanded) return;
        metaExpanded = expanded;
        if (animate) TransitionManager.beginDelayedTransition(metaPanel,
                new AutoTransition().setDuration(210).setInterpolator(new DecelerateInterpolator()));
        extra.setVisibility(expanded ? View.VISIBLE : View.GONE);
        metaHandle.setContentDescription(getString(R.string.review_sheet_toggle) + (expanded ? "，已展開" : "，已收起"));
        if (animate) settleMetaPanel();
    }

    /** 松手后把信息面板停在展开或收起位置。 */
    private void settleMetaPanel() {
        metaPanel.animate().cancel();
        metaPanel.animate().translationY(0).setDuration(260)
                .setInterpolator(new OvershootInterpolator(.62f)).start();
    }

    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    /** 将当前时刻与拍摄时间的差转换成相对时间文案。 */
    private String relative(Photo photo) {
        if (photo.taken() <= 0) return "时间未记录";
        long days = ChronoUnit.DAYS.between(photo.date(), LocalDate.now());
        String ago = days == 0 ? "今天" : days == 1 ? "昨天" : days < 0 ? Math.abs(days) + " 天后" : days + " 天前";
        String source = "ADDED".equals(photo.timeSource()) ? "添加" : "USER".equals(photo.timeSource()) ? "记录" : "拍摄";
        return source + "于 " + ago;
    }

    /** 从当前浏览照片索引取得更多信息，再展示这一条记录可执行的补充操作。 */
    private String extra(Photo photo) {
        String source = "ADDED".equals(photo.timeSource()) ? "添加时间" : "USER".equals(photo.timeSource()) ? "样片时间" : "拍摄时间";
        String album = photo.bucket() == null || photo.bucket().isBlank() ? "" : " · " + photo.bucket();
        return photo.name() + "\n" + source + " · " + android.text.format.Formatter.formatFileSize(this, photo.size()) + album;
    }

    /** 按这次正在显示的照片读取地名，结果回到前台时再次核对照片标识。 */
    private void bindPlace(Photo photo) {
        metaPhoto = photo.id();
        int token = ++placeGeneration;
        long asset = photo.id();
        place.setVisibility(View.GONE);
        stores.io.execute(() -> {
            String label = stores.photoPlaces.label(asset, new com.memoframe.app.media.PlaceNames(this));
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing() || token != placeGeneration || index >= pages.size()
                        || pages.get(index).id() != asset) return;
                if (label == null || label.isBlank()) {
                    place.setVisibility(View.GONE);
                } else {
                    place.setText(label);
                    place.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    /** 切换大图模式并同步工具栏可见性。 */
    void fullscreen() {
        if (index >= pages.size() || busy) return;
        full = !full;
        adapter.fullscreen((RecyclerView) pager.getChildAt(0), full);
        update();
    }

    /** 取当前照片而非列表标题的编号，异步保存收藏决定，再更新心形按钮。 */
    void favorite(boolean doubleTap) {
        if (index >= pages.size() || busy || pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE) return;
        Photo item = pages.get(index);
        boolean liked = doubleTap || !favorites.contains(item.id());
        if (liked) favorites.add(item.id());
        else favorites.remove(item.id());
        update();
        heart.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        if (liked) {
            View burst = findViewById(R.id.burst);
            burst.animate().cancel();
            burst.setScaleX(.45f);
            burst.setScaleY(.45f);
            burst.setAlpha(1f);
            burst.animate().scaleX(1f).scaleY(1f).setDuration(230).setInterpolator(new OvershootInterpolator(2f))
                    .withEndAction(() -> burst.animate().alpha(0).setDuration(330).start()).start();
        }
        run(() -> { stores.media.favorite(item.id(), liked); return true; }, ignored -> {});
    }

    /** 针对当前照片提交整理操作，完成后重新计算浏览位置，剩余照片从新位置继续。 */
    void remove() {
        if (busy || index >= pages.size() || pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE) return;
        Photo item = pages.get(index);
        boolean stage = "MEDIASTORE".equals(item.kind());
        if (stage && pending().size() >= 100) { hint.setText("本轮最多复核 100 张，请先完成这一组"); return; }
        busy = true;
        pager.setUserInputEnabled(false);
        run(() -> stage ? stores.media.cleanupBlock(stores.media.photo(item.id())) : null, reason -> {
            if (reason != null) {
                ready();
                hint.setText(reason);
                return;
            }
            View view = pageView();
            if (view == null) { ready(); return; }
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            view.animate().scaleX(.23f).scaleY(.23f).translationY(-view.getHeight() * .48f)
                    .alpha(0).setDuration(225).setInterpolator(new AccelerateInterpolator()).withEndAction(() -> {
                        view.setScaleX(1);
                        view.setScaleY(1);
                        view.setTranslationY(0);
                        view.setAlpha(1f);
                        removed.add(item.id());
                        moveAfterChange(index);
                        if (!stage) hint.setText("仅移出本组，原图已保留");
                    }).start();
        });
    }

    /** 处理当前项移出后下一张照片的定位。 */
    private void moveAfterChange(int at) {
        pages.clear();
        for (Photo photo : original) if (!removed.contains(photo.id())) pages.add(photo);
        index = Math.min(at, pages.size());
        adapter.notifyDataSetChanged();
        pager.setCurrentItem(index, false);
        ready();
        update();
        pager.post(this::settled);
    }

    /** 从最近一次可撤销记录中恢复条目，同步画面和本轮计数。 */
    private void undo() {
        if (busy || removed.isEmpty()) return;
        long id = removed.remove(removed.size() - 1);
        int position = 0;
        for (Photo photo : original) {
            if (photo.id() == id) break;
            if (!removed.contains(photo.id())) position++;
        }
        finishingGroup = false;
        moveAfterChange(position);
        undo.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
    }

    /** 读取待确认的定位结果。 */
    private List<Photo> pending() {
        return original.stream().filter(p -> removed.contains(p.id()) && "MEDIASTORE".equals(p.kind()))
                .collect(Collectors.toList());
    }

    /** 结束当前页面并回传变更结果。 */
    private void exit() {
        if (busy) return;
        if (full) fullscreen();
        else if (!pending().isEmpty()) confirm();
        else finish();
    }

    /** 先把本轮准备移出的项目列给用户核对。对话框确认和取消分别决定是否提交这一轮。 */
    private void confirm() {
        finishingGroup = true;
        var marked = pending();
        new AlertDialog.Builder(this).setTitle("有 " + marked.size() + " 张照片待清理")
                .setMessage("复核后由系统确认回收。放弃会保留本组所有原图。")
                .setNegativeButton("放弃并退出", (d, i) -> finish()).setNeutralButton("继续回顾", (d, i) -> {
                    if (index >= pages.size() && !pages.isEmpty()) pager.setCurrentItem(pages.size() - 1, false);
                }).setPositiveButton("复核照片", (d, i) -> EventDialogs.select(this,
                        "取消勾选即可保留", marked, 1, marked.size(), true, this::submit)).show();
    }

    /** 把表单或本轮结果交给保存流程。 */
    private void submit(List<Photo> selected) {
        long[] ids = selected.stream().mapToLong(Photo::id).toArray();
        busy = true;
        run(() -> { stores.media.stageReviewed(ids); return true; }, saved -> {
            startActivity(MediaActivity.open(this, "trash").putExtra("review_ids", ids));
            finish();
        });
    }

    /** 按本地时区计算照片日期。 */
    void day() {
        if (busy || index >= pages.size()) return;
        startActivity(DayStackActivity.open(this, pages.get(index).id()));
    }

    /** 确认当前页仍在数据范围内，取对应照片展示拍摄时间、来源和可用的详细信息。 */
    private void info() {
        if (index >= pages.size()) return;
        Photo item = pages.get(index);
        String size = android.text.format.Formatter.formatFileSize(this, item.size());
        String time = java.time.Instant.ofEpochMilli(item.taken()).atZone(java.time.ZoneId.systemDefault())
                .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"));
        String source = "ADDED".equals(item.timeSource()) ? "添加时间" : "拍摄时间";
        String note = item.name() + "\n" + source + " " + time + "   ·   " + size
                + (item.bucket() == null || item.bucket().isBlank() ? "" : "   ·   " + item.bucket());
        ChoiceSheet.show(this, date(item), note, new String[]{"归入记忆", "回到那天", "隐藏这一天"}, -1, at -> {
            if (at == 0) startActivity(MemoryActivity.open(this, "attach", item.id()));
            else if (at == 1) day();
            else new AlertDialog.Builder(this).setTitle("从回顾里隐藏这一天？").setMessage("可在设置中恢复。")
                    .setPositiveButton("隐藏", (dialog, which) -> run(() -> {
                        stores.recalls.hide(item.date());
                        MemoryWidget.refresh(stores.app);
                        return true;
                    }, ok -> exit())).setNegativeButton("取消", null).show();
        });
    }

    /** 将当前内容通过系统分享入口发送。 */
    private void share() {
        if (index < pages.size()) PhotoShare.choose(this, List.of(pages.get(index)));
    }

    /** 检查当前照片是否已经可以操作。 */
    private void ready() {
        busy = false;
        pager.setUserInputEnabled(true);
    }

    /** 执行调用方传入的任务，并分发成功或异常结果。 */
    private <T> void run(Callable<T> task, Consumer<T> done) {
        ScreenTasks.run(this, task, done, error -> {
            ready();
            Toast.makeText(this, ScreenTasks.errorMessage(error), Toast.LENGTH_LONG).show();
        });
    }
}
