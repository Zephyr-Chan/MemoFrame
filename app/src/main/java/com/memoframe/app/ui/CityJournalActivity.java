package com.memoframe.app.ui;

import android.os.Bundle;
import android.widget.*;
import android.content.Intent;
import com.memoframe.app.media.*;
import java.util.*;
import java.time.YearMonth;
import static com.memoframe.app.ui.PhotoViews.*;

/** 按城市整理拍摄日期和封面，从统计条目进入相应照片。 */
public final class CityJournalActivity extends ToolActivity {
    private static final class City {
        final String key,title;
        final List<Photo> photos=new ArrayList<>();
        final TreeSet<java.time.LocalDate> days=new TreeSet<>();
        final TreeMap<Integer,Integer> years=new TreeMap<>();
        /** 初始化 City，将key、标题保存在实例中。 */
        City(String key,String title){this.key=key;this.title=title;}
        /** 加入当前集合。 */
        void add(Photo photo){
            photos.add(photo);
            if(days.add(photo.date()))years.merge(photo.date().getYear(),1,Integer::sum);
        }
    }
    /** 绑定城市首次和最近拍摄日。可从「城市手账」定位这段界面代码。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);title("城市手账");status.setText("正在汇总你的足迹…");
        run(()->{
            var names=new PlaceNames(this);
            var cities=new HashMap<String,City>();
            for(var item:stores.photoPlaces.album().located()){
                String key=names.cityKey(item.latitude(),item.longitude());
                if(key.isBlank())continue;
                String name=names.cached(item.latitude(),item.longitude()).city();
                cities.computeIfAbsent(key,k->new City(k,name)).add(item.photo());
            }
            var rows=new ArrayList<>(cities.values());
            rows.sort(Comparator.comparingInt((City city)->city.days.size()).reversed().thenComparing(c->c.title));
            return rows;
        },this::show);
    }
    /**
     * 统计有记录的城市数，再为每个城市绑定封面、初访时间和年度分布。
     * 通过 Intent 的 ids、photo、safe_browse 传递这次操作所需参数。
     */
    private void show(List<City> rows){
        status.setText(rows.size()+" 座城市  ·  同一天在同一城市只计一次");
        var scroll=new ScrollView(this);var list=column(this);scroll.addView(list);content(scroll);
        if(rows.isEmpty()){list.addView(text(this,"等待地点识别完成后，再打开城市手账。",16,0xff616875));return;}
        int first=rows.stream().mapToInt(c->c.days.first().getYear()).min().orElse(1970);
        int last=rows.stream().mapToInt(c->c.days.last().getYear()).max().orElse(first);
        var heading=text(this,first+"  —  "+last+"      /      每年记录天数",14,0xff797f89);
        heading.setPadding(0,12,0,24);list.addView(heading);
        for(City city:rows){
            LinearLayout row=new LinearLayout(this);row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0,dp(14),0,dp(14));list.addView(row);
            long saved=stores.preferences.getLong("city_cover_"+city.key,-1);
            var cover=thumbnail(this,city.photos.stream().filter(p->p.id()==saved).findFirst().orElse(city.photos.get(0)));
            cover.setContentDescription("更换"+city.title+"封面");
            row.addView(cover,new LinearLayout.LayoutParams(dp(64),dp(72)));
            cover.setOnClickListener(v->EventDialogs.photos(this,"城市封面",city.photos,1,picked->{
                if(picked.isEmpty())return;
                stores.preferences.edit().putLong("city_cover_"+city.key,picked.get(0).id()).apply();
                PhotoGrid.show(cover,picked.get(0));
            }));
            var info=column(this);info.setPadding(dp(12),0,0,0);row.addView(info,new LinearLayout.LayoutParams(0,-2,1));
            var name=new LinearLayout(this);info.addView(name);
            name.addView(text(this,city.title,19,0xff21242b),new LinearLayout.LayoutParams(0,-2,1));
            name.addView(text(this,city.days.size()+" 天  ›",16,0xff343f46));
            var range=text(this,YearMonth.from(city.days.first())+" 至 "+YearMonth.from(city.days.last())+" · "+city.photos.size()+" 张",12,0xff757881);
            range.setPadding(0,dp(4),0,dp(8));info.addView(range);
            LinearLayout strip=new LinearLayout(this);info.addView(strip);
            int span=last-first+1,slots=Math.min(span,40);
            int[] totals=new int[slots];
            for(var entry:city.years.entrySet())totals[(entry.getKey()-first)*slots/span]+=entry.getValue();
            for(int n:totals){
                var bar=new android.view.View(this);
                int opacity=Math.min(255,60+35*(32-Integer.numberOfLeadingZeros(n)));
                bar.setBackground(roundedBackground(this,n==0?0xffe9ebee:(opacity<<24)|0x00b35b38,4));
                var lp=new LinearLayout.LayoutParams(0,dp(7),1);lp.setMarginEnd(dp(2));strip.addView(bar,lp);
            }
            info.setOnClickListener(v->{
                List<String> choices=new ArrayList<>();choices.add("全部照片");
                city.years.forEach((year,count)->choices.add(year+" 年   ·   "+count+" 天"));
                ChoiceSheet.show(this,city.title,choices.toArray(new String[0]),-1,i->{
                    var years=new ArrayList<>(city.years.keySet());
                    long[] ids=city.photos.stream().filter(p->i==0||p.date().getYear()==years.get(i-1)).limit(1500).mapToLong(Photo::id).toArray();
                    if(ids.length>0)startActivity(new Intent(this,GalleryActivity.class).putExtra("ids",ids).putExtra("photo",ids[0]).putExtra("safe_browse",true));
                });
            });
        }
        list.addView(text(this,"点封面换图，点城市按年份看照片",13,0xff656a77));
    }
}
