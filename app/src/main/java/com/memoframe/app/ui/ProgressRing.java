package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import com.memoframe.app.R;

/** 在自定义 View 上按进度绘制圆环。 */
public final class ProgressRing extends View {
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int percent;
    /** 将上下文和布局参数传给父控件，沿用 Android 默认的创建流程。 */
    public ProgressRing(Context context, AttributeSet attrs) { super(context,attrs); }
    /** 同步当前记录的新状态，调用 invalidate 让系统安排重绘。 */
    void update(long seen, long total) {
        percent = total == 0 ? 0 : Math.round(100f * seen / total);
        setContentDescription("已浏览 " + seen + " 项，共 " + total + " 项");
        invalidate();
    }
    /** 在画布上按先后次序绘制圆点、弧线、标签。 */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float d = Math.min(getWidth(),getHeight()), center = d/2, inset = .045f*d;
        brush.setStyle(Paint.Style.STROKE);
        brush.setStrokeWidth(inset*1.55f);
        brush.setStrokeCap(Paint.Cap.ROUND);
        brush.setColor(0x35ffffff);
        canvas.drawCircle(center,center,center-inset,brush);
        brush.setColor(0xff9bdeff);
        if (percent>0) canvas.drawArc(inset,inset,d-inset,d-inset,-90,percent*3.6f,false,brush);
        brush.setTextAlign(Paint.Align.CENTER);
        brush.setStyle(Paint.Style.FILL);
        brush.setColor(0xffffffff);
        brush.setTextSize(.23f*d);
        canvas.drawText(percent+"%",center,center+.02f*d,brush);
        brush.setTextSize(.115f*d);
        canvas.drawText(getResources().getString(R.string.stats_view),center,center+.21f*d,brush);
    }
}
