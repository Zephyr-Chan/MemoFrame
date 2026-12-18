package com.memoframe.app.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.fragment.app.Fragment;
import com.bumptech.glide.Glide;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;
import com.memoframe.app.revisit.Recalls;
import com.memoframe.app.revisit.ReviewLibrary.Category;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/** The home page fans a few photos out over the forest backdrop and starts a review. */
public final class DiscoverFragment extends Fragment {
    private Stores stores;
    private Category category;
    private List<Photo> photos = List.of();
    private TextView begin, change, shortcut, menu, all;
    private ImageView left, front, right;
    private View fan, empty;
    private int size, revision;
    private boolean enabled, working, loading;
    private CancellationSignal scan;
    private boolean videoMode;
    private boolean restoringMode;
    private MediaWatch mediaWatch;
    private final androidx.activity.result.ActivityResultLauncher<String[]> mediaPermission=registerForActivityResult(
            new ActivityResultContracts.RequestMultiplePermissions(),grants->{if(stores!=null)stores.preferences.edit().remove("last_media_scan_at").remove("last_video_scan_at").apply();if(getView()!=null)refresh(true,false,false);});
    private com.memoframe.app.revisit.ReviewRange range;
    private java.util.List<com.memoframe.app.media.VideoStore.Clip> clips=List.of();

    public DiscoverFragment() { super(R.layout.fragment_discover); }

    @Override public void onViewCreated(View root, Bundle state) {
        stores = Stores.get(requireContext());
        try{range=com.memoframe.app.revisit.ReviewRange.parse(stores.preferences.getString("review_start",""),stores.preferences.getString("review_end",""));}
        catch(RuntimeException invalid){range=com.memoframe.app.revisit.ReviewRange.all();}
        size = Math.max(1,Math.min(100,stores.preferences.getInt("batch_size", 20)));
        try { category = Category.valueOf(stores.preferences.getString("review_category", "ALL")); }
        catch (IllegalArgumentException invalid) { category = Category.ALL; }
        if(category==Category.RECENT&&range.start()==null){
            range=new com.memoframe.app.revisit.ReviewRange(LocalDate.now().minusDays(29),LocalDate.now());
            stores.preferences.edit().putString("review_start",range.start().toString()).putString("review_end",range.end().toString()).apply();
        }
        if(category==Category.RECENT||category==Category.TODAY)category=Category.ALL;
        if(!stores.preferences.getBoolean("automatic_library_v1",false)){
            if(category==Category.DEMO)category=Category.ALL;
            stores.preferences.edit().putBoolean("automatic_library_v1",true).apply();
        }
        menu = root.findViewById(R.id.category);
        begin = root.findViewById(R.id.begin);
        change = root.findViewById(R.id.redraw);
        shortcut = root.findViewById(R.id.home_shortcut);
        all = root.findViewById(R.id.home_all);
        left = root.findViewById(R.id.fan_left);
        front = root.findViewById(R.id.fan_front);
        right = root.findViewById(R.id.fan_right);
        fan = root.findViewById(R.id.fan);
        empty = root.findViewById(R.id.home_empty);
        mediaWatch=new MediaWatch(requireContext(),()->{if(getView()==root)refresh(true,false,false);});
        root.findViewById(R.id.home_filter).setOnClickListener(v->startActivity(new Intent(requireContext(),AlbumFilterActivity.class)));
        menu.setOnClickListener(v -> chooseBatch());
        root.findViewById(R.id.home_range).setOnClickListener(v->chooseRange());
        root.findViewById(R.id.home_anniversary).setOnClickListener(v->anniversary());
        change.setOnClickListener(v -> { if (!working) refresh(false, false, true); });
        begin.setOnClickListener(v -> begin());
        fan.setOnClickListener(v -> begin());
        UiMotion.press(fan);
        all.setOnClickListener(v -> ((MainActivity) requireActivity()).open(2));
        root.findViewById(R.id.discover_profile).setOnClickListener(v ->
                startActivity(ProfileActivity.open(requireContext())));
        root.findViewById(R.id.discover_settings).setOnClickListener(v -> startActivity(SettingsActivity.open(requireContext())));
        root.findViewById(R.id.discover_trash).setOnClickListener(v -> startActivity(MediaActivity.open(requireContext(), "trash")));
        root.findViewById(R.id.home_category).setOnClickListener(v -> chooseCategory());
        shortcut.setOnClickListener(v -> { category = Category.DEMO; refresh(true, true, false); });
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
        android.widget.RadioGroup modes=root.findViewById(R.id.review_modes);
        String entry=stores.preferences.getString("recall_entry","photo");
        videoMode="video".equals(entry);
        if("screenshot".equals(entry))category=Category.SCREENSHOTS;
        modes.check(videoMode?R.id.review_videos:category==Category.SCREENSHOTS?R.id.review_screenshots:R.id.review_photos);
        modes.setOnCheckedChangeListener((group,id)->{
            if(restoringMode)return;
            if(id==R.id.review_similar){
                new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("相似与重复")
                        .setMessage("入口已预留，整理规则待后续确定。").setPositiveButton("知道了",null).show();
                restoringMode=true;
                group.check(videoMode?R.id.review_videos:category==Category.SCREENSHOTS?R.id.review_screenshots:R.id.review_photos);
                restoringMode=false;return;
            }
            videoMode=id==R.id.review_videos;
            category=id==R.id.review_screenshots?Category.SCREENSHOTS:Category.ALL;
            stores.preferences.edit().putString("recall_entry",videoMode?"video":category==Category.SCREENSHOTS?"screenshot":"photo").apply();
            if(videoMode&&!stores.videos.allowed()&&!stores.preferences.getBoolean("video_permission_prompted",false)){
                stores.preferences.edit().putBoolean("video_permission_prompted",true).apply();mediaPermission.launch(com.memoframe.app.media.VideoStore.permissions());
            }
            refresh(false,false,false);
        });
    }

    private float dp(int value) {
        return value * getResources().getDisplayMetrics().density;
    }

    @Override public void onResume() {
        super.onResume();
        mediaWatch.start();
        if(stores.preferences.getBoolean(Recalls.ENABLED,true)&&com.memoframe.app.media.PhotoAccess.scope(requireContext())==com.memoframe.app.media.PhotoAccess.Scope.NONE
                &&!stores.preferences.getBoolean("photo_permission_prompted",false)){
            stores.preferences.edit().putBoolean("photo_permission_prompted",true).apply();mediaPermission.launch(com.memoframe.app.media.PhotoAccess.permissions());
        }
        if (!working) refresh(true, false, false);
    }
    @Override public void onPause(){mediaWatch.stop();super.onPause();}

    private void chooseCategory() {
        if(videoMode)return;
        Category[] options = {Category.ALL,Category.FAVORITES,Category.DEMO};
        ChoiceSheet.show(requireContext(), "照片来源", Arrays.stream(options).map(item -> item.title).toArray(String[]::new),
                Arrays.asList(options).indexOf(category), which -> { category = options[which]; refresh(false, category == Category.DEMO, false); });
    }

    private void chooseRange(){
        LocalDate today=LocalDate.now();
        ChoiceSheet.show(requireContext(),"回顾时间范围",new String[]{"全部时间","最近 7 天","最近 30 天","最近一年","自定义日期"},-1,at->{
            if(at==0){setRange(null,null);return;}
            if(at<4){setRange(at==1?today.minusDays(6):at==2?today.minusDays(29):today.minusYears(1).plusDays(1),today);return;}
            LocalDate initial=range.start()==null?today:range.start();
            new android.app.DatePickerDialog(requireContext(),(picker,y,m,d)->{
                LocalDate from=LocalDate.of(y,m+1,d);
                LocalDate last=range.end()==null?today:range.end();
                new android.app.DatePickerDialog(requireContext(),(second,ey,em,ed)->{
                    try{setRange(from,LocalDate.of(ey,em+1,ed));}catch(IllegalArgumentException error){Toast.makeText(requireContext(),error.getMessage(),Toast.LENGTH_SHORT).show();}
                },last.getYear(),last.getMonthValue()-1,last.getDayOfMonth()).show();
            },initial.getYear(),initial.getMonthValue()-1,initial.getDayOfMonth()).show();
        });
    }
    private void setRange(LocalDate start,LocalDate end){
        range=new com.memoframe.app.revisit.ReviewRange(start,end);
        stores.preferences.edit().putString("review_start",start==null?"":start.toString()).putString("review_end",end==null?"":end.toString()).apply();
        refresh(false,false,false);
    }
    private void anniversary(){
        View root=getView();if(root==null)return;
        stores.io.execute(()->{
            try{var days=stores.review.anniversaries(LocalDate.now());root.post(()->{
                if(getView()!=root)return;
                if(days.isEmpty()){Toast.makeText(requireContext(),"往年今天还没有照片",Toast.LENGTH_SHORT).show();return;}
                ChoiceSheet.show(requireContext(),"往年今日 · 选择年份",days.stream().map(day->day.date()+" · "+day.count()+" 张").toArray(String[]::new),-1,at->
                        startActivity(RecallActivity.open(requireContext(),"filtered").putExtra("date",days.get(at).date().toString()).putExtra("filter","").putExtra("query","")));
            });}catch(RuntimeException error){root.post(()->{if(getView()==root)Toast.makeText(requireContext(),ToolActivity.errorMessage(error),Toast.LENGTH_SHORT).show();});}
        });
    }

    private void chooseBatch(){
        if(videoMode)return;
        int[] values={10,20,30,50,100};
        ChoiceSheet.show(requireContext(),"每组照片数量",new String[]{"10 张","20 张","30 张","50 张","100 张","自定义（1–100）"},-1,at->{
            if(at<values.length){setBatch(values[at]);return;}
            android.widget.EditText input=new android.widget.EditText(requireContext());
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);input.setText(""+size);
            var dialog=new androidx.appcompat.app.AlertDialog.Builder(requireContext()).setTitle("每组数量 · 1–100 张")
                    .setView(input).setNegativeButton("取消",null).setPositiveButton("保存",null).create();
            dialog.setOnShowListener(v->dialog.getButton(-1).setOnClickListener(button->{
                try{int amount=Integer.parseInt(input.getText().toString());if(amount<1||amount>100)throw new NumberFormatException();setBatch(amount);dialog.dismiss();}
                catch(NumberFormatException invalid){input.setError("请输入 1–100");}
            }));dialog.show();
        });
    }
    private void setBatch(int amount){size=amount;stores.preferences.edit().putInt("batch_size",size).apply();refresh(false,false,false);}

    private void refresh(boolean checkAccess, boolean demo, boolean redraw) {
        int token = ++revision;
        View root = requireView();
        if (scan != null) scan.cancel();
        CancellationSignal cancellation = new CancellationSignal();
        scan = cancellation;
        enabled = stores.preferences.getBoolean(Recalls.ENABLED, true);
        Category scope = category;
        int limit = size;
        boolean show = enabled;
        boolean video=videoMode;
        var selectedRange=range;
        if (show) stores.preferences.edit().putString("review_category", scope.name()).apply();
        menu.setText(scope.title);
        menu.setContentDescription(scope.title + "，选择回顾范围");
        working = true;
        stores.io.execute(() -> {
            try {
                if(video){
                    stores.refreshVideoIndexIfNeeded(cancellation,false);
                    var previews=stores.videos.feed(stores.preferences.getString("video_scope","all"));
                    if(selectedRange.start()!=null)previews.removeIf(clip->clip.captured()<selectedRange.fromMillis()||clip.captured()>=selectedRange.untilMillis());
                    root.post(()->{if(getView()!=root||token!=revision)return;working=false;clips=previews;draw();});return;
                }
                if (show && demo) stores.demo.load(LocalDate.now());
                if (show && checkAccess) stores.refreshMediaIndexIfNeeded(cancellation, n -> {}, false);
                LocalDate today = LocalDate.now();
                List<Photo> group = List.of();
                if (show) group = stores.review.group(scope, today, limit, redraw,selectedRange);
                List<Photo> selected = group;
                root.post(() -> {
                    if (getView() != root || token != revision) return;
                    working = false;
                    photos = selected;
                    draw();
                    if (demo && !photos.isEmpty()) begin();
                });
            } catch (Exception error) {
                root.post(() -> {
                    if (getView() != root || token != revision) return;
                    working = false;
                    Toast.makeText(requireContext(), ToolActivity.errorMessage(error), Toast.LENGTH_SHORT).show();
                });
            }
        });
    }

    private void draw() {
        for(int id:new int[]{R.id.review_photos,R.id.review_videos,R.id.review_screenshots})requireView().findViewById(id).setEnabled(!working);
        menu.setText(videoMode?"竖屏视频回顾":"每组 "+size+" 张 ▾");
        TextView rangeLabel=requireView().findViewById(R.id.home_range);
        var format=java.time.format.DateTimeFormatter.ofPattern("yy/MM/dd");
        rangeLabel.setText(range.start()==null?"全部时间 ▾":range.start().equals(range.end())?range.start().format(format)+" ▾":range.start().format(format)+"–"+range.end().format(format)+" ▾");
        rangeLabel.setTooltipText(range.label());
        rangeLabel.setContentDescription("回顾时间范围："+range.label());
        rangeLabel.setEnabled(true);rangeLabel.setAlpha(1f);
        menu.setEnabled(!videoMode);
        menu.setContentDescription(videoMode?"竖屏视频回顾":"每组照片数量，当前 "+size+" 张");
        if(videoMode){
            ((TextView)requireView().findViewById(R.id.home_category)).setText("视频回顾");
            begin.setText("开始视频回顾");shortcut.setVisibility(View.GONE);change.setVisibility(View.INVISIBLE);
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
        begin.setText(!enabled ? R.string.review_configure : emptyGroup ? R.string.review_select : R.string.begin_review);
        if(enabled&&emptyGroup&&category==Category.SCREENSHOTS){begin.setText("前往图库");((TextView)empty).setText("暂时没有已索引的截图\n先在图库扫描本机照片");}
        shortcut.setVisibility(emptyGroup && enabled ? View.VISIBLE : View.GONE);
        change.setVisibility(photos.size() > 1 ? View.VISIBLE : View.INVISIBLE);
        empty.setVisibility(emptyGroup ? View.VISIBLE : View.GONE);
        if(enabled&&emptyGroup&&category==Category.ALL){
            boolean needsAccess=com.memoframe.app.media.PhotoAccess.scope(requireContext())==com.memoframe.app.media.PhotoAccess.Scope.NONE;
            begin.setText(needsAccess?"授权并自动读取":"重新检索相册");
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

    private void begin() {
        if (working) return;
        if(videoMode){((ReviewHubFragment)requireParentFragment()).show(true);return;}
        if (!enabled) { startActivity(SettingsActivity.open(requireContext())); return; }
        if (photos.isEmpty()) {
            if(com.memoframe.app.media.PhotoAccess.scope(requireContext())==com.memoframe.app.media.PhotoAccess.Scope.NONE){mediaPermission.launch(com.memoframe.app.media.PhotoAccess.permissions());return;}
            if(category==Category.SCREENSHOTS){((MainActivity)requireActivity()).open(2);return;}
            if (category == Category.ALL){stores.preferences.edit().remove("last_media_scan_at").apply();refresh(true,false,false);}
            else { category = Category.ALL; refresh(false, false, false); }
            return;
        }
        startActivity(RecallActivity.open(requireContext(), "group")
                .putExtra("ids", photos.stream().mapToLong(Photo::id).toArray()).putExtra("category", category.name())
                .putExtra("range_start",range.start()==null?"":range.start().toString()).putExtra("range_end",range.end()==null?"":range.end().toString()));
    }

    @Override public void onDestroyView() {
        revision++;
        working = false;
        if (scan != null) scan.cancel();
        super.onDestroyView();
    }
}
