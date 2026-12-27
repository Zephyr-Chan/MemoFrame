package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import com.memoframe.app.trip.TripPoint;
import java.util.ArrayList;
import java.util.List;

/** 将行程坐标投影到视图，绘制点位和线路。
 * An offline, native coordinate map for the trip's photo places and recorded route. */
public final class TripMapView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<TripPoint> points = new ArrayList<>();
    private final float density;
    private final RectF bounds = new RectF();

    /** 把省略的参数补成默认值，再调用同类的完整构造方法。 */
    public TripMapView(Context context) { this(context, null); }
    /** 调用父类初始化视图，再设置本控件显示或接收手势所需的初始状态。 */
    public TripMapView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        setMinimumHeight(dp(245));
        setContentDescription("行程坐标地图");
    }

    /** 替换轨迹点集合并请求重绘，使线路对应刚才取得的定位数据。 */
    public void setPoints(List<TripPoint> places) {
        points.clear();
        points.addAll(places);
        invalidate();
    }

    /** 在画布上按先后次序绘制圆角区、线段、标签、路径。 */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float inset = dp(3);
        bounds.set(inset, inset, getWidth() - inset, getHeight() - inset);
        paint.setColor(0xffedf1eb);
        canvas.drawRoundRect(bounds, dp(22), dp(22), paint);
        float left = bounds.left + dp(21), top = bounds.top + dp(21);
        float right = bounds.right - dp(21), bottom = bounds.bottom - dp(21);
        paint.setColor(0xffdce4db);
        paint.setStrokeWidth(dp(1));
        paint.setStyle(Paint.Style.STROKE);
        for (int i = 1; i <= 4; i++) {
            float x = left + (right - left) * i / 5f;
            float y = top + (bottom - top) * i / 5f;
            canvas.drawLine(x, top, x, bottom, paint);
            canvas.drawLine(left, y, right, y, paint);
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xff7c877e);
        paint.setTextSize(dp(11));
        paint.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        canvas.drawText("N", right - dp(7), top + dp(12), paint);

        if (points.isEmpty()) {
            paint.setColor(0xff747d74);
            paint.setTextSize(dp(14));
            String label = "添加照片地点或开启路线记录";
            canvas.drawText(label, bounds.centerX() - paint.measureText(label) / 2, bounds.centerY(), paint);
            return;
        }
        double minLat = points.stream().mapToDouble(TripPoint::latitude).min().orElse(0);
        double maxLat = points.stream().mapToDouble(TripPoint::latitude).max().orElse(0);
        double minLon = points.stream().mapToDouble(TripPoint::longitude).min().orElse(0);
        double maxLon = points.stream().mapToDouble(TripPoint::longitude).max().orElse(0);
        double latSpan = Math.max(0.002, maxLat - minLat), lonSpan = Math.max(0.002, maxLon - minLon);
        double padLat = latSpan * .18, padLon = lonSpan * .18;
        minLat -= padLat; maxLat += padLat; minLon -= padLon; maxLon += padLon;
        float width = right - left, height = bottom - top;
        double fit = Math.min(width / (maxLon - minLon), height / (maxLat - minLat));
        double plotLon = (width - (maxLon - minLon) * fit) / 2.0;
        double plotLat = (height - (maxLat - minLat) * fit) / 2.0;
        ArrayList<float[]> coordinates = new ArrayList<>();
        for (TripPoint point : points) {
            float x = (float) (left + plotLon + (point.longitude() - minLon) * fit);
            float y = (float) (bottom - plotLat - (point.latitude() - minLat) * fit);
            coordinates.add(new float[]{x, y});
        }
        if (coordinates.size() > 1) {
            Path route = new Path();
            route.moveTo(coordinates.get(0)[0], coordinates.get(0)[1]);
            for (int i = 1; i < coordinates.size(); i++) route.lineTo(coordinates.get(i)[0], coordinates.get(i)[1]);
            paint.setColor(0xff315f55);
            paint.setStrokeWidth(dp(3));
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStyle(Paint.Style.STROKE);
            canvas.drawPath(route, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        for (int i = 0; i < coordinates.size(); i++) {
            float[] point = coordinates.get(i);
            paint.setColor(i == 0 ? 0xffc07d42 : i == coordinates.size() - 1 ? 0xff315f55 : 0xfffbfaf6);
            canvas.drawCircle(point[0], point[1], dp(7), paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setColor(i == 0 || i == coordinates.size() - 1 ? 0xffffffff : 0xff315f55);
            paint.setStrokeWidth(dp(2));
            canvas.drawCircle(point[0], point[1], dp(7), paint);
            paint.setStyle(Paint.Style.FILL);
        }
        TripPoint first = points.get(0), last = points.get(points.size() - 1);
        paint.setColor(0xff657068);
        paint.setTextSize(dp(10));
        canvas.drawText("起点",
                left, bottom + dp(14), paint);
        if (points.size() > 1) {
            String end = "终点";
            canvas.drawText(end, right - paint.measureText(end), bottom + dp(14), paint);
        }
    }

    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    private int dp(int value) { return Math.round(value * density); }
}
