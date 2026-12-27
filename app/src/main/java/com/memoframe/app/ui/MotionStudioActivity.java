package com.memoframe.app.ui;

import com.memoframe.app.media.MediaOutput;

import android.net.Uri;
import android.os.Bundle;
import android.widget.*;
import android.view.*;
import androidx.activity.result.contract.ActivityResultContracts;
import static com.memoframe.app.ui.PhotoViews.*;

/** 选择素材和片段时间，预览并发起动态影像导出。 */
public final class MotionStudioActivity extends ToolActivity {
    private volatile MotionClip clip;
    private final java.util.concurrent.atomic.AtomicReference<MotionClip> opening=new java.util.concurrent.atomic.AtomicReference<>();
    private final android.os.CancellationSignal cancel=new android.os.CancellationSignal();
    private int revision;
    private boolean exporting,photo;
    private long start,length,cover;
    private ImageView preview;
    private TextView range;
    private SeekBar from,duration,key;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final androidx.activity.result.ActivityResultLauncher<String[]> pick=registerForActivityResult(
            new ActivityResultContracts.OpenDocument(),uri->{if(uri!=null)open(uri,photo);});
    /** 从 Intent 读出入口参数，初始化所选视频与剪辑时长。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);title("动态工坊");menu();
        if(getIntent().getData()!=null)open(getIntent().getData(),false);
    }
    /** 创建操作按钮并设置内边距，随后加入当前容器。 */
    private TextView button(LinearLayout page,String label,Runnable action){
        LinearLayout row=new LinearLayout(this);page.addView(row);
        row.setPadding(0,dp(9),0,0);
        var item=addAction(this,row);item.setText(label);item.setOnClickListener(v->{if(!exporting)action.run();});return item;
    }
    /** 依当前选中素材的可用状态组织剪辑、动态照片和导出入口，导出中避免重复操作。 */
    private void menu(){
        clearActions();status.setText("从视频或实况片段制作循环动图");
        var card=column(this);content(card);
        button(card,"选择视频或实况配对视频",()->select(false));
        button(card,"选择内嵌视频的动态照片",()->select(true));
        var intro=text(this,"支持内嵌 MP4 的动态照片。苹果实况分开保存时，选择对应的 MOV 视频。",14,0xff696b72);
        intro.setPadding(dp(12),dp(24),dp(12),0);card.addView(intro);
    }
    /** 应用当前选中项。 */
    private void select(boolean still){if(exporting)return;photo=still;pick.launch(new String[]{still?"image/*":"video/*"});}
    /** 增加预览请求序号并异步读取素材。旧素材的结果最后完成时先核对序号，不能覆盖当前编辑页。 */
    private void open(Uri uri,boolean embedded){
        if(exporting)return;
        int token=++revision;status.setText("正在读取片段…");
        if(clip!=null){var previous=clip;stores.io.execute(previous::close);clip=null;}
        clearActions();content(new ProgressBar(this));
        run(()->{
            MotionClip source=new MotionClip(getApplicationContext(),uri,embedded);
            opening.set(source);
            if(cancel.isCanceled()){opening.compareAndSet(source,null);source.close();throw new android.os.OperationCanceledException();}
            return source;
        },value->{
            opening.compareAndSet(value,null);if(token!=revision){value.close();return;}
            clip=value;editor();
        },e->{menu();status.setText(e instanceof IllegalArgumentException&&e.getMessage()!=null?e.getMessage():"无法读取，请换一段视频");});
    }
    /** 按片段总长确定开始与结束时间，避免用户把终点拖到起点之前。 */
    private SeekBar range(LinearLayout page,String label,int max,int value){
        var bar=new SeekBar(this);bar.setContentDescription(label);bar.setMax(max);bar.setProgress(value);
        page.addView(bar,new LinearLayout.LayoutParams(-1,dp(44)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            /** 用户拖动时联动刷新时间刻度，导出过程中保持现有选段。 */
            @Override public void onProgressChanged(SeekBar view,int progress,boolean user){if(user&&!exporting)update();}
            /** 开始拖动时不更改媒体，实际处理放在滑块数值改变时。 */
            @Override public void onStartTrackingTouch(SeekBar view){}
            /** 进度变化已在拖动回调中同步，松开时无需重复提交。 */
            @Override public void onStopTrackingTouch(SeekBar view){}
        });return bar;
    }
    /** 把当前视频的预览、选段滑块和成品类型装进同一编辑区域。 */
    private void editor(){
        status.setText("拖动起点、时长与封面  ·  以 0.1 秒调整");
        clearActions();action("更换视频",()->select(false));action("选择实况照片",()->select(true));
        var scroll=new ScrollView(this);var page=column(this);scroll.addView(page);content(scroll);
        preview=new ImageView(this);preview.setBackground(roundedBackground(this,0xff182024,18));preview.setScaleType(ImageView.ScaleType.FIT_CENTER);
        page.addView(preview,new LinearLayout.LayoutParams(-1,dp(256)));
        range=text(this,"",15,0xff223f45);range.setPadding(0,dp(14),0,dp(14));page.addView(range);
        int ticks=(int)Math.min(Integer.MAX_VALUE,clip.duration/100);
        page.addView(text(this,"开始位置",13,0xff707780));from=range(page,"开始位置",ticks-1,0);
        page.addView(text(this,"时长   /   最长 5 秒",13,0xff707780));duration=range(page,"片段时长",Math.min(50,ticks)-1,Math.min(30,ticks)-1);
        page.addView(text(this,"封面帧",13,0xff707780));key=range(page,"封面位置",ticks-1,0);
        update();key.setProgress(duration.getProgress()/2);update();
        button(page,"导出循环 GIF",()->export(false));
        button(page,"保存 Android 动态照片",()->export(true));
        button(page,"重新选素材",()->{revision++;var old=clip;clip=null;stores.io.execute(old::close);menu();});
        page.addView(text(this,"动态照片保留封面与静音短片。部分相册仅展示封面。",13,0xff676e77));
    }
    /** 将素材总时长换算为可拖动的刻度数，同步起止滑块与时间显示。提交延迟操作前先撤掉之前排队的那次，连续输入只执行最后的请求。 */
    private void update(){
        long ticks=clip.duration/100;
        start=from.getProgress()*100L;
        duration.setMax((int)Math.min(50,ticks-from.getProgress())-1);
        length=100L*(duration.getProgress()+1);
        key.setMax(duration.getProgress());cover=start+key.getProgress()*100L;
        range.setText(String.format(java.util.Locale.ROOT,"%.1f – %.1f 秒      封面 %.1f 秒",start/1000d,(start+length)/1000d,cover/1000d));
        int token=++revision;var input=clip;long at=cover;
        handler.removeCallbacksAndMessages(null);
        handler.postDelayed(()->run(()->input.preview(at),pic->{if(revision==token)preview.setImageBitmap(pic);else pic.recycle();},
                error->{if(revision==token)status.setText("该位置无法预览");}),140);
    }
    /** 已经导出时直接返回，接着检查素材及选段边界。锁住编辑入口后在后台生成用户选择的成品。 */
    private void export(boolean motion){
        if(exporting||clip==null)return;
        exporting=true;enableActions(false);from.setEnabled(false);duration.setEnabled(false);key.setEnabled(false);
        MotionClip input=clip;long offset=start,len=length,still=cover;
        status.setText("正在逐帧制作…");
        run(()->MediaOutput.image(this,"MF_"+System.currentTimeMillis()+(motion?".MP.jpg":".gif"),motion?"image/jpeg":"image/gif",out->{
            if(motion)input.motion(this,out,offset,len,still,cancel);else input.gif(out,offset,len,cancel);
            cancel.throwIfCanceled();
        }),uri->done("已保存到相册 · Pictures/MemoFrame"),error->done("导出失败，请更换视频或缩短片段"));
    }
    /** 在处理完成后展示结果与下一步操作。 */
    private void done(String text){
        exporting=false;enableActions(true);from.setEnabled(true);duration.setEnabled(true);key.setEnabled(true);status.setText(text);
    }
    /** 组件销毁前，取消尚未完成的任务、移除排队的界面回调、清空不再使用的引用。 */
    @Override protected void onDestroy(){
        handler.removeCallbacksAndMessages(null);cancel.cancel();
        var pending=opening.getAndSet(null);if(pending!=null)stores.io.execute(pending::close);
        if(clip!=null){var previous=clip;stores.io.execute(previous::close);}
        super.onDestroy();
    }
}
