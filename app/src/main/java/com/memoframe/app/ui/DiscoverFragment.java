package com.memoframe.app.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.View;
import android.widget.ImageView;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import com.bumptech.glide.Glide;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.revisit.ReviewRange;
import com.memoframe.app.media.VideoStore;
import com.memoframe.app.media.PhotoAccess;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.ReviewLibrary.Category;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;

/** 回顾首页，组合类型、时间范围和每组数量，并把本次选择交给回顾页。
 * Previews a selection before opening photo or video review. */
public final class DiscoverFragment extends Fragment {
    private Stores stores;
    private Category category;
    private List<Photo> photos = List.of();
    private TextView startButton, shuffleButton, shortcut, batchButton;
    private ImageView left, front, right;
    private View fan, empty;
    private int batchSize, revision;
    private boolean enabled, working;
    private CancellationSignal scan;
    private boolean videoMode;
    private boolean restoringMode;
    private MediaWatch mediaWatch;
    private final androidx.activity.result.ActivityResultLauncher<String[]> mediaPermission=registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),grants->{if(stores!=null)stores.index.invalidate();if(getView()!=null)refresh(Refresh.SCAN);});
    private ReviewRange range;
    private List<VideoStore.Clip> clips=List.of();

    /** 把 fragment_discover.xml 交给父类，系统创建 Fragment 的视图时就按这份布局加载。 */
    public DiscoverFragment() { super(R.layout.fragment_discover); }

    /** 绑定回顾范围、每组张数和开始入口，准备照片封面及系统相册变化监听。 */
    @Override public void onViewCreated(View root, Bundle state) {
        stores = Stores.get(requireContext());
        try{range=ReviewRange.parse(stores.preferences.getString("review_start",""),stores.preferences.getString("review_end",""));}
        catch(RuntimeException invalid){range=ReviewRange.all();}
        batchSize = Math.max(1,Math.min(100,stores.preferences.getInt("batch_size", 20)));
        try { category = Category.valueOf(stores.preferences.getString("review_category", "ALL")); }
        catch (IllegalArgumentException invalid) { category = Category.ALL; }
        if(category==Category.RECENT&&range.start()==null){
            range=new ReviewRange(LocalDate.now().minusDays(29),LocalDate.now());
            stores.preferences.edit().putString("review_start",range.start().toString()).putString("review_end",range.end().toString()).apply();
        }
        if(category==Category.RECENT||category==Category.TODAY)category=Category.ALL;
        if(!stores.preferences.getBoolean("automatic_library_v1",false)){
            if(category==Category.DEMO)category=Category.ALL;
            stores.preferences.edit().putBoolean("automatic_library_v1",true).apply();
        }
        batchButton = root.findViewById(R.id.category);
        startButton = root.findViewById(R.id.begin);
        shuffleButton = root.findViewById(R.id.redraw);
        shortcut = root.findViewById(R.id.home_shortcut);
        left = root.findViewById(R.id.fan_left);
        front = root.findViewById(R.id.fan_front);
        right = root.findViewById(R.id.fan_right);
        for (View card : new View[]{left, front, right}) card.setClipToOutline(true);
        fan = root.findViewById(R.id.fan);
        empty = root.findViewById(R.id.home_empty);
        mediaWatch=new MediaWatch(requireContext(),()->{if(getView()==root)refresh(Refresh.SCAN);});
        root.findViewById(R.id.home_filter).setOnClickListener(v->startActivity(new Intent(requireContext(),AlbumFilterActivity.class)));
        batchButton.setOnClickListener(v -> chooseBatch());
        root.findViewById(R.id.home_range).setOnClickListener(v->chooseRange());
        root.findViewById(R.id.home_anniversary).setOnClickListener(v->anniversary());
        shuffleButton.setOnClickListener(v -> { if (!working) refresh(Refresh.SHUFFLE); });
        startButton.setOnClickListener(v -> startReview());
        fan.setOnClickListener(v -> startReview());
        UiMotion.press(fan);
        root.findViewById(R.id.discover_profile).setOnClickListener(v ->
                startActivity(ProfileActivity.open(requireContext())));
        root.findViewById(R.id.discover_settings).setOnClickListener(v -> startActivity(SettingsActivity.open(requireContext())));
        root.findViewById(R.id.discover_trash).setOnClickListener(v -> startActivity(MediaActivity.open(requireContext(), "trash")));
        root.findViewById(R.id.home_category).setOnClickListener(v -> chooseCategory());
        shortcut.setOnClickListener(v -> { category = Category.DEMO; refresh(Refresh.SCAN_DEMO); });
        root.findViewById(R.id.home_calendar).setOnClickListener(v -> startActivity(new Intent(requireContext(), CalendarActivity.class)));
        root.findViewById(R.id.home_stats).setOnClickListener(v -> startActivity(new Intent(requireContext(), StatsActivity.class)));
        left.setRotation(-10f);
        right.setRotation(10f);
        left.setTranslationX(-dp(68));
        right.setTranslationX(dp(68));
        left.setTranslationY(dp(12));
        right.setTranslationY(dp(12));
        fan.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
            float scale=Math.min(1f,Math.max(.45f,(b-t-dp(24))/dp(294)));
            for(ImageView image:new ImageView[]{front,left,right}){image.setScaleX(scale);image.setScaleY(scale);}
            left.setTranslationX(-dp(68)*scale);right.setTranslationX(dp(68)*scale);
        });
        RadioGroup modes = root.findViewById(R.id.review_modes);
        String entry=stores.preferences.getString("recall_entry","photo");
        videoMode="video".equals(entry);
        if("screenshot".equals(entry))category=Category.SCREENSHOTS;
        modes.check(selectedModeId());
        modes.setOnCheckedChangeListener((group,id)->{
            if(restoringMode)return;
            if(id==R.id.review_similar){
                startActivity(MediaActivity.open(requireContext(), "similar"));
                restoringMode=true;
                group.check(selectedModeId());
                restoringMode=false;return;
            }
            videoMode=id==R.id.review_videos;
            category=id==R.id.review_screenshots?Category.SCREENSHOTS:Category.ALL;
            stores.preferences.edit().putString("recall_entry",videoMode?"video":category==Category.SCREENSHOTS?"screenshot":"photo").apply();
            if(videoMode&&!stores.videos.allowed()&&!stores.preferences.getBoolean("video_permission_prompted",false)){
                stores.preferences.edit().putBoolean("video_permission_prompted",true).apply();mediaPermission.launch(VideoStore.permissions());
            }
            refresh(Refresh.FILTER);
        });
    }

    /** 把当前回顾类型映射到单选按钮 ID。 */
    private int selectedModeId() {
        if (videoMode) return R.id.review_videos;
        return category == Category.SCREENSHOTS ? R.id.review_screenshots : R.id.review_photos;
    }

    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }

    /** 恢复系统媒体监听，按当前授权范围判断是否需要重新查询。具体入口见 refresh。 */
    @Override public void onResume() {
        super.onResume();
        mediaWatch.start();
        if(stores.preferences.getBoolean(Recalls.ENABLED,true)&&PhotoAccess.scope(requireContext())==PhotoAccess.Scope.NONE
                &&!stores.preferences.getBoolean("photo_permission_prompted",false)){
            stores.preferences.edit().putBoolean("photo_permission_prompted",true).apply();mediaPermission.launch(PhotoAccess.permissions());
        }
        if (!working) refresh(Refresh.SCAN);
    }
    /** 暂时离开页面时停止 mediaWatch 的更新，回到前台再接收变化。 */
    @Override public void onPause(){mediaWatch.stop();super.onPause();}

    /** 根据当前分类列出可选项，选择后刷新对应内容。 */
    private void chooseCategory() {
        if(videoMode)return;
        Category[] options = {Category.ALL,Category.FAVORITES,Category.DEMO};
        ChoiceSheet.show(requireContext(), "照片来源", Arrays.stream(options).map(item -> item.title).toArray(String[]::new),
                Arrays.asList(options).indexOf(category), which -> { category = options[which]; refresh(category == Category.DEMO ? Refresh.DEMO : Refresh.FILTER); });
    }

    /** 打开时间范围选择器，把最后确认的日期交给 setRange。 */
    private void chooseRange() {
        LocalDate today = LocalDate.now();
        ChoiceSheet.show(requireContext(),"回顾时间范围",new String[]{"全部时间","最近 7 天","最近 30 天","最近一年","自定义日期"},-1,at->{
            if (at == 0) {
                setRange(null, null);
                return;
            }
            if (at < 4) {
                LocalDate start = switch (at) {
                    case 1 -> today.minusDays(6);
                    case 2 -> today.minusDays(29);
                    default -> today.minusYears(1).plusDays(1);
                };
                setRange(start, today);
                return;
            }
            DateRangeDialog.show(requireContext(), "自定义回顾时间", range, "确认筛选", selected -> {
                if (getView() != null) setRange(selected.start(), selected.end());
            });
        });
    }
    /** 更新回顾的起止范围，再据此刷新候选及时间标签。 */
    private void setRange(LocalDate start,LocalDate end){
        range=new ReviewRange(start,end);
        updateRangeLabel();
        stores.preferences.edit().putString("review_start",start==null?"":start.toString()).putString("review_end",end==null?"":end.toString()).apply();
        refresh(Refresh.FILTER);
    }
    /** 以今天的月日查找往年照片，打开对应那一天的内容。 */
    private void anniversary() {
        ScreenTasks.run(this, () -> stores.review.anniversaries(LocalDate.now()), days -> {
            if (days.isEmpty()) {
                Toast.makeText(requireContext(), "往年今天还没有照片", Toast.LENGTH_SHORT).show();
                return;
            }
            String[] labels = days.stream().map(day -> day.date() + " · " + day.count() + " 张").toArray(String[]::new);
            ChoiceSheet.show(requireContext(), "往年今日 · 选择年份", labels, -1, at ->
                    startActivity(RecallActivity.open(requireContext(), "filtered")
                            .putExtra("date", days.get(at).date().toString()).putExtra("filter", "").putExtra("query", "")));
        }, error -> Toast.makeText(requireContext(), ScreenTasks.errorMessage(error), Toast.LENGTH_SHORT).show());
    }

    /** 让用户调整一组照片的数量，确认后只改组大小。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
    private void chooseBatch(){
        if(videoMode)return;
        int[] values={10,20,30,50,100};
        ChoiceSheet.show(requireContext(),"每组照片数量",new String[]{"10 张","20 张","30 张","50 张","100 张","自定义（1–100）"},-1,at->{
            if(at<values.length){setBatch(values[at]);return;}
            android.widget.EditText input=new android.widget.EditText(requireContext());
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);input.setText(""+batchSize);
            var dialog=new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("每组数量 · 1–100 张")
                    .setView(input).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
            dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(button->{
                try{int amount=Integer.parseInt(input.getText().toString());if(amount<1||amount>100)throw new NumberFormatException();setBatch(amount);dialog.dismiss();}
                catch(NumberFormatException invalid){input.setError("请输入 1–100");}
            }));dialog.show();
        });
    }
    /** 更新每组数量并重算当前组，保留已选择的起止日期。 */
    private void setBatch(int amount) {
        batchSize = amount;
        stores.preferences.edit().putInt("batch_size", amount).apply();
        refresh(Refresh.FILTER);
    }

    private enum Refresh { FILTER, SCAN, RESCAN, SHUFFLE, DEMO, SCAN_DEMO }

    /** 按回顾类型、日期与数量加载预览，异步完成后更新当前组。回调要核对本轮 revision，较早发起的任务不能覆盖后来的结果。 */
    private void refresh(Refresh reason) {
        boolean demo = reason == Refresh.DEMO || reason == Refresh.SCAN_DEMO;
        boolean checkAccess = reason == Refresh.SCAN || reason == Refresh.SCAN_DEMO || reason == Refresh.RESCAN;
        int token = ++revision;
        View root = getView();
        if (root == null) return;
        if (scan != null) scan.cancel();
        CancellationSignal cancellation = new CancellationSignal();
        scan = cancellation;
        enabled = stores.preferences.getBoolean(Recalls.ENABLED, true);
        Category scope = category;
        int limit = batchSize;
        boolean show = enabled;
        ReviewRange selectedRange = range;
        if (show) stores.preferences.edit().putString("review_category", scope.name()).apply();
        batchButton.setText(scope.title);
        batchButton.setContentDescription(scope.title + "，选择回顾范围");
        working = true;
        Consumer<Exception> failed = error -> {
            if (token != revision) return;
            working = false;
            photos = List.of();
            clips = List.of();
            renderPreview();
            if (!(error instanceof android.os.OperationCanceledException))
                Toast.makeText(requireContext(), ScreenTasks.errorMessage(error), Toast.LENGTH_SHORT).show();
        };
        if (videoMode) {
            ScreenTasks.run(this, () -> {
                stores.index.videos(cancellation);
                return stores.videos.feed(stores.preferences.getString("video_scope", "all"), selectedRange);
            }, previews -> {
                if (token != revision) return;
                working = false;
                clips = previews;
                renderPreview();
            }, failed);
            return;
        }
        ScreenTasks.run(this, () -> {
            if (show && demo) stores.demo.load(LocalDate.now());
            if (show && checkAccess) stores.index.photos(cancellation, ignored -> {}, reason == Refresh.RESCAN);
            return show ? stores.review.group(scope, LocalDate.now(), limit, reason == Refresh.SHUFFLE, selectedRange) : List.<Photo>of();
        }, selected -> {
            if (token != revision) return;
            working = false;
            photos = selected;
            renderPreview();
            if (demo && !photos.isEmpty()) startReview();
        }, failed);
    }

    /** 用当前日期边界和类型更新筛选提示，起止为空时显示全时段。 */
    private void updateRangeLabel() {
        if (getView() == null || range == null) return;
        TextView rangeLabel=requireView().findViewById(R.id.home_range);
        var format=java.time.format.DateTimeFormatter.ofPattern("yy/MM/dd");
        rangeLabel.setText(range.start()==null?"全部时间 ▾":range.start().equals(range.end())?range.start().format(format)+" ▾":range.start().format(format)+"–"+range.end().format(format)+" ▾");
        rangeLabel.setTooltipText(range.label());
        rangeLabel.setContentDescription("回顾时间范围："+range.label());
        rangeLabel.setEnabled(true);rangeLabel.setAlpha(1f);
    }

    /** 取出本轮候选的代表照片填入封面，同时更新开始按钮与空组提示。 */
    private void renderPreview() {
        for(int id:new int[]{R.id.review_photos,R.id.review_videos,R.id.review_screenshots})requireView().findViewById(id).setEnabled(!working);
        batchButton.setText(videoMode?"竖屏视频回顾":"每组 "+batchSize+" 张 ▾");
        updateRangeLabel();
        batchButton.setEnabled(!videoMode);
        batchButton.setContentDescription(videoMode?"竖屏视频回顾":"每组照片数量，当前 "+batchSize+" 张");
        if(videoMode){
            ((TextView)requireView().findViewById(R.id.home_category)).setText("视频回顾");
            startButton.setText("开始视频回顾");shortcut.setVisibility(View.GONE);shuffleButton.setVisibility(View.GONE);
            ImageView[] views={front,left,right};
            for(int i=0;i<views.length;i++){
                ImageView image=views[i];Glide.with(this).clear(image);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                if(i<clips.size()){Glide.with(this).load(clips.get(i).uri()).frame(0).centerCrop().into(image);image.setAlpha(1f);}else image.setAlpha(0f);
            }
            empty.setVisibility(clips.isEmpty()?View.VISIBLE:View.GONE);((TextView)empty).setText("选择或扫描视频，开始竖屏回顾");return;
        }
        boolean emptyGroup = photos.isEmpty();
        Photo first = emptyGroup ? null : photos.get(0);
        ((TextView)requireView().findViewById(R.id.home_category)).setText(category.title);
        ((TextView)empty).setText(category == Category.TODAY ? "往年今天还没有照片" : getString(R.string.review_no_photos));
        startButton.setText(!enabled ? R.string.review_configure : emptyGroup ? R.string.review_select : R.string.begin_review);
        if(enabled&&emptyGroup&&category==Category.SCREENSHOTS){startButton.setText("前往图库");((TextView)empty).setText("暂时没有已索引的截图\n先在图库扫描本机照片");}
        shortcut.setVisibility(emptyGroup && enabled ? View.VISIBLE : View.GONE);
        shuffleButton.setVisibility(photos.size() > 1 ? View.VISIBLE : View.INVISIBLE);
        empty.setVisibility(emptyGroup ? View.VISIBLE : View.GONE);
        if(enabled&&emptyGroup&&category==Category.ALL){
            boolean needsAccess=PhotoAccess.scope(requireContext())==PhotoAccess.Scope.NONE;
            startButton.setText(needsAccess?"授权并自动读取":"重新检索相册");
            ((TextView)empty).setText(needsAccess?"允许系统相册访问后，将自动读取照片":"当前条件下暂无照片\n可调整时间范围或相册筛选");
        }
        Glide.with(this).clear(left);
        Glide.with(this).clear(front);
        Glide.with(this).clear(right);
        if (emptyGroup) {
            left.setAlpha(0f);
            right.setAlpha(0f);
            front.setAlpha(0f);
        } else {
            PhotoGrid.show(front, first);
            front.setAlpha(1f);
            boolean hasSide = photos.size() > 1;
            if (hasSide) PhotoGrid.show(left, photos.get(1));
            left.setAlpha(hasSide ? 1f : 0f);
            if (photos.size() > 2) PhotoGrid.show(right, photos.get(2));
            right.setAlpha(photos.size() > 2 ? 1f : 0f);
        }
    }

    /** 把本次回顾所选项目及范围交给浏览页面，让开始时看到的内容与预览一致。 */
    private void startReview() {
        if (working) return;
        if(videoMode){((ReviewHubFragment)requireParentFragment()).show(true);return;}
        if (!enabled) { startActivity(SettingsActivity.open(requireContext())); return; }
        if (photos.isEmpty()) {
            if(PhotoAccess.scope(requireContext())==PhotoAccess.Scope.NONE){mediaPermission.launch(PhotoAccess.permissions());return;}
            if(category==Category.SCREENSHOTS){((MainActivity)requireActivity()).open(2);return;}
            if (category == Category.ALL) refresh(Refresh.RESCAN);
            else { category = Category.ALL; refresh(Refresh.FILTER); }
            return;
        }
        startActivity(RecallActivity.open(requireContext(), "group")
                .putExtra("ids", photos.stream().mapToLong(Photo::id).toArray()).putExtra("category", category.name())
                .putExtra("range_start",range.start()==null?"":range.start().toString()).putExtra("range_end",range.end()==null?"":range.end().toString()));
    }

    /** 视图销毁前，取消尚未完成的任务、清空不再使用的引用。 */
    @Override public void onDestroyView() {
        revision++;
        working = false;
        if (scan != null) scan.cancel();
        super.onDestroyView();
    }
}
