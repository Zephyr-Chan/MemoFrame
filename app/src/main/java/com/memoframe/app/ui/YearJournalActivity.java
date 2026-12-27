package com.memoframe.app.ui;

import android.os.Bundle;
import android.graphics.*;
import android.widget.*;
import android.view.*;
import android.animation.ObjectAnimator;
import com.memoframe.app.media.Photo;
import java.util.*;
import static com.memoframe.app.ui.PhotoViews.*;

/** 按年份汇集照片与记录，生成可翻阅的年度手账。 */
public class YearJournalActivity extends ToolActivity {
    private final ArrayList<Photo> sequence=new ArrayList<>();
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private List<Photo> library=List.of();
    private int index,year;
    private boolean playing,visible,yearly;
    private ImageView art,landscape;
    private TextView date,caption,toggle,number;
    private ObjectAnimator turn;
    private LinearLayout tracks;
    private final Runnable advance=()->{
        if(!playing||!visible||sequence.isEmpty())return;
        if(index==sequence.size()-1)play(false);else display(index+1);
    };
    /** 从 Intent 读出入口参数，初始化所选年份的手账。关联操作可从 layout、selectYear 的调用处定位。 */
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        yearly=!getIntent().hasExtra("selection");
        title(yearly?"年度手账":"精选手账");status.setText("正在读取本机照片…");
        run(()->{
            stores.index.photos(new android.os.CancellationSignal());
            return stores.media.journalPhotos();
        },photos->{
            library=photos;
            if(photos.isEmpty()){
                status.setText("还没有可以回顾的照片");
                var empty=column(this);var row=new LinearLayout(this);empty.addView(row);content(empty);
                var go=addAction(this,row);go.setText("打开图库");
                go.setOnClickListener(v->{startActivity(new android.content.Intent(this,com.memoframe.app.MainActivity.class).putExtra("tab",2));finish();});
                return;
            }
            if(!yearly){
                var ids=getIntent().getLongArrayExtra("selection");
                if(ids==null||ids.length>12){status.setText("请选择 1 至 12 张");return;}
                for(long id:ids)
                    photos.stream().filter(p->p.id()==id).findFirst().ifPresent(sequence::add);
                if(sequence.isEmpty()){status.setText("这些照片暂不可用");return;}
                layout();return;
            }
            var years=new TreeSet<Integer>(Comparator.reverseOrder());
            for(Photo p:photos)years.add(p.date().getYear());
            var choices=new ArrayList<>(years);
            action("切换年份",()->ChoiceSheet.show(this,"哪一年的你？",choices.stream().map(Object::toString).toArray(String[]::new),
                    choices.indexOf(year),at->selectYear(choices.get(at))));
            selectYear(choices.get(0));
        });
    }
    /** 列出有照片的年份，切换后按选中年份重新获取手账素材。 */
    private void selectYear(int value){
        year=value;sequence.clear();
        var months=new TreeMap<Integer,List<Photo>>();
        for(Photo p:library)if(p.date().getYear()==value)months.computeIfAbsent(p.date().getMonthValue(),key->new ArrayList<>()).add(p);
        for(var entry:months.entrySet()){
            var candidates=entry.getValue();
            long saved=stores.preferences.getLong("record."+year+"."+entry.getKey(),-1);
            sequence.add(candidates.stream().filter(p->p.id()==saved).findFirst().orElseGet(()->
                    candidates.stream().filter(Photo::favorite).findFirst().orElse(candidates.get(0))));
        }
        layout();
    }
    /** 按可用的年度照片和所选封面组织手账页，绑定文字编辑和自动翻页操作。 */
    private void layout(){
        play(false);if(turn!=null)turn.cancel();index=0;
        var scroll=new ScrollView(this);var page=column(this);scroll.addView(page);
        if(yearly){
            var chooser=new LinearLayout(this);page.addView(chooser);
            library.stream().map(p->p.date().getYear()).distinct().sorted(Comparator.reverseOrder()).limit(3).forEach(value->{
                var yearButton=addAction(this,chooser);yearButton.setText(""+value);
                if(value==year){yearButton.setTextColor(Color.WHITE);yearButton.setBackground(roundedBackground(this,0xff23383b,24));}
                yearButton.setOnClickListener(v->selectYear(value));
            });
            chooser.setPadding(0,0,0,dp(12));
        }
        var sleeve=new FrameLayout(this);sleeve.setBackground(roundedBackground(this,0xff19272f,24));sleeve.setClipToOutline(true);
        page.addView(sleeve,new LinearLayout.LayoutParams(-1,dp(340)));
        landscape=new ImageView(this);
        landscape.setScaleType(ImageView.ScaleType.CENTER_CROP);
        sleeve.addView(landscape,new FrameLayout.LayoutParams(-1,-1));
        var fade=new View(this);
        fade.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x29141b22,0x50111e29,0xf509141e}));
        sleeve.addView(fade,new FrameLayout.LayoutParams(-1,-1));
        var record=new FrameLayout(this);
        int diameter=Math.min(248,Math.max(144,Math.round(getResources().getDisplayMetrics().widthPixels/getResources().getDisplayMetrics().density)-110));
        var lp=new FrameLayout.LayoutParams(dp(diameter),dp(diameter),Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        lp.topMargin=dp(24);sleeve.addView(record,lp);
        var disc=new View(this){
            final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
            final SweepGradient shimmer=new SweepGradient(0,0,new int[]{0xff25272c,0xff737783,0xff18212b,0xff535865,0xff23232b},null);
            /** 将当前年份和选中的照片绘制成手账页面，以这页的播放或编辑状态确定画面。 */
            @Override protected void onDraw(Canvas c){
                float r=getWidth()/2f;c.translate(r,r);
                pen.setColor(0xff090e13);c.drawCircle(0,0,r,pen);
                pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(.9f);
                pen.setShader(shimmer);
                for(float radius=.59f*r;radius<r;radius+=dp(2))c.drawCircle(0,0,radius,pen);
                pen.setShader(null);pen.setStyle(Paint.Style.FILL);
            }
        };
        record.addView(disc);
        art=new ImageView(this);art.setScaleType(ImageView.ScaleType.CENTER_CROP);art.setBackground(roundedBackground(this,0xffdacab5,140));art.setClipToOutline(true);
        int side=dp(Math.round(diameter*.57f));record.addView(art,new FrameLayout.LayoutParams(side,side,Gravity.CENTER));
        var spindle=new View(this);spindle.setBackground(roundedBackground(this,0xfff8f2dc,10));record.addView(spindle,new FrameLayout.LayoutParams(dp(11),dp(11),Gravity.CENTER));
        turn=ObjectAnimator.ofFloat(record,View.ROTATION,0,360);turn.setDuration(14000);turn.setRepeatCount(-1);turn.setInterpolator(new android.view.animation.LinearInterpolator());
        var info=column(this);info.setPadding(dp(20),0,dp(20),dp(18));
        date=text(this,"",24,Color.WHITE);number=text(this,"",12,0xffe4c292);info.addView(number);info.addView(date);
        sleeve.addView(info,new FrameLayout.LayoutParams(-1,-2,Gravity.BOTTOM));
        record.setOnClickListener(v->play(!playing));
        sleeve.setOnClickListener(v->{
            play(false);startActivity(new android.content.Intent(this,GalleryActivity.class)
                    .putExtra("ids",sequence.stream().mapToLong(Photo::id).toArray()).putExtra("photo",sequence.get(index).id()).putExtra("safe_browse",true));
        });record.setContentDescription("播放或暂停手账");
        LinearLayout controls=new LinearLayout(this);controls.setPadding(0,dp(14),0,dp(10));page.addView(controls);
        var prev=addAction(this,controls);prev.setText("上一页");prev.setOnClickListener(v->display(Math.floorMod(index-1,sequence.size())));
        toggle=addAction(this,controls);toggle.setOnClickListener(v->play(!playing));
        var next=addAction(this,controls);next.setText("下一页");next.setOnClickListener(v->display((index+1)%sequence.size()));
        caption=text(this,"",19,0xff283037);caption.setTypeface(Typeface.SERIF);caption.setPadding(8,dp(8),8,dp(14));
        page.addView(caption);caption.setOnClickListener(v->write());
        var tools=new LinearLayout(this);page.addView(tools);
        var swap=addAction(this,tools);swap.setText("换照片");swap.setOnClickListener(v->replace());
        var note=addAction(this,tools);note.setText("写一笔");note.setOnClickListener(v->write());
        var print=addAction(this,tools);print.setText("排成海报");print.setOnClickListener(v->{
            play(false);
            startActivity(new android.content.Intent(this,EditorialActivity.class)
                    .putExtra("selection",sequence.stream().mapToLong(Photo::id).toArray()).putExtra("title",yearly?year+" · 那些日子":"我的影像集")
                    .putExtra("note",memo(sequence.get(index))));
        });
        var strip=new HorizontalScrollView(this);tracks=new LinearLayout(this);strip.addView(tracks);page.addView(strip);
        for(int i=0;i<sequence.size();i++){
            int at=i;var tile=thumbnail(this,sequence.get(i));tile.setContentDescription("第 "+(i+1)+" 页");tile.setOnClickListener(v->display(at));
            var par=new LinearLayout.LayoutParams(dp(74),dp(92));par.setMargins(0,dp(16),dp(6),dp(15));tracks.addView(tile,par);
        }
        content(scroll);display(0);play(true);
    }
    /** 把所选照片与当前编辑状态展示到页面。提交延迟操作前先撤掉之前排队的那次，连续输入只执行最后的请求。 */
    private void display(int at){
        index=at;var p=sequence.get(at);
        PhotoGrid.show(art,p);
        PhotoGrid.show(landscape,p);
        landscape.animate().cancel();landscape.setScaleX(1);landscape.setScaleY(1);
        if(playing)landscape.animate().scaleX(1.06f).scaleY(1.06f).setDuration(4300).start();
        art.animate().cancel();art.setAlpha(.35f);art.animate().alpha(1).setDuration(550).start();
        date.setText(p.date().getYear()+" 年   "+p.date().getMonthValue()+" 月");
        number.setText(String.format(Locale.ROOT,"SIDE  %02d     /     %02d",at+1,sequence.size()));
        caption.setText(memo(p).isBlank()?"给这一天留一句话…":memo(p));
        for(int i=0;i<tracks.getChildCount();i++)tracks.getChildAt(i).setAlpha(i==at?1f:.52f);
        var row=tracks;
        row.post(()->{
            if(row!=tracks||at>=row.getChildCount())return;
            if(row.getParent() instanceof HorizontalScrollView strip)strip.smoothScrollTo(row.getChildAt(at).getLeft()-strip.getWidth()/2+dp(37),0);
        });
        status.setText(yearly?year+" 年 · "+sequence.size()+" 个月有照片 · 右上角换年份":sequence.size()+" 张精选");
        handler.removeCallbacks(advance);if(playing&&visible)handler.postDelayed(advance,4300);
    }
    /** 编辑当前年度手账的附注。 */
    private String memo(Photo photo){return stores.preferences.getString("journal.note."+photo.id(),"");}
    /** 暂停自动播放，读取当前照片的编号和文字，显示这一张的手账编辑框。 */
    private void write(){
        play(false);Photo photo=sequence.get(index);
        EditText input=new EditText(this);input.setText(memo(photo));input.setHint("今天，最想记住的是…");
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(160)});
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(photo.date().toString()).setView(input)
                .setNegativeButton("取消",null).setPositiveButton("保存",(d,w)->{
                    stores.preferences.edit().putString("journal.note."+photo.id(),input.getText().toString().trim()).apply();display(index);
                }).show();
    }
    /** 用本次选中的照片替换正在编辑的手账位置，刷新后确认封面与顺序。 */
    private void replace(){
        play(false);int month=sequence.get(index).date().getMonthValue();
        var choices=library.stream().filter(p->yearly?p.date().getYear()==year&&p.date().getMonthValue()==month:!sequence.contains(p)).collect(java.util.stream.Collectors.toList());
        EventDialogs.photos(this,"更换本页照片",choices,1,picked->{
            if(picked.isEmpty())return;
            var p=picked.get(0);sequence.set(index,p);
            PhotoGrid.show((ImageView)tracks.getChildAt(index),p);
            if(yearly)stores.preferences.edit().putLong("record."+year+"."+month,p.id()).apply();
            display(index);
        });
    }
    /** 开始播放当前选中的内容。提交延迟操作前先撤掉之前排队的那次，连续输入只执行最后的请求。 */
    private void play(boolean value){
        playing=value;handler.removeCallbacks(advance);
        if(landscape!=null&&(!playing||!visible))landscape.animate().cancel();
        if(turn==null)return;
        toggle.setText(value?"Ⅱ   暂停":"▶   播放");
        if(value&&visible){
            if(turn.isPaused())turn.resume();else if(!turn.isStarted())turn.start();
            handler.postDelayed(advance,4300);
        }else if(turn.isStarted())turn.pause();
    }
    /** 每次返回前台都调用 play，保证显示的是本次返回时的内容。 */
    @Override protected void onResume(){super.onResume();visible=true;if(playing)play(true);}
    /** 离开可交互状态时暂停当前页面的持续工作。 */
    @Override protected void onPause(){visible=false;play(playing);super.onPause();}
    /** 销毁时取消后台请求，取消后由父页面释放当前界面。 */
    @Override protected void onDestroy(){handler.removeCallbacks(advance);if(turn!=null)turn.cancel();super.onDestroy();}
}
