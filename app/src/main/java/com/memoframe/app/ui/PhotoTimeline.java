package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** 按日期和事件绑定预览照片，回收时清除旧图。
 * A reusable month rail and photo cards for memory and trip feeds. */
final class PhotoTimeline<T> extends RecyclerView {
    record Entry<T>(YearMonth month, String title, String meta, String place, List<Photo> photos, T value) {}
    private final Feed adapter;

    /** 调用父类初始化视图，再设置本控件显示或接收手势所需的初始状态。 */
    PhotoTimeline(Context context, Consumer<T> open) {
        super(context);
        setLayoutManager(new LinearLayoutManager(context));
        setItemAnimator(null);
        setClipToPadding(false);
        setPadding(0, dp(4), 0, dp(18));
        adapter = new Feed(open);
        setAdapter(adapter);
    }

    /** 用新一批结果替换界面原有记录。 */
    void replace(List<Entry<T>> cards) {
        adapter.cards = cards;
        adapter.notifyDataSetChanged();
    }

    private final class Feed extends Adapter<Holder> {
        private List<Entry<T>> cards = List.of();
        private final Consumer<T> open;
        /** 初始化 Feed，将open保存在实例中。 */
        Feed(Consumer<T> open) { this.open = open; }

        /** 为按日期和事件绑定预览照片创建列表行，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public Holder onCreateViewHolder(ViewGroup parent, int type) {
            LinearLayout row = new LinearLayout(getContext());
            row.setLayoutParams(new RecyclerView.LayoutParams(-1, -2));
            row.setOrientation(LinearLayout.HORIZONTAL);
            Rail rail = new Rail(getContext());
            row.addView(rail, new LinearLayout.LayoutParams(dp(34), -1));
            LinearLayout panel = new LinearLayout(getContext());
            panel.setOrientation(LinearLayout.VERTICAL);
            panel.setPadding(dp(10), dp(10), dp(10), dp(10));
            panel.setBackgroundResource(R.drawable.timeline_card);
            UiMotion.press(panel);
            LinearLayout.LayoutParams card = new LinearLayout.LayoutParams(0, -2, 1);
            card.bottomMargin = dp(12);
            card.rightMargin = dp(3);
            row.addView(panel, card);
            TextView title = label(17, R.color.timeline_ink, true);
            title.setMaxLines(2);
            title.setEllipsize(TextUtils.TruncateAt.END);
            panel.addView(title);
            TextView meta = label(13, R.color.timeline_muted, false);
            LinearLayout.LayoutParams metaParams = new LinearLayout.LayoutParams(-1, -2);
            metaParams.topMargin = dp(3);
            panel.addView(meta, metaParams);
            LinearLayout mosaic = new LinearLayout(getContext());
            mosaic.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams photos = new LinearLayout.LayoutParams(-1, dp(138));
            photos.topMargin = dp(10);
            panel.addView(mosaic, photos);
            TextView place = label(13, R.color.timeline_accent, false);
            LinearLayout.LayoutParams placeParams = new LinearLayout.LayoutParams(-1, -2);
            placeParams.topMargin = dp(8);
            panel.addView(place, placeParams);
            return new Holder(row, rail, panel, title, meta, mosaic, place);
        }

        /** 取当前位置的照片重新填充复用的卡片，为本次内容绑定点击回调。 */
        @Override public void onBindViewHolder(Holder holder, int position) {
            clearPhotos(holder);
            Entry<T> card = cards.get(position);
            YearMonth month = card.month();
            boolean first = position == 0 || !month.equals(cards.get(position - 1).month());
            holder.rail.bind(month, first);
            holder.title.setText(card.title());
            holder.meta.setText(card.meta());
            String placeName = com.memoframe.app.media.PlaceNames.readable(card.place());
            holder.place.setText(placeName.isBlank() ? "" : "⌖  " + placeName);
            holder.place.setVisibility(placeName.isBlank() ? View.GONE : View.VISIBLE);
            List<Photo> photos = card.photos();
            holder.mosaic.setVisibility(photos.isEmpty() ? View.GONE : View.VISIBLE);
            if (!photos.isEmpty()) {
                LinearLayout.LayoutParams main = new LinearLayout.LayoutParams(0, -1, photos.size() == 1 ? 1 : 2.25f);
                if (photos.size() > 1) main.rightMargin = dp(5);
                holder.mosaic.addView(image(holder, photos.get(0)), main);
                if (photos.size() > 1) {
                    LinearLayout side = new LinearLayout(getContext());
                    side.setOrientation(LinearLayout.VERTICAL);
                    holder.mosaic.addView(side, new LinearLayout.LayoutParams(0, -1, 1));
                    for (int i = 1; i < photos.size(); i++) {
                        LinearLayout.LayoutParams small = new LinearLayout.LayoutParams(-1, 0, 1);
                        if (i == 1 && photos.size() == 3) small.bottomMargin = dp(5);
                        side.addView(image(holder, photos.get(i)), small);
                    }
                }
            }
            holder.panel.setOnClickListener(v -> open.accept(card.value()));
        }

        /** 以 cards 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
        @Override public int getItemCount() { return cards.size(); }
        /** 回收整组时间线预览时，把该组的每张照片都交给清理入口。 */
        @Override public void onViewRecycled(Holder holder) { clearPhotos(holder); }
    }

    /** 从当前照片集合读取列表展示所需的封面，减少逐项取图。 */
    static List<Photo> previews(Photo cover, List<Photo> others) {
        List<Photo> photos = new ArrayList<>();
        if (cover != null && cover.available()) photos.add(cover);
        for (Photo photo : others) {
            if (photos.size() == 3) break;
            if (photo.available() && photos.stream().noneMatch(p -> p.id() == photo.id())) photos.add(photo);
        }
        return List.copyOf(photos);
    }

    /** 给时间线预览绑定本次照片和点击目标，按容器留出的空间生成缩略图。 */
    private ImageView image(Holder holder, Photo photo) {
        ImageView image = new ImageView(getContext());
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackgroundResource(R.drawable.timeline_photo);
        image.setClipToOutline(true);
        image.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        PhotoGrid.show(image, photo);
        holder.images.add(image);
        return image;
    }

    /** 回收旧预览图的加载任务。 */
    private void clearPhotos(Holder holder) {
        for (ImageView image : holder.images) PhotoGrid.clear(image);
        holder.images.clear();
        holder.mosaic.removeAllViews();
    }

    /** 创建文字控件并设置字号、文字颜色、字重，返回给上层排版。 */
    private TextView label(int size, int color, boolean medium) {
        TextView label = new TextView(getContext());
        label.setTextSize(size);
        label.setTextColor(getContext().getColor(color));
        if (medium) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return label;
    }

    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }

    private final class Holder extends ViewHolder {
        final Rail rail;
        final LinearLayout panel, mosaic;
        final TextView title, meta, place;
        final List<ImageView> images = new ArrayList<>();
        /** 保存列表行的控件和操作入口，数据变化时复用这行的视图。 */
        Holder(View row, Rail rail, LinearLayout panel, TextView title, TextView meta, LinearLayout mosaic, TextView place) {
            super(row);
            this.rail = rail;
            this.panel = panel;
            this.title = title;
            this.meta = meta;
            this.mosaic = mosaic;
            this.place = place;
        }
    }

    private final class Rail extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private YearMonth month;
        private boolean first;
        /** 将上下文和布局参数传给父控件，沿用 Android 默认的创建流程。 */
        Rail(Context context) { super(context); }
        /** 将当前数据绑定到目标对象，调用 invalidate 让系统安排重绘。 */
        void bind(YearMonth value, boolean start) { month = value; first = start; invalidate(); }
        /** 在画布上按先后次序绘制线段、圆点、圆角区、标签。 */
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float x = getWidth() / 2f;
            paint.setColor(getContext().getColor(R.color.timeline_line));
            paint.setStrokeWidth(dp(2));
            canvas.drawLine(x, 0, x, getHeight(), paint);
            if (!first || month == null) return;
            paint.setColor(getContext().getColor(R.color.timeline_accent));
            canvas.drawCircle(x, dp(17), dp(5), paint);
            paint.setColor(getContext().getColor(R.color.timeline_paper));
            canvas.drawRoundRect(dp(2), dp(28), getWidth() - dp(2), dp(65), dp(10), dp(10), paint);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setColor(getContext().getColor(R.color.timeline_ink));
            paint.setTextSize(dp(13));
            canvas.drawText(month.getMonthValue() + "月", x, dp(44), paint);
            paint.setColor(getContext().getColor(R.color.timeline_muted));
            paint.setTextSize(dp(10));
            canvas.drawText(Integer.toString(month.getYear()), x, dp(58), paint);
        }
    }
}
