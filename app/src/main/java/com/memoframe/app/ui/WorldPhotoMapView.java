package com.memoframe.app.ui;

import android.content.Context;
import com.memoframe.app.media.OfflineCountries;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import com.bumptech.glide.Glide;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import com.memoframe.app.media.PhotoPlaceStore.Located;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/** 将经纬度投影到世界地图，按缩放层级显示照片标记。
 * Fixed world projection with photo markers. All coordinates use the same scale. */
final class WorldPhotoMapView extends View {
    private static final double[][] LAND = {
            {-168,66,-150,72,-137,69,-128,59,-125,50,-117,48,-124,40,-118,33,-111,31,-105,24,-98,19,-90,18,-86,21,-82,26,-80,33,-75,39,-67,47,-61,53,-55,59,-65,65,-80,62,-95,72,-110,72,-130,69,-145,61,-168,66},
            {-81,12,-76,6,-79,-3,-75,-12,-71,-17,-70,-27,-72,-38,-68,-53,-60,-55,-52,-48,-49,-34,-45,-24,-39,-14,-35,-5,-42,1,-51,5,-60,9,-70,12,-81,12},
            {-73,60,-55,59,-45,66,-40,76,-47,83,-58,82,-66,75,-73,60},
            {-11,36,-9,43,-1,50,4,53,10,55,19,60,25,69,31,71,42,67,45,55,35,47,29,42,35,36,26,34,20,38,13,37,10,43,3,43,-2,38,-11,36},
            {-17,35,-9,37,4,37,13,32,22,32,33,25,44,11,51,11,50,2,42,-4,40,-12,34,-18,32,-27,24,-35,18,-34,13,-26,10,-16,2,-5,-7,5,-16,13,-17,35},
            {30,72,47,70,60,65,68,58,77,55,85,58,99,54,108,55,116,50,124,49,132,44,141,50,151,58,162,60,179,65,180,53,162,50,146,43,136,34,127,38,121,31,118,22,110,15,104,3,98,2,96,15,89,22,79,8,73,9,68,23,60,26,56,31,46,28,41,35,35,36,30,44,31,53,30,72},
            {113,-11,125,-13,135,-12,142,-16,151,-23,154,-30,146,-39,135,-38,127,-34,116,-24,113,-11},
            {47,-13,50,-17,49,-25,45,-26,43,-17,47,-13}
    };
    private record Marker(float x, float y, List<Located> photos, long cover) {}
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Map<Long, Bitmap> thumbs = new LinkedHashMap<>();
    private final List<CustomTarget<Bitmap>> targets = new ArrayList<>();
    private List<Marker> markers = List.of();
    private Consumer<List<Located>> open = ignored -> {};
    private float density, zoom=1, panX, panY, lastX,lastY;
    private boolean moved;
    private boolean held;
    private final android.view.GestureDetector gestures;
    private final com.memoframe.app.media.MapCovers covers;
    private static final List<double[]> FALLBACK = java.util.Arrays.asList(LAND);
    private List<Located> allPhotos=List.of();
    private List<Path> mapPaths=List.of();
    private List<double[]> drawnOutlines;
    private int pathWidth,pathHeight;
    private android.view.ScaleGestureDetector scaling;

    /** 先初始化父控件，再为当前视图绑定手势识别与点击回调。 */
    WorldPhotoMapView(Context context) {
        super(context);
        covers=new com.memoframe.app.media.MapCovers(context);
        gestures=new android.view.GestureDetector(context,new android.view.GestureDetector.SimpleOnGestureListener(){
            /** 告诉手势识别器本次按下已接管，后续移动事件才会继续传来。 */
            @Override public boolean onDown(MotionEvent event){return true;}
            /** 在触点停留达到长按时长后触发相应操作。 */
            @Override public void onLongPress(MotionEvent event){
                if(moved||scaling.isInProgress())return;
                Marker hit=hit(event.getX(),event.getY());
                if(hit==null)return;
                held=true;performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                EventDialogs.photos(getContext(),"选择地图封面",hit.photos().stream().map(Located::photo).collect(java.util.stream.Collectors.toList()),1,chosen->{
                    if(chosen.isEmpty())return;covers.choose(chosen.get(0).id());regroup();
                });
            }
        });
        density = getResources().getDisplayMetrics().density;
        setContentDescription("足迹世界地图，点击照片标记查看影像，长按标记更换封面");
        var background=new android.graphics.drawable.GradientDrawable();background.setColor(0xffeaf2f5);
        background.setCornerRadius(18*density);setBackground(background);setClipToOutline(true);
        scaling=new android.view.ScaleGestureDetector(context,new android.view.ScaleGestureDetector.SimpleOnScaleGestureListener(){
            /** 读取本次捏合的缩放变化量，围绕手势焦点更新画面。 */
            @Override public boolean onScale(android.view.ScaleGestureDetector detector){
                float next=Math.max(1,Math.min(128,zoom*detector.getScaleFactor()));
                float factor=next/zoom;
                float fx=detector.getFocusX()-getWidth()/2f;
                float fy=detector.getFocusY()-getHeight()/2f;
                float maxX=getWidth()*(next-1)/2,maxY=getHeight()*(next-1)/2;
                panX=Math.max(-maxX,Math.min(maxX,fx-(fx-panX)*factor));
                panY=Math.max(-maxY,Math.min(maxY,fy-(fy-panY)*factor));
                zoom=next;moved=true;invalidate();return true;
            }
            /** 双指离开后结束缩放状态，后续单指手势按正常浏览处理。 */
            @Override public void onScaleEnd(android.view.ScaleGestureDetector detector){
                regroup();
            }
        });
        if (OfflineCountries.outlines().isEmpty()) {
            com.memoframe.app.data.Stores.get(context).io.execute(() -> {
                OfflineCountries.load(context);
                postInvalidate();
            });
        }
    }

    /** 取得关联照片。 */
    void photos(List<Located> values, Consumer<List<Located>> selected) {
        allPhotos=List.copyOf(values);
        open=selected;
        regroup();
    }

    /** 按当前缩放级别聚合相邻照片，重新选择每个标记的封面。 */
    private void regroup() {
        clearTargets();
        if(getWidth()==0||getHeight()==0)return;
        Map<String,List<Located>> groups = new LinkedHashMap<>();
        for (Located item : allPhotos) {
            double longitudeStep=360*44*density/Math.max(1,getWidth()*zoom);
            double latitudeStep=180*44*density/Math.max(1,getHeight()*zoom);
            String key=(int)Math.floor((item.latitude()+90)/latitudeStep)+":"+(int)Math.floor((item.longitude()+180)/longitudeStep);
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        List<Marker> next = new ArrayList<>();
        for (List<Located> group : groups.values()) {
            Located first = group.get(0);
            long id = covers.cover(group.stream().map(item->item.photo().id()).collect(java.util.stream.Collectors.toList()));
            Located cover=group.stream().filter(item->item.photo().id()==id).findFirst().orElse(first);
            next.add(new Marker((float)((cover.longitude()+180)/360), (float)((90-cover.latitude())/180), List.copyOf(group), id));
            if (targets.size() >= 48) continue;
            CustomTarget<Bitmap> target = new CustomTarget<>(96,96) {
                /** 将异步载入的图片交给仍对应本次请求的视图。 */
                @Override public void onResourceReady(Bitmap bitmap, Transition<? super Bitmap> transition) {
                    thumbs.put(id,bitmap); invalidate();
                }
                /** 图片请求被取消或回收时清除对应的显示引用。 */
                @Override public void onLoadCleared(android.graphics.drawable.Drawable placeholder) {
                    thumbs.remove(id); invalidate();
                }
            };
            targets.add(target);
            Glide.with(this).asBitmap().load(cover.photo().uri(getContext().getFilesDir()))
                    .circleCrop().override(96,96).into(target);
        }
        markers = next;
        invalidate();
    }

    /** 释放上一次地图标记的图片请求，避免旧封面回填到新标记。 */
    private void clearTargets() {
        for (CustomTarget<Bitmap> target : targets) Glide.with(getContext().getApplicationContext()).clear(target);
        targets.clear(); thumbs.clear();
    }

    /** 视图宽高改变后重新换算内容范围，使绘制与点击使用同一坐标系。 */
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){super.onSizeChanged(w,h,oldw,oldh);if(w>0&&h>0)regroup();}

    /** 视图离开窗口时停止与显示相关的任务，释放旧的界面引用。 */
    @Override protected void onDetachedFromWindow() { clearTargets(); super.onDetachedFromWindow(); }
    /** 视图重新进入窗口时按已有照片再次分组，恢复之前释放的封面请求。 */
    @Override protected void onAttachedToWindow() { super.onAttachedToWindow();if(!allPhotos.isEmpty())regroup(); }

    /** 按地图的横向缩放与偏移换算经度所在的屏幕位置。 */
    private float x(double lon) { return (float)(getWidth()*(lon+180)/360); }
    /** 按地图的纵向比例把纬度转成屏幕从上往下的坐标。 */
    private float y(double lat) { return (float)(getHeight()*(90-lat)/180); }

    /** 在画布上按先后次序绘制底色、线段、路径、圆点。 */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(0xffeaf2f5); canvas.drawColor(0xffeaf2f5);
        canvas.save();canvas.translate(getWidth()/2f+panX,getHeight()/2f+panY);canvas.scale(zoom,zoom);canvas.translate(-getWidth()/2f,-getHeight()/2f);
        paint.setColor(0xffdcdfea);
        List<double[]> outlines = OfflineCountries.outlines();
        if (outlines.isEmpty()) outlines = FALLBACK;
        if(drawnOutlines!=outlines || pathWidth!=getWidth() || pathHeight!=getHeight()) {
            List<Path> paths=new ArrayList<>();
            for(double[] coast:outlines) {
                Path outline=new Path();outline.moveTo(x(coast[0]),y(coast[1]));
                for(int i=2;i<coast.length;i+=2)outline.lineTo(x(coast[i]),y(coast[i+1]));
                outline.close();paths.add(outline);
            }
            mapPaths=paths;drawnOutlines=outlines;pathWidth=getWidth();pathHeight=getHeight();
        }
        paint.setColor(0xffd5e1e3);paint.setStrokeWidth(.6f*density/zoom);
        for(int latitude=-60;latitude<=60;latitude+=30)canvas.drawLine(0,y(latitude),getWidth(),y(latitude),paint);
        for(int longitude=-120;longitude<=120;longitude+=60)canvas.drawLine(x(longitude),0,x(longitude),getHeight(),paint);
        for(Path path:mapPaths) {
            paint.setStyle(Paint.Style.FILL);paint.setColor(0xfff4f0e5);canvas.drawPath(path,paint);
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.65f*density/zoom);paint.setColor(0xffb9c7c1);canvas.drawPath(path,paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff7952dc);
        for (Marker marker : markers) {
            float cx=marker.x()*getWidth(), cy=marker.y()*getHeight();
            float r=(markers.size()>50 ? 15*density : 21*density)/zoom;
            paint.setColor(Color.WHITE); canvas.drawCircle(cx,cy,r+3*density/zoom,paint);
            Bitmap image=thumbs.get(marker.cover());
            if (image!=null) {
                paint.setColor(Color.WHITE);
                canvas.drawBitmap(image,null,new RectF(cx-r,cy-r,cx+r,cy+r),paint);
            } else { paint.setColor(0xff7952dc); canvas.drawCircle(cx,cy,r,paint); }
            if(marker.photos().size()>1) {
                paint.setColor(0xff5b35c6); canvas.drawCircle(cx+r,cy-r,9*density/zoom,paint);
                paint.setColor(Color.WHITE); paint.setTextSize(11*density/zoom); paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(Integer.toString(marker.photos().size()),cx+r,cy-r+4*density/zoom,paint);
                paint.setTextAlign(Paint.Align.LEFT);
            }
        }
        canvas.restore();
        paint.setColor(0xff567078);paint.setTextSize(10*density);canvas.drawText("Natural Earth",12*density,getHeight()-10*density,paint);
    }

    /** 把触摸事件分发给手势识别器，并按是否已接管决定后续事件归属。 */
    @Override public boolean onTouchEvent(MotionEvent event) {
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){lastX=event.getX();lastY=event.getY();moved=false;held=false;}
        gestures.onTouchEvent(event);
        scaling.onTouchEvent(event);
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN)return true;
        if(event.getPointerCount()>1){
            moved=true;getParent().requestDisallowInterceptTouchEvent(true);
            if(event.getActionMasked()==MotionEvent.ACTION_POINTER_UP&&event.getPointerCount()==2){
                int other=1-event.getActionIndex();lastX=event.getX(other);lastY=event.getY(other);
            }
        }
        if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&event.getPointerCount()==1&&zoom>1){float dx=event.getX()-lastX,dy=event.getY()-lastY;if(Math.abs(dx)+Math.abs(dy)>3)moved=true;panX=Math.max(-getWidth()*(zoom-1)/2,Math.min(getWidth()*(zoom-1)/2,panX+dx));panY=Math.max(-getHeight()*(zoom-1)/2,Math.min(getHeight()*(zoom-1)/2,panY+dy));lastX=event.getX();lastY=event.getY();getParent().requestDisallowInterceptTouchEvent(true);invalidate();return true;}
        if (event.getActionMasked()!=MotionEvent.ACTION_UP||moved||held) return true;
        Marker hit=hit(event.getX(),event.getY());
        if(hit!=null) { performClick(); open.accept(hit.photos()); }
        return true;
    }
    /** 在画布坐标中检查点击位置是否落在照片标记的交互范围内。 */
    private Marker hit(float screenX,float screenY){
        Marker hit=null; float nearest=32*density/zoom;
        for (Marker marker : markers) {
            float distance=(float)Math.hypot(((screenX-getWidth()/2f-panX)/zoom+getWidth()/2f)-marker.x()*getWidth(),((screenY-getHeight()/2f-panY)/zoom+getHeight()/2f)-marker.y()*getHeight());
            if(distance<nearest) { nearest=distance; hit=marker; }
        }
        return hit;
    }
    /** 通过标准 View 点击入口分发操作，让触摸和辅助功能触发同一行为。 */
    @Override public boolean performClick() { super.performClick(); return true; }
}
