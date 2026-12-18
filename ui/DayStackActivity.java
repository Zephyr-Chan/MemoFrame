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
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.ui.MediaActivity;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** A day-centered stack. Vertical movement changes dates; horizontal movement browses one day's photos. */
public final class DayStackActivity extends AppCompatActivity {
    private final List<Day> days = new ArrayList<>();
    private final List<Removal> removed = new ArrayList<>();
    private Stores stores;
    private DaysAdapter adapter;
    private TextView subtitle, undo;
    private boolean busy;

    static android.content.Intent open(android.content.Context context, long anchor) {
        return new android.content.Intent(context, DayStackActivity.class).putExtra("anchor", anchor);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        stores = Stores.get(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        LinearLayout root = column();
        root.setBackgroundColor(Color.BLACK);
        MainActivity.inset(root);
        var bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(14), dp(8), dp(18), dp(8));
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_back);
        back.setColorFilter(Color.WHITE);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setContentDescription(getString(R.string.back));
        header.addView(back, new LinearLayout.LayoutParams(dp(48), dp(48)));
        back.setOnClickListener(v -> finish());
        LinearLayout titles = column();
        TextView title = label("回到那天", 21, Color.WHITE, true);
        subtitle = label("前后 3 天 · 双栏照片 · 上滑单张整理", 12, 0xffc7cfdd, false);
        titles.addView(title);
        titles.addView(subtitle);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(0, -2, 1);
        titleParams.leftMargin = dp(8);
        header.addView(titles, titleParams);
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));

        RecyclerView list = new RecyclerView(this);
        GridLayoutManager layout = new GridLayoutManager(this, 2);
        layout.setSpanSizeLookup(new GridLayoutManager.SpanSizeLookup() {
            @Override public int getSpanSize(int position) { return adapter.getItemViewType(position) == 0 ? 2 : 1; }
        });
        list.setLayoutManager(layout);
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, dp(18));
        adapter = new DaysAdapter();
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(dp(16), dp(9), dp(16), dp(12));
        footer.setBackgroundColor(0xff151d2a);
        undo = label("撤销", 14, Color.WHITE, true);
        undo.setGravity(Gravity.CENTER);
        undo.setPadding(dp(18), dp(12), dp(18), dp(12));
        undo.setBackground(round(0xff273243, 18));
        undo.setOnClickListener(v -> undo());
        TextView queue = label("待清理列表", 14, Color.WHITE, true);
        queue.setGravity(Gravity.CENTER);
        queue.setPadding(dp(18), dp(12), dp(18), dp(12));
        queue.setBackground(round(0xff345bce, 18));
        queue.setOnClickListener(v -> startActivity(MediaActivity.open(this, "trash")));
        footer.addView(undo);
        View space = new View(this);
        footer.addView(space, new LinearLayout.LayoutParams(0, 1, 1));
        footer.addView(queue);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        long anchorId = getIntent().getLongExtra("anchor", -1);
        run(() -> {
            Photo anchor = stores.media.photo(anchorId);
            return anchor == null ? new DayData(null, List.of(), -1) : new DayData(anchor,
                    stores.review.nearbyDays(anchor), anchor.id());
        }, data -> showDays(data, list), error -> {
            Toast.makeText(this, ToolActivity.errorMessage(error), Toast.LENGTH_LONG).show();
            finish();
        });
    }

    private void showDays(DayData data, RecyclerView list) {
        if (data.anchor() == null) {
            Toast.makeText(this, "找不到这张照片", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Map<LocalDate, List<Photo>> grouped = new TreeMap<>();
        for (Photo photo : data.photos()) {
            long offset = ChronoUnit.DAYS.between(data.anchor().date(), photo.date());
            if (offset < -3 || offset > 3) continue;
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
        subtitle.setText("前后 3 天 · " + days.size() + " 个日期 · 上滑整理照片");
        int at = adapter.positionOf(days.get(selected));
        list.post(() -> list.scrollToPosition(at));
        updateUndo();
    }

    private void remove(Day day, Photo photo, PhotoAdapter photoAdapter) {
        int position = day.photos.indexOf(photo);
        if (busy || position < 0) return;
        busy = true;
        run(() -> "MEDIASTORE".equals(photo.kind()) ? stores.media.review(photo.id(), "trash") : null, state -> {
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
            Toast.makeText(this, ToolActivity.errorMessage(error), Toast.LENGTH_LONG).show();
        });
    }

    private void undo() {
        if (busy || removed.isEmpty()) return;
        Removal item = removed.get(removed.size() - 1);
        busy = true;
        run(() -> {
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
            Toast.makeText(this, ToolActivity.errorMessage(error), Toast.LENGTH_LONG).show();
        });
    }

    private void updateUndo() {
        undo.setText(removed.isEmpty() ? "撤销" : "撤销上滑 · " + removed.size());
        undo.setAlpha(removed.isEmpty() ? .5f : 1f);
        undo.setEnabled(!removed.isEmpty() && !busy);
    }

    private <T> void run(Callable<T> task, Consumer<T> done) { run(task, done, error -> {}); }
    private <T> void run(Callable<T> task, Consumer<T> done, Consumer<Exception> failed) {
        stores.io.execute(() -> {
            try {
                T result = task.call();
                runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) done.accept(result); });
            } catch (Exception error) {
                runOnUiThread(() -> { if (!isFinishing() && !isDestroyed()) failed.accept(error); });
            }
        });
    }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private TextView label(String text, int size, int color, boolean medium) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (medium) view.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return view;
    }

    private GradientDrawable round(int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        return shape;
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private record Cell(Day day, int photo) {}
    private final class DaysAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final List<Cell> cells = new ArrayList<>();
        void refresh() {
            cells.clear();
            for (Day day: days) {
                cells.add(new Cell(day,-1));
                for(int i=0;i<day.photos.size();i++) cells.add(new Cell(day,i));
            }
            notifyDataSetChanged();
        }
        int positionOf(Day day) {
            for(int i=0;i<cells.size();i++) if(cells.get(i).day()==day) return i;
            return 0;
        }
        @Override public int getItemViewType(int position) { return cells.get(position).photo()<0?0:1; }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent,int type) {
            if(type==1) return new PhotoAdapter(null).onCreateViewHolder(parent,type);
            TextView heading=label("",18,Color.WHITE,true);
            heading.setPadding(dp(16),dp(22),dp(16),dp(12));
            heading.setLayoutParams(new RecyclerView.LayoutParams(-1,-2));
            return new RecyclerView.ViewHolder(heading) {};
        }
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder,int position) {
            Cell cell=cells.get(position);
            if(cell.photo()<0) ((TextView)holder.itemView).setText(RecallActivity.dateLabel(cell.day().date)
                    +"  ·  "+cell.day().photos.size()+" 张"+(cell.day().anchor>=0?"  ·  这一天":""));
            else cell.day().photoAdapter.onBindViewHolder((PhotoHolder)holder,cell.photo());
        }
        @Override public int getItemCount() {return cells.size();}
        @Override public void onViewRecycled(RecyclerView.ViewHolder holder) {
            if(holder instanceof PhotoHolder photo) Glide.with(photo.image).clear(photo.image);
        }
    }

    private final class PhotoAdapter extends RecyclerView.Adapter<PhotoHolder> {
        final Day day;
        PhotoAdapter(Day day) { this.day = day; setHasStableIds(true); }
        @Override public long getItemId(int position) { return day.photos.get(position).id(); }
        @Override public PhotoHolder onCreateViewHolder(ViewGroup parent, int type) {
            FrameLayout frame = new FrameLayout(DayStackActivity.this);
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(-1, dp(190));
            params.setMargins(dp(3), dp(3), dp(3), dp(3));
            frame.setLayoutParams(params);
            frame.setBackground(round(Color.WHITE, 18));
            frame.setPadding(dp(5),dp(5),dp(5),dp(18));
            frame.setClipToOutline(true);
            ImageView image = new ImageView(DayStackActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            frame.addView(image, new FrameLayout.LayoutParams(-1, -1));
            TextView name = label("", 10, 0xff70747b, false);
            name.setPadding(0, 0, 0, 0);
            name.setGravity(Gravity.CENTER);
            FrameLayout.LayoutParams overlay = new FrameLayout.LayoutParams(-1, dp(18), Gravity.BOTTOM);
            overlay.bottomMargin = -dp(18);
            frame.addView(name, overlay);
            return new PhotoHolder(frame, image, name);
        }
        @Override public void onBindViewHolder(PhotoHolder holder, int position) {
            Photo photo = day.photos.get(position);
            PhotoGrid.show(holder.image, photo);
            holder.name.setText(photo.date().toString());
            holder.image.setOnTouchListener(new PhotoSwipeTouch(holder.image,
                    () -> startActivity(new android.content.Intent(DayStackActivity.this, GalleryActivity.class)
                            .putExtra("ids", day.photos.stream().mapToLong(Photo::id).toArray())
                            .putExtra("photo", photo.id())),
                    () -> remove(day, photo, this)));
        }
        @Override public int getItemCount() { return day.photos.size(); }
        @Override public void onViewRecycled(PhotoHolder holder) { Glide.with(holder.image).clear(holder.image); }
    }

    private static final class PhotoHolder extends RecyclerView.ViewHolder {
        final ImageView image;
        final TextView name;
        PhotoHolder(View view, ImageView image, TextView name) { super(view); this.image = image; this.name = name; }
    }

    private final class Day {
        final LocalDate date;
        final List<Photo> photos;
        final PhotoAdapter photoAdapter;
        long anchor = -1;
        Day(LocalDate date, List<Photo> photos) {
            this.date = date;
            this.photos = new ArrayList<>(photos);
            photoAdapter = new PhotoAdapter(this);
        }
    }
    private record DayData(Photo anchor, List<Photo> photos, long anchorId) {}
    private record Removal(Day day, Photo photo, int index, com.memoframe.app.media.MediaLibrary.ReviewState state) {}
}
