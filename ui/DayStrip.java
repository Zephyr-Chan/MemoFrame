package com.memoframe.app.ui;

import android.app.Dialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.List;
import java.util.function.Consumer;

final class DayStrip extends Dialog {
    private final List<Photo> items;
    private final int start;
    private final RecyclerView grid;
    private final TextView date;
    private final SeekBar seek;
    private final GridLayoutManager layout;
    private final Consumer<Photo> open;

    DayStrip(RecallActivity host, List<Photo> items, Photo anchor, Consumer<Photo> open) {
        super(host, android.R.style.Theme_Material_NoActionBar);
        this.items = items;
        this.open = open;
        start = items.indexOf(anchor);
        setContentView(R.layout.dialog_day);
        MainActivity.inset(findViewById(R.id.root));
        date = findViewById(R.id.day_title);
        seek = findViewById(R.id.day_seek);
        grid = findViewById(R.id.day_grid);
        layout = new GridLayoutManager(host, items.size() > 5 ? 3 : 2, RecyclerView.HORIZONTAL, false);
        grid.setLayoutManager(layout);
        grid.setAdapter(new StripAdapter());
        findViewById(R.id.day_anchor).setOnClickListener(v -> move(start));
        findViewById(R.id.day_close).setOnClickListener(v -> dismiss());
        findViewById(R.id.day_zoom).setOnClickListener(v -> {
            int at = current();
            layout.setSpanCount(layout.getSpanCount() == 3 ? 2 : 3);
            grid.setAdapter(new StripAdapter());
            grid.post(() -> move(at));
        });
        seek.setMax(items.size() - 1);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar v, int index, boolean touch) { if (touch) move(index); }
            @Override public void onStartTrackingTouch(SeekBar v) {}
            @Override public void onStopTrackingTouch(SeekBar v) {}
        });
        grid.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override public void onScrolled(RecyclerView view, int dx, int dy) {
                if (seek.isPressed() || dx == 0) return;
                int at = current();
                date.setText(RecallActivity.date(items.get(at)));
                seek.setProgress(at);
            }
        });
        grid.post(() -> move(start));
    }

    private int current() {
        View middle = grid.findChildViewUnder(grid.getWidth() / 2f, grid.getHeight() * .46f);
        return Math.max(0, middle == null ? layout.findFirstVisibleItemPosition() : grid.getChildAdapterPosition(middle));
    }

    private void move(int index) {
        int at = Math.max(0, Math.min(index, items.size() - 1));
        layout.scrollToPositionWithOffset(at, grid.getWidth() / 4);
        date.setText(RecallActivity.date(items.get(at)));
        seek.setProgress(at);
    }

    private final class StripAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        @Override public int getItemCount() { return items.size(); }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int type) {
            ImageView image = new ImageView(getContext());
            int spacing = Math.round(getContext().getResources().getDisplayMetrics().density * 2);
            int width = Math.max(1, parent.getWidth() / 2);
            var params = new RecyclerView.LayoutParams(width - spacing * 2, ViewGroup.LayoutParams.MATCH_PARENT);
            params.setMargins(spacing, spacing, spacing, spacing);
            image.setLayoutParams(params);
            image.setBackgroundResource(R.drawable.matte);
            image.setClipToOutline(true);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            return new RecyclerView.ViewHolder(image) {};
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            ImageView image = (ImageView) holder.itemView;
            Photo item = items.get(position);
            PhotoGrid.show(image, item);
            image.setContentDescription(RecallActivity.date(item) + "，" + item.name());
            image.setForeground(position == start ? getContext().getDrawable(R.drawable.photo_rim) : null);
            image.setOnClickListener(v -> { dismiss(); open.accept(item); });
        }
        @Override public void onViewRecycled(RecyclerView.ViewHolder holder) {
            Glide.with(holder.itemView).clear(holder.itemView);
        }
    }
}
