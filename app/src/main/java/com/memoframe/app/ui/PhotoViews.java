package com.memoframe.app.ui;

import android.content.Context;
import android.view.View;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import android.graphics.drawable.GradientDrawable;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ImageView;
import com.memoframe.app.media.Photo;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Shared primitives for the programmatic parts of photo pages. */
public final class PhotoViews {
    private PhotoViews() {}

    public static void inset(View root) {
        int left = root.getPaddingLeft(), top = root.getPaddingTop();
        int right = root.getPaddingRight(), bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, window) -> {
            Insets bars = window.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = window.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + Math.max(bars.bottom, ime.bottom));
            return window;
        });
    }

    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static LinearLayout column(Context context) {
        var column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    static TextView text(Context context, String value, int size, int color) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    static GradientDrawable roundedBackground(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    static String formatPostTime(long timestamp) {
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MM.dd · HH:mm"));
    }

    static TextView addAction(Context context, LinearLayout row) {
        var item = text(context, "", 16, 0xff34394d);
        item.setGravity(android.view.Gravity.CENTER);
        item.setBackground(roundedBackground(context, 0xfff4f5fb, 22));
        var layout = new LinearLayout.LayoutParams(0, dp(context, 48), 1);
        layout.setMarginEnd(dp(context, 6));
        row.addView(item, layout);
        return item;
    }

    static ImageView thumbnail(Context context, Photo photo) {
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(roundedBackground(context, 0xffe8e9ee, 8));
        image.setClipToOutline(true);
        PhotoGrid.show(image, photo);
        return image;
    }

    static ImageView fullImage(Context context) {
        ImageView image=new ImageView(context);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(roundedBackground(context,0xfff4f5f7,10));image.setClipToOutline(true);
        return image;
    }
    static ImageView fullImage(Context context,Photo photo) {
        ImageView image=fullImage(context);image.setContentDescription(photo.name());
        com.bumptech.glide.Glide.with(image).load(photo.uri(context.getFilesDir()))
                .signature(new com.bumptech.glide.signature.ObjectKey(photo.id()+":"+photo.modified()+":"+photo.size()))
                .override(1200,1200).fitCenter().into(image);
        return image;
    }
}
