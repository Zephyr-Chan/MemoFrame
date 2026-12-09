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
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

public final class PhotoGrid extends RecyclerView.Adapter<PhotoGrid.Holder> {
    private final List<Photo> rows = new ArrayList<>();
    private final Consumer<Photo> selected;
    private final Function<Photo, String> captions;

    public PhotoGrid(RecyclerView grid, int span, Consumer<Photo> selected, Function<Photo, String> captions) {
        this.selected = selected;
        this.captions = captions;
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
        holder.itemView.setOnClickListener(view -> selected.accept(photo));
    }

    @Override public void onViewRecycled(Holder holder) { Glide.with(holder.image).clear(holder.image); }

    public static ImageView largeImage(Context context) {
        ImageView view = new ImageView(context);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return view;
    }

    public static void show(ImageView view, Photo photo) {
        Uri uri = photo.uri(view.getContext().getFilesDir());
        view.setContentDescription(photo.name());
        var request = Glide.with(view).load(uri).placeholder(R.color.selected).error(R.color.selected);
        if (photo.privatePath() == null) request = request.diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true);
        request.into(view);
    }

    static final class Holder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView caption;
        Holder(View view) {
            super(view);
            image = view.findViewById(R.id.photo);
            caption = view.findViewById(R.id.caption);
        }
    }
}
