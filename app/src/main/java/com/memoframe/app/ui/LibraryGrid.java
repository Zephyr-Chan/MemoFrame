package com.memoframe.app.ui;

import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.function.Consumer;

/** 将日期标题和照片映射到列表位置，支持追加与按照片定位。
 * A day starts with a full-width row. Headers never count towards a SQLite page. */
final class LibraryGrid extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
    private record Row(LocalDate day, Photo photo) {}
    private final List<Row> rows = new ArrayList<>();
    private final List<Photo> source = new ArrayList<>();
    private final java.util.Map<LocalDate,List<Photo>> groups = new java.util.LinkedHashMap<>();
    private final java.util.Set<LocalDate> expanded = new HashSet<>();
    private final List<Long> selection;
    private final Consumer<Photo> open, toggle;
    private int photoCount;

    /** 保存列表需要的数据并启用稳定标识，刷新顺序后仍能定位到原来的卡片。 */
    LibraryGrid(RecyclerView grid, int columns, List<Long> selection, Consumer<Photo> open, Consumer<Photo> toggle) {
        this.selection = selection;
        this.open = open;
        this.toggle = toggle;
        setHasStableIds(true);
        setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        var layout = new GridLayoutManager(grid.getContext(), columns);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            /** 根据这一行的类型分配宽度，分组标题跨满网格，普通卡片只占一列。 */
            @Override public int getSpanSize(int position) {
                return position < 0 || position >= rows.size() || getItemViewType(position) == R.layout.library_day ? columns : 1;
            }
        });
        grid.setLayoutManager(layout);
        grid.setAdapter(this);
    }

    /** 返回照片条目数，排除日期分组行。 */
    int photoCount() { return photoCount; }

    /** 根据记录 ID 反查实际显示位置。 */
    int positionOf(long id) {
        for (Photo photo : source) if (photo.id() == id && expanded.add(photo.date())) { rebuild(); break; }
        for (int i = 0; i < rows.size(); i++) if (getItemId(i) == id) return i;
        return -1;
    }

    /** 用新一批结果替换界面原有记录。 */
    void replace(List<Photo> photos) {
        source.clear(); append(photos);
    }

    /** 按现有照片列表的末尾顺序添加本次选中项，让原有内容保持原顺序。 */
    void append(List<Photo> photos) {
        // MediaStore can change between offset pages. A stable ID must appear only once.
        var seen = new HashSet<Long>();
        for (Photo photo : source) seen.add(photo.id());
        for (Photo photo : photos) if (seen.add(photo.id())) source.add(photo);
        source.sort(java.util.Comparator.comparingLong(Photo::taken).reversed()
                .thenComparing(java.util.Comparator.comparingLong(Photo::id).reversed()));
        rebuild();
    }

    /** 从当前照片列表重新插入日期分组行，建立照片与列表位置的对应。 */
    private void rebuild() {
        rows.clear();
        groups.clear();
        LocalDate day = null;
        for (Photo photo : source) {
            LocalDate next = photo.date();
            groups.computeIfAbsent(next, key -> new ArrayList<>()).add(photo);
            if (!next.equals(day)) rows.add(new Row(next, null));
            if (expanded.contains(next)) rows.add(new Row(next, photo));
            day = next;
        }
        photoCount = source.size();
        notifyDataSetChanged();
    }

    /** 判断所选照片是否已全部收藏。 */
    boolean allStarred() {
        var ids = new HashSet<>(selection);
        for (Photo photo : source) {
            if (photo != null && !photo.favorite() && ids.contains(photo.id())) return false;
        }
        return true;
    }

    /** 通知列表刷新勾选状态。 */
    void selectionChanged() { notifyItemRangeChanged(0, rows.size(), "selection"); }

    /** 以 rows 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
    @Override public int getItemCount() { return rows.size(); }

    /** 按当前位置区分不同类型的行，决定应创建哪一种布局。 */
    @Override public int getItemViewType(int position) {
        return rows.get(position).photo() == null ? R.layout.library_day : R.layout.library_photo;
    }

    /** 给当前位置提供稳定标识，让列表重排时仍能识别原来的条目。 */
    @Override public long getItemId(int position) {
        Row row = rows.get(position);
        return row.photo() == null ? Long.MIN_VALUE / 2 + row.day().toEpochDay() : row.photo().id();
    }

    /** 加载 library_day.xml，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
    @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
        if (type == R.layout.library_day) {
            PhotoSleeve sleeve = new PhotoSleeve(parent.getContext());
            sleeve.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            return new RecyclerView.ViewHolder(sleeve) {};
        }
        View view = LayoutInflater.from(parent.getContext()).inflate(type, parent, false);
        return type == R.layout.library_day ? new RecyclerView.ViewHolder(view) {} : new Tile(view);
    }

    /** 取当前位置的照片重新填充复用的卡片，为本次内容绑定点击回调。短按与长按分别绑定，查看内容和管理操作共用同一张卡片。 */
    @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
        Row row = rows.get(position);
        if (holder instanceof Tile tile) {
            Photo photo = row.photo();
            PhotoGrid.show(tile.image, photo);
            tile.star.setVisibility(photo.favorite() ? View.VISIBLE : View.GONE);
            tile.itemView.setContentDescription(photo.name() + (photo.favorite() ? "，已珍藏" : ""));
            tile.itemView.setOnClickListener(v -> (selection.isEmpty() ? open : toggle).accept(photo));
            tile.itemView.setOnLongClickListener(v -> { toggle.accept(photo); return true; });
            mark(tile, photo);
        } else {
            LocalDate day = row.day();
            var photos = groups.get(day);
            ((PhotoSleeve)holder.itemView).bind(day.getYear()+"年"+day.getMonthValue()+"月"+day.getDayOfMonth()+"日", photos, expanded.contains(day));
            holder.itemView.setOnClickListener(v -> { if (!expanded.remove(day)) expanded.add(day); rebuild(); });
            holder.itemView.setOnLongClickListener(v -> { expanded.add(day); rebuild(); if (!photos.isEmpty()) toggle.accept(photos.get(0)); return true; });
        }
    }

    /** 识别局部更新的标记。能只重绑操作区时就复用原照片，其他情况走完整绑定。 */
    @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position, List<Object> payloads) {
        if (payloads.isEmpty()) onBindViewHolder(holder, position);
        else if (holder instanceof Tile tile && rows.get(position).photo() != null) mark(tile, rows.get(position).photo());
    }

    /** 读取这张照片在选择列表中的下标，同步勾选标志与序号。 */
    private void mark(Tile tile, Photo photo) {
        int index = selection.indexOf(photo.id());
        tile.check.setVisibility(index >= 0 ? View.VISIBLE : View.GONE);
        tile.check.setText(tile.itemView.getContext().getString(R.string.selection_number, index + 1));
        tile.image.setAlpha(index >= 0 ? .65f : 1f);
        tile.itemView.setSelected(index >= 0);
        tile.itemView.setStateDescription(index >= 0 ? "已选，第 " + (index + 1) + " 张" : null);
    }

    /** 解除 tile.image 的旧图请求，让这行可以绑定下一项。 */
    @Override public void onViewRecycled(RecyclerView.ViewHolder holder) {
        if (holder instanceof Tile tile) PhotoGrid.clear(tile.image);
        else if (holder.itemView instanceof PhotoSleeve sleeve) sleeve.clear();
    }

    private static final class Tile extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView check, star;
        /** 缓存 Tile 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        Tile(View view) {
            super(view);
            view.setClipToOutline(true);
            image = view.findViewById(R.id.photo);
            check = view.findViewById(R.id.photo_check);
            star = view.findViewById(R.id.star);
        }
    }
}
