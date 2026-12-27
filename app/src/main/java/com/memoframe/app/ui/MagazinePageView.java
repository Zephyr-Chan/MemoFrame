package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.Bitmap;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import com.memoframe.app.data.Stores;
import com.memoframe.app.magazine.Magazine;
import com.memoframe.app.magazine.MagazineRenderer;

/** 将杂志页面按预览区尺寸绘制到屏幕。
 * Preview and export use the same page renderer and page aspect ratio. */
public final class MagazinePageView extends FrameLayout {
    private final Magazine issue;
    private final Magazine.Page page;
    private final ImageView image;
    private final TextView status;
    private Bitmap bitmap;
    private int generation;
    /** 调用父类初始化视图，再设置本控件显示或接收手势所需的初始状态。 */
    public MagazinePageView(Context context,Magazine issue,Magazine.Page page){
        super(context);this.issue=issue;this.page=page;
        setBackgroundColor(0xffe5e2dc);setPadding(12,12,12,12);
        image=new ImageView(context);image.setScaleType(ImageView.ScaleType.FIT_CENTER);addView(image,new LayoutParams(-1,-1));
        status=new TextView(context);status.setText("正在排版…");status.setGravity(android.view.Gravity.CENTER);
        status.setTextColor(0xff6b746d);addView(status,new LayoutParams(-1,-1));
    }
    /** 视图重新显示后恢复与窗口关联的资源。 */
    @Override protected void onAttachedToWindow(){
        super.onAttachedToWindow();int token=++generation;
        Stores.get(getContext()).io.execute(()->{
            try{Bitmap rendered=new MagazineRenderer(getContext()).preview(issue,page,720);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{if(token!=generation||!isAttachedToWindow()){rendered.recycle();return;}
                    bitmap=rendered;image.setImageBitmap(bitmap);status.setVisibility(GONE);});
            }catch(Exception error){new android.os.Handler(android.os.Looper.getMainLooper()).post(()->{if(token==generation)status.setText("页面暂不可预览，请检查照片权限");});}
        });
    }
    /** 视图离开窗口时停止与显示相关的任务，释放旧的界面引用。 */
    @Override protected void onDetachedFromWindow(){
        ++generation;image.setImageDrawable(null);bitmap=null;super.onDetachedFromWindow();
    }
}
