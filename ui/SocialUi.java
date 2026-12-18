package com.memoframe.app.ui;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import com.memoframe.app.media.Photo;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

final class SocialUi {
    static int dp(Context c,int v) {return Math.round(v*c.getResources().getDisplayMetrics().density);}
    static LinearLayout column(Context c) {var v=new LinearLayout(c);v.setOrientation(LinearLayout.VERTICAL);return v;}
    static TextView text(Context c,String value,int size,int color) {
        TextView t=new TextView(c);t.setText(value);t.setTextSize(size);t.setTextColor(color);return t;
    }
    static GradientDrawable paper(Context c,int color,int radius) {
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));return d;
    }
    static String time(long at) {return Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM.dd · HH:mm"));}
    static ImageView image(Context c,Photo photo) {
        ImageView image=new ImageView(c);image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(paper(c,0xffe8e9ee,8));image.setClipToOutline(true);
        PhotoGrid.show(image,photo);return image;
    }
}
