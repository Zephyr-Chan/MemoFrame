package com.memoframe.app.ui;

import android.graphics.Bitmap;
import android.view.GestureDetector;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import androidx.recyclerview.widget.RecyclerView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.bumptech.glide.signature.ObjectKey;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.List;

/** 将本轮照片绑定到逐张浏览页面，协调手势和卡片状态。 */
final class ReviewPager extends RecyclerView.Adapter<ReviewPager.Page> {
    private final RecallActivity host;
    private final List<Photo> photos;
    private boolean fullscreen;

    /** 初始化 ReviewPager，将宿主、照片集合保存在实例中。 */
    ReviewPager(RecallActivity host, List<Photo> photos) {
        this.host = host;
        this.photos = photos;
        setHasStableIds(true);
    }

    /** 切换大图模式并同步工具栏可见性。 */
    void fullscreen(RecyclerView list, boolean enabled) {
        fullscreen = enabled;
        for (int i = 0; i < list.getChildCount(); ++i) {
            ((Page) list.getChildViewHolder(list.getChildAt(i))).image.display(enabled);
        }
    }

    /** 列表项重新进入窗口时按当前展示状态恢复内容。 */
    @Override public void onViewAttachedToWindow(Page page) { page.image.display(fullscreen); }

    /** 合计列表中各部分的行数，让附加行也能参与布局与滚动。 */
    @Override public int getItemCount() { return photos.size() + 1; }
    /** 按记录自身的 ID 标识卡片，插入或排序后原来那条内容仍可被识别。 */
    @Override public long getItemId(int position) { return position == photos.size() ? -2 : photos.get(position).id(); }

    /** 加载 page_review.xml，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
    @Override public Page onCreateViewHolder(ViewGroup parent, int type) {
        return new Page(LayoutInflater.from(host).inflate(R.layout.page_review, parent, false));
    }

    /** 取当前位置的照片重新填充复用的卡片。 */
    @Override public void onBindViewHolder(Page page, int position) {
        page.image.display(fullscreen);
        Glide.with(host).clear(page.image);
        if (position >= photos.size()) {
            page.itemView.setVisibility(View.INVISIBLE);
            return;
        }
        page.itemView.setVisibility(View.VISIBLE);
        Photo item = photos.get(position);
        page.itemView.setContentDescription(item.name());
        Glide.with(host).asBitmap().load(item.uri(host.getFilesDir())).override(1600, 2000).fitCenter()
                .signature(new ObjectKey(item.id() + ":" + item.modified() + ":" + item.size()))
                .disallowHardwareConfig().diskCacheStrategy(DiskCacheStrategy.AUTOMATIC)
                .error(R.drawable.ic_library).into(new com.bumptech.glide.request.target.BitmapImageViewTarget(page.image) {
                    /** 将当前图片资源重新绑定到显示控件。 */
                    @Override protected void setResource(Bitmap bitmap) {
                        super.setResource(bitmap);
                        if (bitmap != null && host.at(item.id())) host.mood.update(bitmap);
                    }
                });
    }

    /** 解除 holder.image 的旧图请求，让这行可以绑定下一项。 */
    @Override public void onViewRecycled(Page holder) { PhotoGrid.clear(holder.image); }

    final class Page extends RecyclerView.ViewHolder {
        final ReviewPhoto image;
        private boolean pinched;
        private float scale;

        // The detector confirms a single tap only after ruling out double-tap, then calls performClick.
        /** 缓存 Page 这一行需要访问的子控件，后面绑定照片或数据时直接取用。 */
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        Page(View root) {
            super(root);
            image = root.findViewById(R.id.photo);
            image.setClipToOutline(true);
            root.setOnClickListener(v -> host.fullscreen());
            var taps = new GestureDetector(host, new GestureDetector.SimpleOnGestureListener() {
                /** 告诉手势识别器本次按下已接管，后续移动事件才会继续传来。 */
                @Override public boolean onDown(MotionEvent e) { return true; }
                /** 等系统排除双击后处理单击，防止一次双击还触发单击操作。 */
                @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                    if (!pinched && host.at(getItemId())) root.performClick();
                    return true;
                }
                /** 读取本次手势的两个方向位移，用于调整当前内容的位置。 */
                @Override public boolean onScroll(MotionEvent start, MotionEvent current, float dx, float dy) {
                    if (fullscreen && !pinched && Math.abs(dy) > Math.abs(dx) && image.pan(dy)) {
                        root.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return false;
                }
                /** 在识别为双击后按当前画面状态切换显示范围。 */
                @Override public boolean onDoubleTap(MotionEvent e) {
                    if (host.at(getItemId())) host.favorite(true);
                    return true;
                }
            });
            var pinch = new ScaleGestureDetector(host, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                /** 读取本次捏合的缩放变化量，围绕手势焦点更新画面。 */
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    scale *= detector.getScaleFactor();
                    return true;
                }
            });
            pinch.setQuickScaleEnabled(false);
            SwipeAway swipe = new SwipeAway();
            root.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    scale = 1;
                    pinched = false;
                }
                if (event.getPointerCount() > 1) {
                    pinched = true;
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                swipe.onTouch(v, event, !fullscreen && !pinched && host.at(getItemId()), host::remove);
                pinch.onTouchEvent(event);
                taps.onTouchEvent(event);
                if (event.getActionMasked() == MotionEvent.ACTION_UP && pinched && scale < .86f && host.at(getItemId())) {
                    host.day();
                }
                return true;
            });
        }
    }
}
