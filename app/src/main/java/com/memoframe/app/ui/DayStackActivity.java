package com.memoframe.app.ui;

import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** 以拍摄当天为中心显示相邻日期的照片，按可见内容更新日期。
 * Horizontal contact sheet with a fixed number of rows and a centered date. */
public final class DayStackActivity extends AppCompatActivity {
    private final List<Day> days = new ArrayList<>();
    private final List<Removal> removed = new ArrayList<>();
    private Stores stores;
    private DaysAdapter adapter;
    private TextView subtitle, undo, guide;
    private static final java.time.format.DateTimeFormatter DAY_LABEL =
            java.time.format.DateTimeFormatter.ofPattern("yyyy/M/d");
    private static final java.time.format.DateTimeFormatter PRINT_TIME =
            java.time.format.DateTimeFormatter.ofPattern("MM.dd   /   HH:mm");
    private int cardWidth;
    private boolean busy;

    /** 构造打开 DayStackActivity 的 Intent，用 anchor 传递入口参数。 */
    static android.content.Intent open(android.content.Context context, long anchor) {
        return new android.content.Intent(context, DayStackActivity.class).putExtra("anchor", anchor);
    }

    /** 从 Intent 读出入口参数，初始化按日期分组的照片网格。关联操作可从 round、undo 的调用处定位。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        stores = Stores.get(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        LinearLayout root = column();
        root.setBackgroundColor(Color.BLACK);
        PhotoViews.inset(root);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(16), dp(12), dp(16), dp(12));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(Color.WHITE);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setBackground(round(0xff212123, 24));
        back.setContentDescription(getString(R.string.back));
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> finish());
        LinearLayout titles = column();
        titles.setGravity(Gravity.CENTER);
        titles.addView(label("回到那天", 13, 0xffbcbcc4, false));
        subtitle = label("", 19, Color.WHITE, true);
        titles.addView(subtitle);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        TextView close = label("✓", 24, Color.WHITE, true);
        close.setContentDescription("完成浏览");
        close.setGravity(Gravity.CENTER);
        close.setBackground(round(0xff212123, 24));
        close.setOnClickListener(v -> finish());
        header.addView(close, new LinearLayout.LayoutParams(dp(48), dp(48)));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        RecyclerView list = new RecyclerView(this);
        GridLayoutManager layout = new GridLayoutManager(this, 2, RecyclerView.HORIZONTAL, false);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            /** 根据这一行的类型分配宽度，分组标题跨满网格，普通卡片只占一列。 */
            @Override public int getSpanSize(int position) { return adapter.getItemViewType(position) == 0 ? 2 : 1; }
        });
        list.setLayoutManager(layout);
        list.setClipToPadding(false);
        list.setPadding(dp(14), 0, dp(14), 0);
        list.setItemAnimator(null);
        adapter = new DaysAdapter();
        list.setAdapter(adapter);
        FrameLayout stage = new FrameLayout(this);
        stage.addView(list, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        stage.setClipChildren(true);
        stage.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            int width = Math.min((int)((r-l)*.37f), (int)((b-t)*.28f));
            if (width <= 0 || width == cardWidth) return;
            cardWidth = width;
            list.getLayoutParams().height = Math.min(b-t, Math.round(width * 2.94f));
            list.requestLayout();
            adapter.notifyDataSetChanged();
        });
        root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(16), dp(9), dp(16), dp(12));
        footer.setBackgroundColor(Color.BLACK);
        undo = label("撤销", 14, Color.WHITE, true);
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(dp(18), dp(12), dp(18), dp(12));
        undo.setBackground(round(0xff242426, 18));
        undo.setOnClickListener(v -> undo());
        TextView queue = label("待清理列表", 14, Color.WHITE, true);
        queue.setGravity(Gravity.CENTER);
        queue.setPadding(dp(18), dp(12), dp(18), dp(12));
        queue.setBackground(round(0xff242426, 24));
        queue.setOnClickListener(v -> startActivity(MediaActivity.open(this, "trash")));
        footer.addView(undo);
        View space = new View(this);
        footer.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        footer.addView(queue);
        guide = label("", 12, 0xffa6a6ae, false);
        guide.setGravity(Gravity.CENTER);
        root.addView(guide, new LinearLayout.LayoutParams(-1, dp(30)));
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        var bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);

        long anchorId = getIntent().getLongExtra("anchor", -1);
        ScreenTasks.run(this, () -> {
            Photo anchor = stores.media.photo(anchorId);
            return anchor == null ? new DayData(null, List.of(), -1) : new DayData(anchor,
                    stores.review.nearbyDays(anchor), anchor.id());
        }, data -> showDays(data, list), error -> {
            Toast.makeText(this, ScreenTasks.errorMessage(error), Toast.LENGTH_LONG).show();
            finish();
        });
    }

    /** 依据当前拍摄日展开前后日期，用日期标题分开双栏照片。 */
    private void showDays(DayData data, RecyclerView list) {
        if (data.anchor() == null) {
            Toast.makeText(this, "找不到这张照片", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Map<LocalDate, List<Photo>> grouped = new TreeMap<>();
        for (Photo photo : data.photos()) {
            grouped.computeIfAbsent(photo.date(), ignored -> new ArrayList<>()).add(photo);
        }
        for (var entry : grouped.entrySet()) {
            Day day = new Day(entry.getKey(), entry.getValue());
            if (day.photos.stream().anyMatch(photo -> photo.id() == data.anchorId())) day.anchor = data.anchorId();
            days.add(day);
        }
        if (days.isEmpty()) {
            Toast.makeText(this, "附近日期没有可回顾的照片", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        int selected = 0;
        for (int i = 0; i < days.size(); i++) if (days.get(i).date.equals(data.anchor().date())) selected = i;
        adapter.refresh();
        subtitle.setText(data.anchor().date().format(DAY_LABEL));
        guide.setText(days.size() + " 个日期    /    左右滑动，长按整理");
        Day anchorDay = days.get(selected);
        int anchorPosition = adapter.positionOf(anchorDay) + 1;
        for (int i = 0; i < anchorDay.photos.size(); i++) {
            if (anchorDay.photos.get(i).id() == data.anchorId()) {
                anchorPosition += i;
                break;
            }
        }
        int target = anchorPosition;
        list.post(() -> ((GridLayoutManager) list.getLayoutManager())
                .scrollToPositionWithOffset(target, Math.max(0, (list.getWidth() - cardWidth) / 2 - dp(16))));
        list.addOnScrollListener(new RecyclerView.OnScrollListener() {
            /** 观察列表滚动位置，判断当前可见项目以及是否需要继续加载。 */
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                View nearest = view.findChildViewUnder(view.getWidth()/2f, view.getHeight()*.25f);
                int position = nearest == null ? -1 : view.getChildAdapterPosition(nearest);
                if (position >= 0 && position < adapter.cells.size())
                    subtitle.setText(adapter.cells.get(position).day().date.format(DAY_LABEL));
            }
        });
        updateUndo();
    }

    /** 移出当前选择并重新定位到仍然存在的照片，支持用户在时间线中继续检查相邻日期。 */
    private void remove(Day day, Photo photo, PhotoAdapter photoAdapter) {
        int position = day.photos.indexOf(photo);
        if (busy || position < 0) return;
        busy = true;
        ScreenTasks.run(this, () -> "MEDIASTORE".equals(photo.kind()) ? stores.media.review(photo.id(), "trash") : null, state -> {
            int current = day.photos.indexOf(photo);
            if (current >= 0) {
                day.photos.remove(current);
                adapter.refresh();
                removed.add(new Removal(day, photo, current, state));
            }
            busy = false;
            updateUndo();
        }, error -> {
            busy = false;
            Toast.makeText(this, ScreenTasks.errorMessage(error), Toast.LENGTH_LONG).show();
        });
    }

    /** 从最近一次可撤销记录中恢复条目，同步画面和本轮计数。 */
    private void undo() {
        if (busy || removed.isEmpty()) return;
        Removal item = removed.get(removed.size() - 1);
        busy = true;
        ScreenTasks.run(this, () -> {
            if (item.state() != null) stores.media.undo(item.state());
            return true;
        }, ignored -> {
            int at = Math.min(item.index(), item.day().photos.size());
            item.day().photos.add(at, item.photo());

            removed.remove(removed.size() - 1);
            adapter.refresh();
            busy = false;
            updateUndo();
        }, error -> {
            busy = false;
            Toast.makeText(this, ScreenTasks.errorMessage(error), Toast.LENGTH_LONG).show();
        });
    }

    /** 根据能否恢复上一项更新撤销按钮。 */
    private void updateUndo() {
        undo.setText(removed.isEmpty() ? "撤销" : "撤销整理 · " + removed.size());
        undo.setAlpha(removed.isEmpty() ? .5f : 1f);
        undo.setEnabled(!removed.isEmpty() && !busy);
    }

    /** 创建用于纵向排列内容的容器。 */
    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    /** 创建文字控件并设置字号、文字颜色、字重，返回给上层排版。 */
    private TextView label(String text, int size, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (medium) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return view;
    }

    /** 为控件设置圆角外观。 */
    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private record Cell(Day day, int photo) {}
    private final class DaysAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<Cell> cells = new ArrayList<>();
        /** 重新同步当前内容，通知列表按最新数据重新绑定可见行。 */
        void refresh() {
            cells.clear();
            for (Day day: days) {
                cells.add(new Cell(day,-1));
                for(int i=0;i<day.photos.size();i++) cells.add(new Cell(day,i));
            }
            notifyDataSetChanged();
        }
        /** 按照片标识确定当前网格位置，日期标题行不会改变返回时的目标照片。 */
        int positionOf(Day day) {
            for(int i=0;i<cells.size();i++) if(cells.get(i).day()==day) return i;
            return 0;
        }
        /** 按当前位置区分不同类型的行，决定应创建哪一种布局。 */
        @Override public int getItemViewType(int position) { return cells.get(position).photo()<0?0:1; }
        /** 为以拍摄当天为中心显示相邻日期的照片创建列表行，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent,int type) {
            if(type==1) return new PhotoAdapter(null).onCreateViewHolder(parent,type);
            TextView heading=label("",12,0xffb2b2ba,false);
            heading.setPadding(0,0,0,0);
            heading.setGravity(Gravity.CENTER);
            heading.setLayoutParams(new RecyclerView.LayoutParams(dp(46),-1));
            return new RecyclerView.ViewHolder(heading) {};
        }
        /** 取当前位置的照片重新填充复用的卡片。 */
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder,int position) {
            Cell cell=cells.get(position);
            if(cell.photo()<0) ((TextView)holder.itemView).setText(cell.day().date.getMonthValue()+" 月\n"+cell.day().date.getDayOfMonth()+" 日\n\n"+cell.day().photos.size()+" 张");
            else cell.day().photoAdapter.onBindViewHolder((PhotoHolder)holder,cell.photo());
        }
        /** 以 cells 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
        @Override public int getItemCount() {return cells.size();}
        /** 解除 photo.image 的旧图请求，让这行可以绑定下一项。 */
        @Override public void onViewRecycled(RecyclerView.ViewHolder holder) {
            if(holder instanceof PhotoHolder photo) PhotoGrid.clear(photo.image);
        }
    }

    private final class PhotoAdapter extends RecyclerView.Adapter<PhotoHolder> {
        final Day day;
        /** 初始化 PhotoAdapter，将day保存在实例中。 */
        PhotoAdapter(Day day) { this.day = day; setHasStableIds(true); }
        /** 按记录自身的 ID 标识卡片，插入或排序后原来那条内容仍可被识别。 */
        @Override public long getItemId(int position) { return day.photos.get(position).id(); }
        /** 为以拍摄当天为中心显示相邻日期的照片创建列表行，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public PhotoHolder onCreateViewHolder(ViewGroup parent, int type) {
            FrameLayout frame = new FrameLayout(DayStackActivity.this);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-2, -1);
            params.setMargins(dp(3), dp(3), dp(3), dp(3));
            frame.setLayoutParams(params);
            frame.setBackground(round(Color.WHITE, 9));
            frame.setPadding(dp(5),dp(5),dp(5),dp(21));
            frame.setClipToOutline(true);
            ImageView image = new ImageView(DayStackActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            TextView name = label("", 9, 0xff70747b, false);
            name.setPadding(0, 0, 0, 0);
            name.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams overlay = new FrameLayout.LayoutParams(-1, dp(21), Gravity.BOTTOM);
            overlay.bottomMargin = -dp(21);
            frame.addView(name, overlay);
            return new PhotoHolder(frame, image, name);
        }
        /**
         * 取当前位置的照片重新填充复用的卡片，为本次内容绑定点击回调。
         * 通过 Intent 的 ids、photo、safe_browse 传递这次操作所需参数。
         */
        @Override public void onBindViewHolder(PhotoHolder holder, int position) {
            Photo photo = day.photos.get(position);
            PhotoGrid.show(holder.image, photo);
            holder.itemView.getLayoutParams().width = Math.max(dp(42), cardWidth);
            holder.itemView.requestLayout();
            holder.name.setText(photo.taken() > 0
                    ? java.time.Instant.ofEpochMilli(photo.taken()).atZone(java.time.ZoneId.systemDefault())
                        .format(PRINT_TIME)
                    : "时间未知");
            holder.image.setOnClickListener(v -> startActivity(new android.content.Intent(DayStackActivity.this, GalleryActivity.class)
                    .putExtra("ids", days.stream().flatMap(d -> d.photos.stream()).mapToLong(Photo::id).toArray())
                    .putExtra("photo", photo.id()).putExtra("safe_browse", true)));
            holder.image.setOnLongClickListener(v -> {
                new androidx.appcompat.app.AlertDialog.Builder(DayStackActivity.this).setTitle("整理照片")
                        .setMessage("将这张照片加入待清理或移出本次回顾？")
                        .setNegativeButton("取消", null).setPositiveButton("确认", (dialog, which) -> remove(day, photo, this)).show();
                return true;
            });
        }
        /** 以 day.photos 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
        @Override public int getItemCount() { return day.photos.size(); }
        /** 解除 holder.image 的旧图请求，让这行可以绑定下一项。 */
        @Override public void onViewRecycled(PhotoHolder holder) { PhotoGrid.clear(holder.image); }
    }

    private static final class PhotoHolder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView name;
        /** 保存列表行的控件和操作入口，数据变化时复用这行的视图。 */
        PhotoHolder(View view, ImageView image, TextView name) { super(view); this.image = image; this.name = name; }
    }

    private final class Day {
        final LocalDate date;
        final List<Photo> photos;
        final PhotoAdapter photoAdapter;
        long anchor = -1;
        /** 创建 Day，保存date、photos供后续方法使用。 */
        Day(LocalDate date, List<Photo> photos) {
            this.date = date;
            this.photos = new ArrayList<>(photos);
            photoAdapter = new PhotoAdapter(this);
        }
    }
    private record DayData(Photo anchor, List<Photo> photos, long anchorId) {}
    private record Removal(Day day, Photo photo, int index, com.memoframe.app.media.MediaLibrary.ReviewState state) {}
}
