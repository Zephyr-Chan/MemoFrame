package com.memoframe.app.ui;

import android.content.Context;
import android.net.Uri;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.signature.ObjectKey;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/** 将已选照片绑定为网格，支持增删与调整顺序。 */
public final class PhotoGrid extends RecyclerView.Adapter<PhotoGrid.Holder> {
    private final List<Photo> rows = new ArrayList<>();
    private final Consumer<Photo> selected;
    private final Function<Photo, String> captions;
    private final Predicate<Photo> checked;

    /** 把省略的参数补成默认值，再调用同类的完整构造方法。 */
    public PhotoGrid(RecyclerView grid, int span, Consumer<Photo> selected, Function<Photo, String> captions) {
        this(grid, span, selected, captions, photo -> false);
    }

    /** 保存列表需要的数据并启用稳定标识，刷新顺序后仍能定位到原来的卡片。 */
    public PhotoGrid(RecyclerView grid, int span, Consumer<Photo> selected, Function<Photo, String> captions,
                     Predicate<Photo> checked) {
        this.selected = selected;
        this.captions = captions;
        this.checked = checked;
        setHasStableIds(true);
        setStateRestorationPolicy(StateRestorationPolicy.PREVENT_WHEN_EMPTY);
        grid.setLayoutManager(new GridLayoutManager(grid.getContext(), span));
        grid.setAdapter(this);
    }

    /** 用本次选中的照片替换正在编辑的手账位置，刷新后确认封面与顺序。比较两批数据的标识和内容，只把发生变化的列表位置通知界面。 */
    public void replace(List<Photo> photos) {
        List<Photo> old = new ArrayList<>(rows);
        var changes = androidx.recyclerview.widget.DiffUtil.calculateDiff(new androidx.recyclerview.widget.DiffUtil.Callback() {
            /** 返回更新前的项目数，供 DiffUtil 限定旧列表的比较范围。 */
            @Override public int getOldListSize() { return old.size(); }
            /** 返回更新后的项目数，供 DiffUtil 限定新列表的比较范围。 */
            @Override public int getNewListSize() { return photos.size(); }
            /** 比较新旧位置的稳定标识，用来判断是否仍然是同一项。 */
            @Override public boolean areItemsTheSame(int before, int after) { return old.get(before).id() == photos.get(after).id(); }
            /** 比较同一条记录前后的可见内容，决定是否需要重新绑定。 */
            @Override public boolean areContentsTheSame(int before, int after) { return old.get(before).equals(photos.get(after)); }
        });
        rows.clear();
        rows.addAll(photos);
        changes.dispatchUpdatesTo(this);
    }

    /** 在现有内容末尾追加数据。 */
    public void append(List<Photo> photos) {
        int start = rows.size();
        rows.addAll(photos);
        notifyItemRangeInserted(start, photos.size());
    }

    /** 按拖动起点和终点移动选片记录，预览和导出都按新顺序读取。 */
    public void move(int from, int to) {
        Photo photo = rows.remove(from);
        rows.add(to, photo);
        notifyItemMoved(from, to);
    }

    /** 按当前显示顺序返回照片标识。 */
    public List<Photo> order() { return new ArrayList<>(rows); }
    /** 按记录自身的 ID 标识卡片，插入或排序后原来那条内容仍可被识别。 */
    @Override public long getItemId(int position) { return rows.get(position).id(); }
    /** 以 rows 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
    @Override public int getItemCount() { return rows.size(); }

    /** 加载 cell_photo.xml，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
    @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_photo, parent, false));
    }

    /** 取当前位置的照片重新填充复用的卡片，为本次内容绑定点击回调。 */
    @Override public void onBindViewHolder(Holder holder, int position) {
        Photo photo = rows.get(position);
        holder.caption.setText(captions.apply(photo));
        show(holder.image, photo);
        markSelection(holder, photo);
        holder.itemView.setOnClickListener(view -> selected.accept(photo));
    }

    /** 对照已选项目数同步标题和可执行操作，空选择时退出批量状态。 */
    public void updateSelection(Photo photo) {
        int position = rows.indexOf(photo);
        if (position >= 0) notifyItemChanged(position, "selection");
    }

    /** 把当前选中状态反映到照片卡片。 */
    private void markSelection(Holder holder, Photo photo) {
        boolean selected = checked.test(photo);
        holder.check.setVisibility(selected ? View.VISIBLE : View.GONE);
        holder.itemView.setSelected(selected);
        holder.itemView.setStateDescription(selected ? holder.itemView.getContext().getString(R.string.photo_selection_selected) : null);
    }

    /** 识别局部更新的标记。能只重绑操作区时就复用原照片，其他情况走完整绑定。 */
    @Override public void onBindViewHolder(Holder holder, int position, List<Object> payloads) {
        if (payloads.isEmpty()) onBindViewHolder(holder, position);
        else markSelection(holder, rows.get(position));
    }
    /** 解除 holder.image 的旧图请求，让这行可以绑定下一项。 */
    @Override public void onViewRecycled(Holder holder) { PhotoGrid.clear(holder.image); }

    /** 为详情准备保留照片比例的大图。 */
    public static ImageView largeImage(Context context) {
        ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return view;
    }

    /** 取消控件上一次绑定的图片请求，防止旧缩略图写回已复用的卡片，具体执行交给 with。 */
    static void clear(View view) {
        Glide.with(view.getContext().getApplicationContext()).clear(view);
    }

    /** 把照片绑定到当前网格的图片控件，按本次内容覆盖旧缩略图。 */
    public static void show(ImageView view, Photo photo) {
        Uri uri = photo.uri(view.getContext().getFilesDir());
        view.setContentDescription(photo.name());
        var request = Glide.with(view).load(uri)
                .signature(new ObjectKey(photo.id() + ":" + photo.modified() + ":" + photo.size()))
                .placeholder(R.color.selected).error(R.color.selected);
        request.into(view);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView caption, check;
        /** 缓存 Holder 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        Holder(View view) {
            super(view);
            image = view.findViewById(R.id.photo);
            caption = view.findViewById(R.id.caption);
            check = view.findViewById(R.id.photo_check);
        }
    }
}
