package com.memoframe.app.ui;

import android.content.Context;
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
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/** Fixed world projection with photo markers. All coordinates use the same scale. */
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
    private float density;

    WorldPhotoMapView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setContentDescription("足迹世界地图，点击照片标记查看影像");
        setBackgroundColor(0xfff3f4f8);
    }

    void photos(List<Located> values, Consumer<List<Located>> selected) {
        clearTargets();
        open = selected;
        Map<String,List<Located>> groups = new LinkedHashMap<>();
        for (Located item : values) {
            String key = String.format(Locale.ROOT,"%.1f:%.1f",item.latitude(),item.longitude());
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(item);
        }
        List<Marker> next = new ArrayList<>();
        for (List<Located> group : groups.values()) {
            Located first = group.get(0);
            long id = first.photo().id();
            next.add(new Marker((float)((first.longitude()+180)/360), (float)((85-first.latitude())/160), List.copyOf(group), id));
            if (targets.size() >= 120) continue;
            CustomTarget<Bitmap> target = new CustomTarget<>(96,96) {
                @Override public void onResourceReady(Bitmap bitmap, Transition<? super Bitmap> transition) {
                    thumbs.put(id,bitmap); invalidate();
                }
                @Override public void onLoadCleared(android.graphics.drawable.Drawable placeholder) {
                    thumbs.remove(id); invalidate();
                }
            };
            targets.add(target);
            Glide.with(this).asBitmap().load(first.photo().uri(getContext().getFilesDir()))
                    .circleCrop().override(96,96).into(target);
        }
        markers = next;
        invalidate();
    }

    private void clearTargets() {
        for (CustomTarget<Bitmap> target : targets) Glide.with(this).clear(target);
        targets.clear(); thumbs.clear();
    }

    @Override protected void onDetachedFromWindow() { clearTargets(); super.onDetachedFromWindow(); }

    private float x(double lon) { return (float)(getWidth()*(lon+180)/360); }
    private float y(double lat) { return (float)(getHeight()*(85-lat)/160); }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(0xfff3f4f8); canvas.drawColor(0xfff3f4f8);
        paint.setColor(0xffdcdfea);
        for (double[] coast : LAND) {
            Path path = new Path();
            path.moveTo(x(coast[0]),y(coast[1]));
            for (int i=2;i<coast.length;i+=2) path.lineTo(x(coast[i]),y(coast[i+1]));
            path.close(); canvas.drawPath(path,paint);
        }
        paint.setColor(0xff7952dc);
        for (Marker marker : markers) {
            float cx=marker.x()*getWidth(), cy=marker.y()*getHeight();
            float r=markers.size()>50 ? 15*density : 21*density;
            paint.setColor(Color.WHITE); canvas.drawCircle(cx,cy,r+3*density,paint);
            Bitmap image=thumbs.get(marker.cover());
            if (image!=null) {
                paint.setColor(Color.WHITE);
                canvas.drawBitmap(image,null,new RectF(cx-r,cy-r,cx+r,cy+r),paint);
            } else { paint.setColor(0xff7952dc); canvas.drawCircle(cx,cy,r,paint); }
            if(marker.photos().size()>1) {
                paint.setColor(0xff5b35c6); canvas.drawCircle(cx+r,cy-r,9*density,paint);
                paint.setColor(Color.WHITE); paint.setTextSize(11*density); paint.setTextAlign(Paint.Align.CENTER);
                canvas.drawText(Integer.toString(marker.photos().size()),cx+r,cy-r+4*density,paint);
                paint.setTextAlign(Paint.Align.LEFT);
            }
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked()!=MotionEvent.ACTION_UP) return true;
        Marker hit=null; float nearest=32*density;
        for (Marker marker : markers) {
            float distance=(float)Math.hypot(event.getX()-marker.x()*getWidth(),event.getY()-marker.y()*getHeight());
            if(distance<nearest) { nearest=distance; hit=marker; }
        }
        if(hit!=null) { performClick(); open.accept(hit.photos()); }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
