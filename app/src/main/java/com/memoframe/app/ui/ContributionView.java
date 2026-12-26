package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import com.memoframe.app.revisit.ActivityHistory;
import java.time.LocalDate;
import java.util.Map;
import java.util.function.Consumer;

/** Seven calendar rows, one column per week, with selectable contribution days. */
public final class ContributionView extends View {
    private static final int[] COLORS={0xffedf0f2,0xffbee5cc,0xff7bc99a,0xff3d9d6b,0xff236747};
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Map<LocalDate,ActivityHistory.Day> days=Map.of();
    private int year=LocalDate.now().getYear();
    private LocalDate start,selected;
    private Consumer<LocalDate> choose=ignored->{};
    public ContributionView(Context c,AttributeSet a){super(c,a);setWillNotDraw(false);setBackgroundColor(0xffffffff);setYearStart();setContentDescription("每日回顾活动热力图，左右滑动查看全年，点击日期查看数量");}
    private void setYearStart(){LocalDate first=LocalDate.of(year,1,1);start=first.minusDays(first.getDayOfWeek().getValue()-1);}
    void update(ActivityHistory.Year value,Consumer<LocalDate> listener){year=value.year();days=value.days();choose=listener;selected=null;setYearStart();invalidate();}
    private float dp(float n){return n*getResources().getDisplayMetrics().density;}
    @Override protected void onMeasure(int widthSpec,int heightSpec) {
        // HorizontalScrollView supplies UNSPECIFIED width; View's default can become zero.
        setMeasuredDimension(resolveSize(Math.round(dp(940)),widthSpec),
                resolveSize(Math.round(dp(180)),heightSpec));
    }
    @Override protected void onDraw(Canvas canvas){
        super.onDraw(canvas);paint.setTypeface(android.graphics.Typeface.DEFAULT);paint.setTextSize(dp(10));paint.setColor(0xff89918e);
        canvas.drawText("一",0,dp(40),paint);canvas.drawText("三",0,dp(74),paint);canvas.drawText("五",0,dp(108),paint);
        LocalDate end=LocalDate.of(year,12,31);int columns=(int)java.time.temporal.ChronoUnit.DAYS.between(start,end)/7+1;
        int lastMonth=0;
        for(int col=0;col<columns;col++)for(int row=0;row<7;row++){
            LocalDate date=start.plusDays(col*7L+row);if(date.getYear()!=year)continue;
            float x=dp(25+col*17),y=dp(28+row*17);
            if(date.getMonthValue()!=lastMonth){paint.setColor(0xff89918e);canvas.drawText(date.getMonthValue()+"月",x,dp(16),paint);lastMonth=date.getMonthValue();}
            var day=days.get(date);int amount=day==null?0:day.total();
            int level=amount==0?0:amount<4?1:amount<9?2:amount<16?3:4;
            paint.setColor(COLORS[level]);paint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(x,y,x+dp(14),y+dp(14),dp(2),dp(2),paint);
            if(date.equals(selected)){paint.setColor(0xff172f24);paint.setStrokeWidth(dp(1.5f));paint.setStyle(Paint.Style.STROKE);
                canvas.drawRoundRect(x-dp(1),y-dp(1),x+dp(15),y+dp(15),dp(3),dp(3),paint);paint.setStyle(Paint.Style.FILL);}
        }
        paint.setColor(0xff89918e);canvas.drawText("少",dp(720),dp(170),paint);
        for(int i=0;i<COLORS.length;i++){paint.setColor(COLORS[i]);canvas.drawRoundRect(dp(741+i*18),dp(158),dp(755+i*18),dp(172),dp(2),dp(2),paint);}
        paint.setColor(0xff89918e);canvas.drawText("多",dp(840),dp(170),paint);
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        if(event.getActionMasked()==MotionEvent.ACTION_UP){
            int col=(int)Math.floor((event.getX()-dp(25))/dp(17)),row=(int)Math.floor((event.getY()-dp(28))/dp(17));
            if(col>=0&&row>=0&&row<7){LocalDate date=start.plusDays(col*7L+row);
                if(date.getYear()==year&&!date.isAfter(LocalDate.now())){selected=date;performClick();choose.accept(date);invalidate();}}
        }return true;
    }
    @Override public boolean performClick(){super.performClick();return true;}
}
