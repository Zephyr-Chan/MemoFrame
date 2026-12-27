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

/** 管理视频筛选、回顾顺序与播放状态，离开页面时暂停播放。 */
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

    /** 把 fragment_video.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public VideoFragment() { super(R.layout.fragment_video); }

    /** 准备视频卡片和竖向翻页监听。滚动到新页面时只给当前卡片接入播放器，离开后取消延时切换。 */
    @Override public void onViewCreated(View root, Bundle saved) {
        stores = Stores.get(requireContext());
        root.findViewById(R.id.video_home).setOnClickListener(v -> ((ReviewHubFragment)requireParentFragment()).show(false));
        requireActivity().getOnBackPressedDispatcher().addCallback(getViewLifecycleOwner(),new androidx.activity.OnBackPressedCallback(true){
            /** 先处理当前页面的选择或子层级，再决定是否交给系统返回。 */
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
            /** 记住新选中的视频位置，切换当前卡片对应的播放对象。 */
            @Override public void onPageSelected(int at) {
                if (loading || at >= items.size()) return;
                cancelAutoNext();
                if (currentId != items.get(at).id()) player.release();
                bind(at);
                pager.post(VideoFragment.this::play);
            }
            /** 区分拖动和翻页完成，确定何时可以处理新页。 */
            @Override public void onPageScrollStateChanged(int state) {
                if (state == ViewPager2.SCROLL_STATE_DRAGGING) interaction();
                if (state == ViewPager2.SCROLL_STATE_IDLE) play();
            }
        });
        root.findViewById(R.id.video_pick).setOnClickListener(v -> pick());
        root.findViewById(R.id.video_scan).setOnClickListener(v -> scan());
        root.findViewById(R.id.video_demo).setOnClickListener(v -> choose("demo"));
        root.findViewById(R.id.video_stats).setOnClickListener(v -> startActivity(new Intent(requireContext(),StatsActivity.class)));
        root.findViewById(R.id.video_add).setOnClickListener(v -> {
            boolean empty = blank.getVisibility() == View.VISIBLE;
            String order = stores.preferences.getBoolean("video_random",false) ? "改为顺序播放" : "改为随机播放";
            String[] options = empty
                    ? new String[]{"查看视频待清理","截取 GIF 或动态照片",order}
                    : new String[]{"查看视频待清理","截取 GIF 或动态照片",order,"选择视频","扫描本机视频"};
            ChoiceSheet.show(requireContext(),"视频选项",options,-1, i -> {
                if (i == 0) startActivity(new Intent(requireContext(),VideoQueueActivity.class));
                else if (i == 1) {
                    var video = current();
                    var intent = new Intent(requireContext(),MotionStudioActivity.class);
                    if (video != null) intent.setData(video.uri());
                    startActivity(intent);
                } else if (i == 2) {
                    boolean random = !stores.preferences.getBoolean("video_random",false);
                    stores.preferences.edit().putBoolean("video_random",random).apply();
                    currentId = -1;
                    load(false);
                    message(random ? "已切换为随机播放" : "已切换为顺序播放");
                } else if (i == 3) pick();
                else scan();
            });
        });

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

    /** 发起系统媒体选择。 */
    private void pick() {
        picker.launch(new PickVisualMediaRequest.Builder()
                .setMediaType(ActivityResultContracts.PickVisualMedia.VideoOnly.INSTANCE).build());
    }

    /** 处理系统选择器返回的媒体地址。 */
    private void picked(List<Uri> result) {
        if (result.isEmpty()) return;
        task(() -> stores.videos.pick(result), n -> {
            if (n == 0) { message("所选视频暂时无法访问"); return; }
            stores.preferences.edit().remove("video_id_all").apply();
            choose("all");
        });
    }

    /** 逐批读取系统提供的媒体并同步到本机索引。 */
    private void scan() {
        stores.preferences.edit().putBoolean("video_scan",true).apply();
        if (stores.videos.allowed() && android.os.Build.VERSION.SDK_INT < 34) choose("all");
        else permissions.launch(VideoStore.permissions());
    }

    /** 根据所选顺序和时间范围准备本轮视频，更新后再交给播放器。 */
    private void choose(String key) {
        scope = key;
        currentId = stores.preferences.getLong("video_id_"+key,-1);
        stores.preferences.edit().putString("video_scope",key).apply();
        load(true);
    }

    /** 每次返回前台都调用 load，保证显示的是本次返回时的内容。 */
    @Override public void onResume() { super.onResume(); load(true); }
    /** 暂停当前播放器并取消延时翻页，避免切换到底栏其他标签时继续播放。 */
    @Override public void onPause() { cancelAutoNext(); player.release(); super.onPause(); }
    /** 把 id 放入 Bundle，页面重建时从这些键恢复操作现场。 */
    @Override public void onSaveInstanceState(Bundle out) {
        out.putLong("id",currentId);
        super.onSaveInstanceState(out);
    }
    /** 视图销毁前，撤销自动切换、取消尚未完成的任务、释放播放或渲染资源。 */
    @Override public void onDestroyView() {
        generation++;
        cancelAutoNext();
        if (scan != null) scan.cancel();
        player.release();
        pager.setAdapter(null);
        super.onDestroyView();
    }

    /** 先给本次查询分配新序号，释放旧播放器并取消仍在执行的扫描，结果返回时仅接受本次选择的视频。 */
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
                stores.index.videos(signal);
            }
            var range=com.memoframe.app.revisit.ReviewRange.parse(stores.preferences.getString("review_start",""),stores.preferences.getString("review_end",""));
            return stores.videos.feed(key, range);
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

    /** 按当前页码取得正在浏览的条目。 */
    private Clip current() {
        int at = pager.getCurrentItem();
        if (loading || at >= items.size() || pager.getScrollState()!=ViewPager2.SCROLL_STATE_IDLE) return null;
        return items.get(at);
    }

    /** 将比较的两张照片分别交给对应图片控件，按用户选择连接或独立控制缩放。 */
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

    /** 切换当前项目的喜欢状态。 */
    private void like(boolean favorite) {
        heart.setImageResource(favorite?R.drawable.ic_hearted:R.drawable.ic_heart);
        heart.setColorFilter(favorite ? 0xffff6583 : 0xffffffff);
        heart.setContentDescription(favorite?"取消珍藏视频":"珍藏视频");
    }

    /** 找到当前可见的视频卡片，使用它的画面控件播放选中视频，避免其他卡片同时出声。 */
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

    /** 将当前状态说明显示到提示区。 */
    private void message(String text) { Toast.makeText(requireContext(),text,Toast.LENGTH_SHORT).show(); }

    /** 根据当前播放规则处理自然播放结束。 */
    private void completed(long id) {
        if (!isAdded() || id != currentId) return;
        endedVideo = id;
        scheduleAutoNext();
    }

    /** 用户手动操作时更新自动播放计时。 */
    private void interaction() {
        if (endedVideo < 0) return;
        idleHandler.removeCallbacks(advanceAfterIdle);
        if (player != null && player.finished()) idleHandler.postDelayed(advanceAfterIdle, 10_000);
        else endedVideo = -1;
    }

    /** 安排下一次自动切换，用户暂停或离开页面时可以取消。 */
    private void scheduleAutoNext() {
        idleHandler.removeCallbacks(advanceAfterIdle);
        idleHandler.postDelayed(advanceAfterIdle, 10_000);
    }

    /** 撤下尚未执行的切换回调，防止切到别的页面后继续播放。 */
    private void cancelAutoNext() {
        idleHandler.removeCallbacks(advanceAfterIdle);
        endedVideo = -1;
    }

    /** 提交当前页面的后台任务。 */
    private <T> void task(Callable<T> job, Consumer<T> done) {
        int token = generation;
        ScreenTasks.run(this, job, done, error -> {
            if (generation != token) return;
            heart.setEnabled(true);
            if (loading) { loading = false; blank.setVisibility(View.VISIBLE); }
            message(ScreenTasks.errorMessage(error));
        });
    }

    private final class Pages extends RecyclerView.Adapter<RecyclerView.ViewHolder> {
        private final com.bumptech.glide.RequestManager images = Glide.with(VideoFragment.this);
        /** 以 items 的当前长度作为列表行数，供 RecyclerView 分配可见卡片。 */
        @Override public int getItemCount() { return items.size(); }
        /** 加载 video_page.xml，由 ViewHolder 保存控件引用，滚动复用时只需换数据。 */
        @Override public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent,int type) {
            View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.video_page,parent,false);
            return new RecyclerView.ViewHolder(v) {};
        }
        // Single-finger gestures stay with paging/playback; two fingers control zoom.
        /** 取当前位置的列表记录重新填充复用的卡片，为本次内容绑定点击回调。短按与长按分别绑定，查看内容和管理操作共用同一张卡片。 */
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
                /** 读取本次捏合的缩放变化量，围绕手势焦点更新画面。 */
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
        /** 列表项重新进入窗口时按当前展示状态恢复内容。 */
        @Override public void onViewAttachedToWindow(RecyclerView.ViewHolder h) { h.itemView.post(VideoFragment.this::play); }
        /** 回收列表行时清除之前绑定的素材，供新卡片重新使用。 */
        @Override public void onViewRecycled(RecyclerView.ViewHolder h) {
            images.clear((ImageView)h.itemView.findViewById(R.id.video_cover));
        }
    }
}
