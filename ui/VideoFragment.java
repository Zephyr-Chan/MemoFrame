package com.memoframe.app.ui;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.PickVisualMediaRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.VideoStore;
import com.memoframe.app.media.VideoStore.Clip;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public final class VideoFragment extends Fragment {
    private final List<Clip> items = new ArrayList<>();
    private final androidx.activity.result.ActivityResultLauncher<String[]> permissions =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                if (!this.stores.videos.allowed()) message("未授权扫描，可单独选择视频");
                choose("all");
            });
    private final androidx.activity.result.ActivityResultLauncher<PickVisualMediaRequest> picker =
            registerForActivityResult(new ActivityResultContracts.PickMultipleVisualMedia(50), this::picked);
    private VideoPlayback player;
    private ViewPager2 pager;
    private Stores stores;
    private TextView filter, name;
    private ImageButton heart;
    private View blank, controls, footer, share, delete;
    private String scope;
    private int generation;
    private long currentId;
    private boolean loading;
    private CancellationSignal scan;
    private final Handler idleHandler = new Handler(Looper.getMainLooper());
    private long endedVideo = -1;
    private final Runnable advanceAfterIdle = () -> {
        if (endedVideo < 0 || currentId != endedVideo || player == null || !player.finished()
                || pager == null || pager.getScrollState() != ViewPager2.SCROLL_STATE_IDLE) return;
        endedVideo = -1;
        int next = pager.getCurrentItem() + 1;
        if (next < items.size()) pager.setCurrentItem(next, true);
    };
    private final String[] keys = {"all","favorites","demo"};
    private final String[] labels = {"我的视频","珍藏视频","演示视频"};

    public VideoFragment() { super(R.layout.fragment_video); }

    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        root.findViewById(R.id.video_home).setOnClickListener(v -> ((ReviewHubFragment)requireParentFragment()).show(false));
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),new androidx.activity.OnBackPressedCallback(true){
            @Override public void handleOnBackPressed(){((ReviewHubFragment)requireParentFragment()).show(false);}
        });
        scope = stores.preferences.getString("video_scope","all");
        currentId = saved == null ? stores.preferences.getLong("video_id_"+scope,-1) : saved.getLong("id",-1);
        player = new VideoPlayback(root, id -> stores.io.execute(() -> stores.videos.seen(id)),
                this::completed, this::interaction);
        filter = root.findViewById(R.id.video_filter);
        name = root.findViewById(R.id.video_caption);
        blank = root.findViewById(R.id.video_blank);
        controls = root.findViewById(R.id.video_controls);
        footer = root.findViewById(R.id.video_footer);
        heart = root.findViewById(R.id.video_heart);
        share = root.findViewById(R.id.video_share);
        delete = root.findViewById(R.id.video_remove);
        pager = root.findViewById(R.id.video_pager);
        pager.setOrientation(ViewPager2.ORIENTATION_VERTICAL);
        pager.setOffscreenPageLimit(1);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override public void onPageSelected(int at) {
                if (loading || at >= items.size()) return;
                cancelAutoNext();
                if (currentId != items.get(at).id()) player.release();
                bind(at);
                pager.post(VideoFragment.this::play);
            }
            @Override public void onPageScrollStateChanged(int state) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) interaction();
                if (state == ViewPager2.SCROLL_STATE_IDLE) play();
            }
        });
        root.findViewById(R.id.video_pick).setOnClickListener(v -> pick());
        root.findViewById(R.id.video_scan).setOnClickListener(v -> scan());
        root.findViewById(R.id.video_demo).setOnClickListener(v -> choose("demo"));
        root.findViewById(R.id.video_stats).setOnClickListener(v -> startActivity(new Intent(requireContext(),StatsActivity.class)));
        root.findViewById(R.id.video_add).setOnClickListener(v -> ChoiceSheet.show(requireContext(),"视频选项",
                new String[]{"选择视频","扫描本机视频","查看视频待清理",
                        stores.preferences.getBoolean("video_random",false) ? "切换为顺序播放" : "切换为随机播放"},-1,i -> {
                    if (i==0) pick();
                    else if (i==1) scan();
                    else if (i==2) startActivity(new Intent(requireContext(),VideoQueueActivity.class));
                    else {
                        boolean random = !stores.preferences.getBoolean("video_random",false);
                        stores.preferences.edit().putBoolean("video_random",random).apply();
                        currentId = -1;
                        load(false);
                        message(random ? "已切换为随机播放" : "已切换为顺序播放");
                    }
                }));
        filter.setOnClickListener(v -> ChoiceSheet.show(requireContext(),"视频来源",labels,
                java.util.Arrays.asList(keys).indexOf(scope),i -> choose(keys[i])));
        heart.setOnClickListener(v -> {
            interaction();
            Clip target = current();
            if (target == null) return;
            boolean liked = !target.favorite();
            heart.setEnabled(false);
            task(() -> { stores.videos.favorite(target.id(),liked); return liked; }, favorite -> {
                heart.setEnabled(true);
                int at = items.indexOf(target);
                if (at < 0) return;
                items.set(at,new Clip(target.id(),target.uri(),target.source(),target.name(),target.duration(),
                        target.size(),target.captured(),favorite));
                if (currentId == target.id()) {
                    like(favorite);
                    heart.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
                }
            });
        });
        share.setOnClickListener(v -> {
            interaction();
            Clip item = current();
            if (item == null || item.demo()) return;
            try {
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("video/*")
                        .putExtra(Intent.EXTRA_STREAM,item.uri()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),"分享视频"));
            } catch (RuntimeException e) { message("暂时无法分享这段视频"); }
        });
        delete.setOnClickListener(v -> {
            interaction();
            Clip item = current();
            if (item == null || !item.system()) return;
            if (item.favorite()) { message("珍藏视频受保护"); return; }
            int at = pager.getCurrentItem();
            task(() -> { stores.videos.mark(item.id(),true); return true; }, ok -> {
                message("已加入视频待清理，点右上角加号可撤销");
                currentId = items.size()<2 ? -1 : items.get(at+1<items.size()?at+1:at-1).id();
                load(false);
            });
        });
    }

    private void pick() {
        picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE).build());
    }

    private void picked(List<Uri> result) {
        if (result.isEmpty()) return;
        task(() -> stores.videos.pick(result), n -> {
            if (n == 0) { message("所选视频暂时无法访问"); return; }
            stores.preferences.edit().remove("video_id_all").apply();
            choose("all");
        });
    }

    private void scan() {
        stores.preferences.edit().putBoolean("video_scan",true).apply();
        if (stores.videos.allowed() && android.os.Build.VERSION.SDK_INT < 34) choose("all");
        else permissions.launch(VideoStore.permissions());
    }

    private void choose(String key) {
        scope = key;
        currentId = stores.preferences.getLong("video_id_"+key,-1);
        stores.preferences.edit().putString("video_scope",key).apply();
        load(true);
    }

    @Override public void onResume() { super.onResume(); load(true); }
    @Override public void onPause() { cancelAutoNext(); player.release(); super.onPause(); }
    @Override public void onSaveInstanceState(Bundle out) {
        out.putLong("id",currentId);
        super.onSaveInstanceState(out);
    }
    @Override public void onDestroyView() {
        generation++;
        cancelAutoNext();
        if (scan != null) scan.cancel();
        player.release();
        pager.setAdapter(null);
        super.onDestroyView();
    }

    private void load(boolean refresh) {
        int expected = ++generation;
        player.release();
        if (scan != null) scan.cancel();
        CancellationSignal signal = scan = new CancellationSignal();
        String key = scope;
        loading = true;
        pager.setVisibility(View.INVISIBLE);
        blank.setVisibility(View.GONE);
        controls.setVisibility(View.GONE);
        footer.setVisibility(View.GONE);
        filter.setText(labels[Math.max(0,java.util.Arrays.asList(keys).indexOf(key))]);
        task(() -> {
            if ("demo".equals(key)) stores.videos.demos();
            else if (refresh) {
                stores.refreshVideoIndexIfNeeded(signal,false);
            }
            var clips=stores.videos.feed(key);
            var range=com.memoframe.app.revisit.ReviewRange.parse(stores.preferences.getString("review_start",""),stores.preferences.getString("review_end",""));
            if(range.start()!=null)clips.removeIf(clip->clip.captured()<range.fromMillis()||clip.captured()>=range.untilMillis());
            return clips;
        }, clips -> {
            if (generation != expected) return;
            if (stores.preferences.getBoolean("video_random",false)) java.util.Collections.shuffle(clips);
            items.clear();
            items.addAll(clips);
            int at = 0;
            for (int i=0;i<items.size();i++) if (items.get(i).id() == currentId) at = i;
            pager.setAdapter(new Pages());
            loading = false;
            if (items.isEmpty()) {
                blank.setVisibility(View.VISIBLE);
                ((TextView)blank.findViewById(R.id.video_prompt)).setText("all".equals(key) ?
                        R.string.video_first : R.string.video_picker_tip);
                return;
            }
            pager.setVisibility(View.VISIBLE);
            controls.setVisibility(View.VISIBLE);
            footer.setVisibility(View.VISIBLE);
            pager.setCurrentItem(at,false);
            bind(at);
            pager.post(this::play);
        });
    }

    private Clip current() {
        int at = pager.getCurrentItem();
        if (loading || at >= items.size() || pager.getScrollState()!=ViewPager2.SCROLL_STATE_IDLE) return null;
        return items.get(at);
    }

    private void bind(int at) {
        cancelAutoNext();
        Clip item = items.get(at);
        currentId = item.id();
        stores.preferences.edit().putLong("video_id_"+scope,currentId).apply();
        name.setText(item.name());
        like(item.favorite());
        share.setVisibility(item.demo()?View.GONE:View.VISIBLE);
        delete.setVisibility(item.system()?View.VISIBLE:View.GONE);
    }

    private void like(boolean favorite) {
        heart.setImageResource(favorite?R.drawable.ic_hearted:R.drawable.ic_heart);
        heart.setColorFilter(favorite ? 0xffff6583 : 0xffffffff);
        heart.setContentDescription(favorite?"取消珍藏视频":"珍藏视频");
    }

    private void play() {
        if (getView() == null || !isResumed()) return;
        Clip item = current();
        if (item == null || currentId != item.id()) return;
        int at = pager.getCurrentItem();
        var page = ((RecyclerView)pager.getChildAt(0)).findViewHolderForAdapterPosition(at);
        if (page == null) return;
        String note = (at+1) + " / " + items.size() + "   ·   " + getString(R.string.video_gestures);
        player.attach(page.itemView.findViewById(R.id.video_texture),item,note);
    }

    private void message(String text) { Toast.makeText(requireContext(),text,Toast.LENGTH_SHORT).show(); }

    private void completed(long id) {
        if (!isAdded() || id != currentId) return;
        endedVideo = id;
        scheduleAutoNext();
    }

    private void interaction() {
        if (endedVideo < 0) return;
        idleHandler.removeCallbacks(advanceAfterIdle);
        if (player != null && player.finished()) idleHandler.postDelayed(advanceAfterIdle, 10_000);
        else endedVideo = -1;
    }

    private void scheduleAutoNext() {
        idleHandler.removeCallbacks(advanceAfterIdle);
        idleHandler.postDelayed(advanceAfterIdle, 10_000);
    }

    private void cancelAutoNext() {
        idleHandler.removeCallbacks(advanceAfterIdle);
        endedVideo = -1;
    }

    private <T> void task(Callable<T> job, Consumer<T> done) {
        View root = requireView();
        int token = generation;
        stores.io.execute(() -> {
            try {
                T result = job.call();
                root.post(() -> { if (getView()==root) done.accept(result); });
            } catch (Exception e) {
                root.post(() -> {
                    if (getView()!=root || generation!=token) return;
                    heart.setEnabled(true);
                    if (loading) { loading=false; blank.setVisibility(View.VISIBLE); }
                    message(ToolActivity.errorMessage(e));
                });
            }
        });
    }

    private final class Pages extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final com.bumptech.glide.RequestManager images = Glide.with(VideoFragment.this);
        @Override public int getItemCount() { return items.size(); }
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent,int type) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.video_page,parent,false);
            return new RecyclerView.ViewHolder(v) {};
        }
        // Single-finger gestures stay with paging/playback; two fingers control zoom.
        @android.annotation.SuppressLint("ClickableViewAccessibility")
        @Override public void onBindViewHolder(RecyclerView.ViewHolder holder,int at) {
            Clip clip = items.get(at);
            View root = holder.itemView;
            ImageView image = root.findViewById(R.id.video_cover);
            android.view.TextureView texture = root.findViewById(R.id.video_texture);
            image.setScaleX(1); image.setScaleY(1);
            texture.setScaleX(1); texture.setScaleY(1);
            images.asBitmap().load(clip.uri()).frame(0).override(720,1280)
                    .diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true).into(image);
            root.setOnClickListener(v -> player.toggle(clip.id()));
            root.setOnLongClickListener(v -> currentId == clip.id() && player.speed(true));
            ScaleGestureDetector zoom = new ScaleGestureDetector(root.getContext(), new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                private float scale = 1f;
                @Override public boolean onScale(ScaleGestureDetector detector) {
                    scale = Math.max(1f, Math.min(3f, scale * detector.getScaleFactor()));
                    for (View target : new View[]{image, texture}) {
                        target.setPivotX(detector.getFocusX());
                        target.setPivotY(detector.getFocusY());
                        target.setScaleX(scale);
                        target.setScaleY(scale);
                    }
                    interaction();
                    return true;
                }
            });
            root.setOnTouchListener((v,event) -> {
                if (event.getPointerCount() > 1 && v.getParent() != null)
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                zoom.onTouchEvent(event);
                if (event.getActionMasked()==MotionEvent.ACTION_UP || event.getActionMasked()==MotionEvent.ACTION_CANCEL)
                    player.speed(false);
                if ((event.getActionMasked() == MotionEvent.ACTION_POINTER_UP || event.getActionMasked() == MotionEvent.ACTION_UP
                        || event.getActionMasked() == MotionEvent.ACTION_CANCEL) && v.getParent() != null)
                    v.getParent().requestDisallowInterceptTouchEvent(false);
                return event.getPointerCount() > 1 || zoom.isInProgress();
            });
        }
        @Override public void onViewAttachedToWindow(RecyclerView.ViewHolder h) { h.itemView.post(VideoFragment.this::play); }
        @Override public void onViewRecycled(RecyclerView.ViewHolder h) {
            images.clear((ImageView)h.itemView.findViewById(R.id.video_cover));
        }
    }
}
