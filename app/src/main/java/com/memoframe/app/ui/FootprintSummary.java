package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;
import com.memoframe.app.media.PhotoPlaceStore;
import com.memoframe.app.media.PlaceNames;

/** 根据有位置的照片汇总足迹，在地图页展示统计结果。
 * Counts are computed from confirmed photos and cached place names, never from sample totals. */
final class FootprintSummary extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int countries,cities,trips,located,total,cityLocated;
    record Stats(int countries,int cities,int trips,int located,int total,int cityLocated) {}
    /** 把有效照片的地点按国家、城市和拍摄日期分别去重，避免同地多张照片重复计城市。 */
    static Stats compute(Context context,PhotoPlaceStore.Album album,int trips){
        com.memoframe.app.media.OfflineCountries.load(context);
        var names=new PlaceNames(context);
        var countries=new java.util.HashSet<String>();var cities=new java.util.HashSet<String>();
        var regionCache=new java.util.HashMap<String,String>();
        int identified=0;
        for(var photo:album.located()){
            var place=names.cached(photo.latitude(),photo.longitude());
            String key=Math.round(photo.latitude()*100)+":"+Math.round(photo.longitude()*100);
            String region=regionCache.computeIfAbsent(key,k->com.memoframe.app.media.OfflineCountries.at(photo.latitude(),photo.longitude()));
            String country=region.isBlank()?place.country():region;
            if(!country.isBlank())countries.add(country);
            String cityKey=names.cityKey(photo.latitude(),photo.longitude());
            if(!cityKey.isBlank()){cities.add(cityKey);identified++;}
        }
        return new Stats(countries.size(),cities.size(),trips,album.located().size(),album.located().size()+album.missing().size(),identified);
    }
    /** 调用父类初始化视图，再设置本控件显示或接收手势所需的初始状态。 */
    FootprintSummary(Context context,Stats stats) {
        super(context);trips=stats.trips();located=stats.located();total=stats.total();countries=stats.countries();cities=stats.cities();cityLocated=stats.cityLocated();
        setContentDescription(countries+" 个已识别国家或地区，"+cities+" 个城市，"+trips+" 段行程，"+located+" 张定位照片");
    }
    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private float dp(float v) {return v*getResources().getDisplayMetrics().density;}
    /** 配置显示文字和排版。 */
    private void text(Canvas c,String s,float x,float y,int size,int color,boolean bold) {
        paint.setStyle(Paint.Style.FILL); paint.setColor(color);paint.setTextSize(dp(size));
        paint.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT); c.drawText(s,dp(x),dp(y),paint);
    }
    /** 在画布上按先后次序绘制圆角区、圆点、弧线、标签。 */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(0xffffffff); canvas.drawRoundRect(0,0,getWidth(),getHeight(),dp(20),dp(20),paint);
        text(canvas,""+countries,18,44,32,0xff20232c,true);
        float unitX=18+paint.measureText(""+countries)/getResources().getDisplayMetrics().density+8;
        text(canvas,"个国家/地区",unitX,42,13,0xff353842,true);
        text(canvas,"城市已识别 "+cityLocated+" / "+located+" 张",18,66,11,0xff8b8e98,false);
        text(canvas,cities+" 个已识别城市 · "+trips+" 段行程",18,99,12,0xff555b66,false);
        float radius=dp(31),cx=getWidth()-dp(51),cy=dp(57);
        paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(4));paint.setColor(0xffeeedf4);
        canvas.drawCircle(cx,cy,radius,paint);paint.setColor(0xff7952dc);paint.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawArc(cx-radius,cy-radius,cx+radius,cy+radius,-90,total==0?0:360f*located/total,false,paint);
        paint.setStrokeCap(Paint.Cap.BUTT);paint.setStyle(Paint.Style.FILL);paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(Typeface.DEFAULT_BOLD);paint.setTextSize(dp(20));paint.setColor(0xff282b34);
        canvas.drawText(total==0?"—":Math.round(100f*located/total)+"%",cx,cy+dp(2),paint);
        paint.setTypeface(Typeface.DEFAULT);paint.setTextSize(dp(9));paint.setColor(0xff8b8e98);
        canvas.drawText("照片已定位",cx,cy+dp(17),paint);paint.setTextAlign(Paint.Align.LEFT);
    }
}
