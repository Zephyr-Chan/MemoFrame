package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import androidx.appcompat.widget.AppCompatImageView;

/** A quiet paper-cut edge for journal photographs, without bitmap copies. */
final class JournalPhoto extends AppCompatImageView {
    private final Path edge = new Path();
    JournalPhoto(Context context) { super(context); }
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
    @Override protected void onDraw(Canvas canvas) {
        int saved=canvas.save();canvas.clipPath(edge);super.onDraw(canvas);canvas.restoreToCount(saved);
    }
}
