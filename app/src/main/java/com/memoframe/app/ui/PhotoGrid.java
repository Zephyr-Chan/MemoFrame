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

public final class PhotoGrid extends RecyclerView.Adapter<PhotoGrid.Holder> {
    private final List<Photo> rows = new ArrayList<>();
    private final Consumer<Photo> selected;
    private final Function<Photo, String> captions;
    private final Predicate<Photo> checked;

    public PhotoGrid(RecyclerView grid, int span, Consumer<Photo> selected, Function<Photo, String> captions) {
        this(grid, span, selected, captions, photo -> false);
    }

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

    public void replace(List<Photo> photos) {
        List<Photo> old = new ArrayList<>(rows);
        var changes = androidx.recyclerview.widget.DiffUtil.calculateDiff(new androidx.recyclerview.widget.DiffUtil.Callback() {
            @Override public int getOldListSize() { return old.size(); }
            @Override public int getNewListSize() { return photos.size(); }
            @Override public boolean areItemsTheSame(int before, int after) { return old.get(before).id() == photos.get(after).id(); }
            @Override public boolean areContentsTheSame(int before, int after) { return old.get(before).equals(photos.get(after)); }
        });
        rows.clear();
        rows.addAll(photos);
        changes.dispatchUpdatesTo(this);
    }

    public void append(List<Photo> photos) {
        int start = rows.size();
        rows.addAll(photos);
        notifyItemRangeInserted(start, photos.size());
    }

    public void move(int from, int to) {
        Photo photo = rows.remove(from);
        rows.add(to, photo);
        notifyItemMoved(from, to);
    }

    public List<Photo> order() { return new ArrayList<>(rows); }
    @Override public long getItemId(int position) { return rows.get(position).id(); }
    @Override public int getItemCount() { return rows.size(); }

    @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
        return new Holder(LayoutInflater.from(parent.getContext()).inflate(R.layout.cell_photo, parent, false));
    }

    @Override public void onBindViewHolder(Holder holder, int position) {
        Photo photo = rows.get(position);
        holder.caption.setText(captions.apply(photo));
        show(holder.image, photo);
        markSelection(holder, photo);
        holder.itemView.setOnClickListener(view -> selected.accept(photo));
    }

    public void updateSelection(Photo photo) {
        int position = rows.indexOf(photo);
        if (position >= 0) notifyItemChanged(position, "selection");
    }

    private void markSelection(Holder holder, Photo photo) {
        boolean selected = checked.test(photo);
        holder.check.setVisibility(selected ? View.VISIBLE : View.GONE);
        holder.itemView.setSelected(selected);
        holder.itemView.setStateDescription(selected ? holder.itemView.getContext().getString(R.string.photo_selection_selected) : null);
    }

    @Override public void onBindViewHolder(Holder holder, int position, List<Object> payloads) {
        if (payloads.isEmpty()) onBindViewHolder(holder, position);
        else markSelection(holder, rows.get(position));
    }
    @Override public void onViewRecycled(Holder holder) { PhotoGrid.clear(holder.image); }

    public static ImageView largeImage(Context context) {
        ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return view;
    }

    static void clear(View view) {
        Glide.with(view.getContext().getApplicationContext()).clear(view);
    }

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
        Holder(View view) {
            super(view);
            image = view.findViewById(R.id.photo);
            caption = view.findViewById(R.id.caption);
            check = view.findViewById(R.id.photo_check);
        }
    }
}
