package com.memoframe.app.ui;

import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** 大图浏览入口，将当前照片与滑动翻页、缩略图和操作栏关联。
 * A stable ordered gallery snapshot. Only the visible pages and strip thumbnails load image data. */
public final class GalleryActivity extends AppCompatActivity {
    private Stores stores;
    private ViewPager2 pager;
    private RecyclerView strip;
    private ImageButton heart;
    private TextView date, count, hint;
    private long[] ids = new long[0];
    private int index = -1;
    private long[] original = new long[0];
    private final java.util.ArrayList<Long> removed = new java.util.ArrayList<>();
    private final java.util.HashSet<Long> staged = new java.util.HashSet<>();
    private boolean changing;
    private Photo current;
    private boolean full;
    private InspectPhoto.Focus restored;
    private long restoreId;

    /** 装配翻页控件与照片工具栏，注册返回和撤销操作，使操作针对当前照片。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_gallery);
        stores = Stores.get(this);
        View root = findViewById(R.id.root);
        PhotoViews.inset(root);
        var bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        pager = findViewById(R.id.inspect_pager);
        strip = findViewById(R.id.inspect_strip);
        heart = findViewById(R.id.inspect_heart);
        date = findViewById(R.id.inspect_date);
        count = findViewById(R.id.inspect_count);
        hint = findViewById(R.id.inspect_hint);
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) {
            strip.setVisibility(View.GONE);
            hint.setVisibility(View.GONE);
        }
        strip.setLayoutManager(new LinearLayoutManager(this, RecyclerView.HORIZONTAL, false));
        hint.setOnClickListener(v -> undoRemoval());
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.inspect_share).setOnClickListener(v -> {
            if (ready()) PhotoShare.choose(this, List.of(current));
        });
        findViewById(R.id.inspect_attach).setOnClickListener(v -> {
            if (ready()) startActivity(MemoryActivity.open(this, "attach", current.id()));
        });
        findViewById(R.id.inspect_more).setOnClickListener(v -> { if (ready()) details(current); });
        heart.setOnClickListener(v -> {
            if (!ready()) return;
            long target = current.id();
            boolean selected = !current.favorite();
            heart.setEnabled(false);
            task(() -> {
                stores.media.favorite(target, selected);
                return stores.media.photo(target);
            }, photo -> {
                if (isCurrent(target)) {
                    render(photo);
                    heart.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                }
            });
        });
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            /** 先处理当前页面的选择或子层级，再决定是否交给系统返回。 */
            @Override public void handleOnBackPressed() {
                if (full) fullscreen(false);
                else finish();
            }
        });
        Intent intent = getIntent();
        String day = intent.getStringExtra("date");
        long[] selectedIds = intent.getLongArrayExtra("ids");
        long start = intent.getLongExtra("photo", -1);
        restoreId = state == null ? start : state.getLong("photo", start);
        if (state != null) {
            restored = new InspectPhoto.Focus(state.getFloat("z", 1),state.getFloat("x", .5f),state.getFloat("y", .5f));
            fullscreen(state.getBoolean("full"));
        }
        task(() -> selectedIds == null ? stores.media.galleryIds(intent.getStringExtra("filter"),
                day == null ? null : LocalDate.parse(day), intent.getStringExtra("query"))
                : stores.review.restore(selectedIds).stream().mapToLong(Photo::id).toArray(), order -> {
            original = order;
            if (state != null && state.containsKey("removed")) {
                for (long id : state.getLongArray("removed")) removed.add(id);
                for (long id : state.getLongArray("staged")) staged.add(id);
            }
            ids = remaining();
            int at = 0;
            while (at < ids.length && ids[at] != restoreId) at++;
            if (ids.length == 0 && !removed.isEmpty()) {
                empty();
                return;
            }
            if (at == ids.length && ids.length > 0 && state != null) at = 0;
            if (at == ids.length) {
                Toast.makeText(this, R.string.gallery_error, Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
            strip.setAdapter(new Photos(true));
            pager.setAdapter(new Photos(false));
            pager.setCurrentItem(at, false);
            pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
                /** 在页码变化时记录新位置，后续操作以这页的内容为准。 */
                @Override public void onPageSelected(int at) { select(at); }
            });
            select(at);
        });
    }

    /** 切换大图模式并同步工具栏可见性。 */
    private void fullscreen(boolean enabled) {
        full = enabled;
        findViewById(R.id.inspect_top).setVisibility(full ? View.GONE : View.VISIBLE);
        findViewById(R.id.inspect_bottom).setVisibility(full ? View.GONE : View.VISIBLE);
    }

    /** 把 removed、staged、photo、full 放入 Bundle，页面重建时从这些键恢复操作现场。 */
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putLongArray("removed", removed.stream().mapToLong(Long::longValue).toArray());
        out.putLongArray("staged", staged.stream().mapToLong(Long::longValue).toArray());
        if (index >= 0 && index < ids.length) {
            out.putLong("photo", ids[index]);
            out.putBoolean("full", full);
            var h = ((RecyclerView) pager.getChildAt(0)).findViewHolderForAdapterPosition(index);
            if (h instanceof Tile tile) {
                var point = ((InspectPhoto) tile.image).focus();
                out.putFloat("z", point.zoom());
                out.putFloat("x", point.x());
                out.putFloat("y", point.y());
            }
        }
        super.onSaveInstanceState(out);
    }

    /** 检查异步结果是否仍属于当前显示的照片。 */
    private boolean isCurrent(long id) { return index >= 0 && index < ids.length && ids[index] == id; }
    /** 检查当前照片是否已经可以操作。 */
    private boolean ready() {
        return !changing && current != null && isCurrent(current.id()) && pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE;
    }

    /** 根据当前浏览位置选择照片，同步缩略图高亮与可用操作。通过 Intent 的 photo、index 传递这次操作所需参数。 */
    private void select(int at) {
        if (at == index || at < 0 || at >= ids.length) return;
        int old = index;
        index = at;
        current = null;
        long id = ids[at];
        setResult(RESULT_OK, new Intent().putExtra("photo", id).putExtra("index", at));
        date.setText("");
        count.setText(getString(R.string.review_counter, at + 1, ids.length));
        updateHint(null);
        heart.setEnabled(false);
        mark(old);
        mark(at);
        strip.post(() -> {
            if (!isCurrent(id) || strip.getVisibility() == View.GONE) return;
            int width = Math.round(58 * getResources().getDisplayMetrics().density);
            ((LinearLayoutManager) strip.getLayoutManager()).scrollToPositionWithOffset(at, (strip.getWidth() - width) / 2);
        });
        task(() -> stores.media.photo(id), item -> {
            if (!isCurrent(id)) return;
            render(item);
            if (item != null && item.available()) stores.io.execute(() -> stores.review.seen(id, false));
        });
    }

    /** 检查缩略图下标，再只更新当前屏幕上已绑定的那张卡片。 */
    private void mark(int at) {
        if (at < 0) return;
        var tile = (Tile) strip.findViewHolderForAdapterPosition(at);
        if (tile != null) tile.highlight(at == index);
    }

    /** 依当前照片位置同步大图、缩略图选中框和整理按钮，处理数据已经为空的情况。 */
    private void render(Photo item) {
        if (item == null || !item.available()) {
            hint.setText(R.string.gallery_error);
            return;
        }
        current = item;
        updateHint(item);
        date.setText(RecallActivity.date(item));
        heart.setEnabled(true);
        heart.setImageResource(item.favorite() ? R.drawable.ic_hearted : R.drawable.ic_heart);
        heart.setColorFilter(item.favorite() ? 0xffff6683 : 0xffffffff);
        heart.setContentDescription(item.favorite() ? "取消珍藏" : "珍藏");
    }

    /** 根据当前记录状态设置下一步操作提示，避免用户误以为排入队列即为最终删除。 */
    private void updateHint(Photo item) {
        if (!removed.isEmpty()) {
            hint.setVisibility(View.VISIBLE);
            hint.setText(staged.contains(removed.get(removed.size() - 1)) ? R.string.queued_undo : R.string.removed_undo);
        } else {
            if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) hint.setVisibility(View.GONE);
            if (getIntent().getBooleanExtra("safe_browse", false)) { hint.setText("左右浏览 · 菜单整理"); return; }
            hint.setText(item != null && "MEDIASTORE".equals(item.kind()) ? R.string.gallery_swipe : R.string.gallery_private);
        }
    }

    /** 先核对正在显示的照片标识，再按系统相册或应用私有副本选择对应的处理入口。 */
    private void remove(long id) {
        if (!ready() || current.id() != id) return;
        boolean system = "MEDIASTORE".equals(current.kind());
        if (full) fullscreen(false);
        changing = true;
        pager.setUserInputEnabled(false);
        task(() -> {
            if (system) {
                if (stores.media.queued().stream().anyMatch(p -> p.id() == id))
                    throw new IllegalArgumentException("已在待清理列表中");
                stores.media.review(id, "trash");
            }
            return system;
        }, queued -> {
            if (queued) staged.add(id);
            removed.add(id);
            refreshPages(index);
        });
    }

    /** 统计本轮尚未处理的项目。 */
    private long[] remaining() {
        if (removed.isEmpty()) return original;
        var omit = new java.util.HashSet<>(removed);
        return java.util.Arrays.stream(original).filter(id -> !omit.contains(id)).toArray();
    }

    /** 恢复刚刚移出的项目和原来所在的位置，撤销后重算剩余可见项。 */
    private void undoRemoval() {
        if (changing || removed.isEmpty()) return;
        long id = removed.get(removed.size() - 1);
        boolean unstage = staged.contains(id);
        changing = true;
        pager.setUserInputEnabled(false);
        task(() -> { if (unstage) stores.media.unstage(id); return id; }, restoredId -> {
            staged.remove(id);
            removed.remove(removed.size() - 1);
            int position = 0;
            for (long value : original) {
                if (value == restoredId) break;
                if (!removed.contains(value)) position++;
            }
            refreshPages(position);
        });
    }

    /** 没有可显示内容时展示相应空状态。 */
    private void empty() {
        current = null;
        index = -1;
        date.setText(R.string.viewer_empty);
        count.setText("");
        heart.setEnabled(false);
        updateHint(null);
    }

    /** 通知翻页控件按当前数据重新绑定。 */
    private void refreshPages(int position) {
        changing = false;
        pager.setUserInputEnabled(true);
        pager.setAdapter(null);
        strip.setAdapter(null);
        ids = remaining();
        index = -1;
        if (ids.length == 0) { empty(); return; }
        int at = Math.min(ids.length - 1, position);
        strip.setAdapter(new Photos(true));
        pager.setAdapter(new Photos(false));
        pager.setCurrentItem(at, false);
        select(at);
    }

    /** 收集所选照片的拍摄时间、来源和文件属性，在详情面板按可用字段逐项列出。 */
    private void details(Photo item) {
        String note = item.name() + "\n" + android.text.format.Formatter.formatFileSize(this, item.size())
                + (item.bucket() == null ? "" : "   ·   " + item.bucket());
        String[] actions = "MEDIASTORE".equals(item.kind()) ? new String[]{"制作故事", "加入待清理"}
                : new String[]{"制作故事"};
        ChoiceSheet.show(this, getString(R.string.gallery_detail), note, actions, -1, choice -> {
            if (choice == 0) startActivity(StoryActivity.create(this, 0).putExtra("selection", new long[]{item.id()}));
            else remove(item.id());
        });
    }

    /** 提交当前页面的后台任务。 */
    private <T> void task(Callable<T> job, Consumer<T> done) {
        ScreenTasks.run(this, job, done, error -> {
            changing = false;
            pager.setUserInputEnabled(true);
            heart.setEnabled(current != null);
            Toast.makeText(this, ScreenTasks.errorMessage(error), Toast.LENGTH_SHORT).show();
            if (ids.length == 0 && removed.isEmpty()) finish();
        });
    }

    private final class Photos extends RecyclerView.Adapter<Tile> {
        private final boolean thumbnails;
        /** 初始化 Photos，将thumbnails保存在实例中。 */
        Photos(boolean thumbnails) { this.thumbnails = thumbnails; setHasStableIds(true); }
        /** 给当前位置提供稳定标识，让列表重排时仍能识别原来的条目。 */
        @Override public long getItemId(int at) { return ids[at]; }
        /** 返回适配器当前可展示的条目数，供列表测量和滚动。 */
        @Override public int getItemCount() { return ids.length; }
        /** 加载 gallery_thumb.xml，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public Tile onCreateViewHolder(ViewGroup group, int type) {
            return new Tile(LayoutInflater.from(group.getContext()).inflate(
                    thumbnails ? R.layout.gallery_thumb : R.layout.gallery_page, group, false));
        }
        /** 取当前位置的照片重新填充复用的卡片，为本次内容绑定点击回调。 */
        @Override public void onBindViewHolder(Tile tile, int at) {
            long id = tile.bound = ids[at];
            ImageView image = tile.image;
            Glide.with(GalleryActivity.this).clear(image);
            if (thumbnails) {
                tile.highlight(at == index);
                image.setOnClickListener(v -> pager.setCurrentItem(at, Math.abs(index - at) < 4));
            } else {
                InspectPhoto zoom = (InspectPhoto) image;
                zoom.show(id == restoreId && restored != null ? restored : InspectPhoto.FIT);
                if (id == restoreId) restored = null;
                zoom.onRemove(getIntent().getBooleanExtra("safe_browse", false) ? null : () -> remove(id));
                zoom.setOnClickListener(v -> { if (isCurrent(id)) fullscreen(!full); });
            }
            task(() -> stores.media.photo(id), item -> {
                if (tile.bound != id || item == null || !item.available()) return;
                image.setContentDescription(item.name());
                if (thumbnails) PhotoGrid.show(image, item);
                else Glide.with(GalleryActivity.this).load(item.uri(getFilesDir())).override(2240, 3000).fitCenter()
                        .diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true)
                        .error(R.drawable.ic_library).into(image);
            });
        }
        /** 把原来的绑定位置标为无效，并清掉缩略图，避免旧的点击或异步结果命中。 */
        @Override public void onViewRecycled(Tile tile) {
            tile.bound = -1;
            PhotoGrid.clear(tile.image);
        }
    }

    private static final class Tile extends RecyclerView.ViewHolder {
        final ImageView image;
        long bound;
        /** 缓存 Tile 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        Tile(View v) {
            super(v);
            image = v.findViewById(R.id.inspect_image);
            image.setClipToOutline(true);
        }
        /** 根据选中位置更新高亮。 */
        void highlight(boolean on) {
            image.setSelected(on);
            image.setForeground(on ? androidx.appcompat.content.res.AppCompatResources.getDrawable(image.getContext(), R.drawable.inspect_frame) : null);
            image.animate().alpha(on ? 1f : .66f).scaleX(on ? 1f : .88f).scaleY(on ? 1f : .88f).setDuration(160).start();
        }
    }
}
