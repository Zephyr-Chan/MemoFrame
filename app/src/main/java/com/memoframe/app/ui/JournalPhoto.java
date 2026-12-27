package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import androidx.appcompat.widget.AppCompatImageView;

/** 为手账页面绑定照片与相应的图文展示样式。
 * A quiet paper-cut edge for journal photographs, without bitmap copies. */
final class JournalPhoto extends AppCompatImageView {
    private final Path edge = new Path();
    /** 将上下文和布局参数传给父控件，沿用 Android 默认的创建流程。 */
    JournalPhoto(Context context) { super(context); }
    /** 视图宽高改变后重新换算内容范围，使绘制与点击使用同一坐标系。 */
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh) {
        super.onSizeChanged(w,h,oldw,oldh);
        float radius=5*getResources().getDisplayMetrics().density;
        edge.reset();edge.setFillType(Path.FillType.EVEN_ODD);
        edge.addRect(0,0,w,h,Path.Direction.CW);
        for(float x=radius;x<w;x+=radius*2.8f) {
            edge.addCircle(x,0,radius,Path.Direction.CW);
            edge.addCircle(x,h,radius,Path.Direction.CW);
        }
    }
    /** 先让父类绘制基础内容，再按当前视图状态处理前景。 */
    @Override protected void onDraw(Canvas canvas) {
        int saved=canvas.save();canvas.clipPath(edge);super.onDraw(canvas);canvas.restoreToCount(saved);
    }
}
