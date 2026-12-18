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

final class ReviewPager extends RecyclerView.Adapter<ReviewPager.Page> {
    private final RecallActivity host;
    private final List<Photo> photos;
    private boolean fullscreen;

    ReviewPager(RecallActivity host, List<Photo> photos) {
        this.host = host;
        this.photos = photos;
        setHasStableIds(true);
    }

    void fullscreen(RecyclerView list, boolean enabled) {
        fullscreen = enabled;
        for (int i = 0; i < list.getChildCount(); ++i) {
            ((Page) list.getChildViewHolder(list.getChildAt(i))).image.display(enabled);
        }
    }

    @Override public void onViewAttachedToWindow(Page page) { page.image.display(fullscreen); }

    @Override public int getItemCount() { return photos.size() + 1; }
    @Override public long getItemId(int position) { return position == photos.size() ? -2 : photos.get(position).id(); }

    @Override public Page onCreateViewHolder(ViewGroup parent, int type) {
        return new Page(LayoutInflater.from(host).inflate(R.layout.page_review, parent, false));
    }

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
                    @Override protected void setResource(Bitmap bitmap) {
                        super.setResource(bitmap);
                        if (bitmap != null && host.at(item.id())) host.mood.update(bitmap);
                    }
                });
    }

    @Override public void onViewRecycled(Page holder) { Glide.with(holder.image).clear(holder.image); }

    final class Page extends RecyclerView.ViewHolder {
        final ReviewPhoto image;
        private boolean pinched;
        private float scale;

        // The detector confirms a single tap only after ruling out double-tap, then calls performClick.
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        Page(View root) {
            super(root);
            image = root.findViewById(R.id.photo);
            image.setClipToOutline(true);
            root.setOnClickListener(v -> host.fullscreen());
            var taps = new GestureDetector(host, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                    if (!pinched && host.at(getItemId())) root.performClick();
                    return true;
                }
                @Override public boolean onScroll(MotionEvent start, MotionEvent current, float dx, float dy) {
                    if (fullscreen && !pinched && Math.abs(dy) > Math.abs(dx) && image.pan(dy)) {
                        root.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    return false;
                }
                @Override public boolean onDoubleTap(MotionEvent e) {
                    if (host.at(getItemId())) host.favorite(true);
                    return true;
                }
            });
            var pinch = new ScaleGestureDetector(host, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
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
