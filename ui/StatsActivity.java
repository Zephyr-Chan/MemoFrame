package com.memoframe.app.ui;

import android.content.Intent;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.View;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Organizer.Totals;

public final class StatsActivity extends AppCompatActivity {
    private int year=java.time.LocalDate.now().getYear();
    private int generation;
    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        if(state!=null)year=state.getInt("year",year);
        setContentView(R.layout.activity_stats);
        MainActivity.inset(findViewById(R.id.root));
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.stats_settings).setOnClickListener(v -> startActivity(SettingsActivity.open(this)));
        findViewById(R.id.stats_year).setOnClickListener(v->{
            int current=java.time.LocalDate.now().getYear();String[] options=new String[10];
            for(int i=0;i<options.length;i++)options[i]=(current-i)+" 年";
            ChoiceSheet.show(this,"回顾年份",options,current-year,at->{year=current-at;history();});
        });
    }

    @Override protected void onResume() {
        super.onResume();
        Stores stores = Stores.get(this);
        history();
        stores.io.execute(() -> {
            try {
                Totals photos = stores.organizer.totals(false), videos = stores.organizer.totals(true);
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    ((ProgressRing)findViewById(R.id.stats_ring)).update(photos.viewed()+videos.viewed(),photos.total()+videos.total());
                    text(findViewById(R.id.root),R.id.stats_pending,R.string.stats_sizes,
                            photos.pending()+videos.pending(),size(photos.pendingBytes()+videos.pendingBytes()));
                    text(findViewById(R.id.root),R.id.stats_trashed,R.string.stats_sizes,
                            photos.trashed()+videos.trashed(),size(photos.trashBytes()+videos.trashBytes()));
                    text(findViewById(R.id.root),R.id.stats_hint,R.string.stats_hint,photos.demos()+videos.demos());
                    ((TextView)findViewById(R.id.stats_hint)).append("。历史仅能补入已知的最后查看日期；完整每日记录从本版开始保存。");
                    bind(findViewById(R.id.stats_photos),photos,false);
                    bind(findViewById(R.id.stats_videos),videos,true);
                });
            } catch (RuntimeException e) {
                runOnUiThread(() -> Toast.makeText(this,ToolActivity.errorMessage(e),Toast.LENGTH_LONG).show());
            }
        });
    }

    private void history(){
        Stores stores=Stores.get(this);int selected=year,token=++generation;
        ((TextView)findViewById(R.id.stats_year)).setText(year+" ▾");
        stores.io.execute(()->{
            try{
                var data=com.memoframe.app.revisit.ActivityHistory.year(stores.db,selected);
                runOnUiThread(()->{
                    if(isDestroyed()||isFinishing()||token!=generation)return;
                    ((TextView)findViewById(R.id.stats_contributions)).setText(data.total()+" 次");
                    ((TextView)findViewById(R.id.stats_streak)).setText("活跃 "+data.active()+" 天   ·   最长连续 "+data.longest()+" 天\n"
                            +java.time.LocalDate.now().getMonthValue()+"月 "+data.month()+" 次   ·   累计 "+data.allTime()+" 次");
                    ((TextView)findViewById(R.id.stats_day)).setText("左右滑动查看全年 · 点击日期查看记录");
                    ((ContributionView)findViewById(R.id.stats_heatmap)).update(data,date->{
                        var day=data.days().getOrDefault(date,new com.memoframe.app.revisit.ActivityHistory.Day(0,0));
                        ((TextView)findViewById(R.id.stats_day)).setText(date+" · 照片 "+day.photos()+" 张 · 视频 "+day.videos()+" 个");
                    });
                    android.widget.HorizontalScrollView scroll=findViewById(R.id.stats_heatmap_scroll);
                    scroll.post(()->{
                        if(selected!=java.time.LocalDate.now().getYear()){scroll.scrollTo(0,0);return;}
                        int day=java.time.LocalDate.now().getDayOfYear();
                        float density=getResources().getDisplayMetrics().density;
                        scroll.scrollTo(Math.max(0,Math.round((day/7f*17+65)*density)-scroll.getWidth()),0);
                    });
                });
            }catch(RuntimeException error){runOnUiThread(()->{if(!isDestroyed()&&token==generation)((TextView)findViewById(R.id.stats_day)).setText(ToolActivity.errorMessage(error));});}
        });
    }
    @Override protected void onSaveInstanceState(Bundle state){state.putInt("year",year);super.onSaveInstanceState(state);}

    private String size(long bytes) { return Formatter.formatFileSize(this,bytes); }
    private void text(View root, int id, int label, Object... values) {
        ((TextView)root.findViewById(id)).setText(getString(label,values));
    }
    private void bind(View pane, Totals items, boolean video) {
        text(pane,R.id.stat_title,video?R.string.stats_video_sum:R.string.stats_photo_sum,items.total());
        text(pane,R.id.stat_heart,R.string.stats_favorites,items.favorite());
        text(pane,R.id.stat_seen,R.string.stats_seen,items.viewed(),items.total()-items.viewed());
        text(pane,R.id.stat_pending,R.string.stats_pending,items.pending(),size(items.pendingBytes()));
        text(pane,R.id.stat_gone,R.string.stats_detail,items.trashed(),size(items.trashBytes()));
        ((ProgressBar)pane.findViewById(R.id.stat_progress)).setProgress(items.total()==0?0:
                Math.round(1000f*items.viewed()/items.total()),true);
        pane.findViewById(R.id.stat_queue).setOnClickListener(v -> startActivity(video ?
                new Intent(this,VideoQueueActivity.class) : MediaActivity.open(this,"trash")));
    }
}
