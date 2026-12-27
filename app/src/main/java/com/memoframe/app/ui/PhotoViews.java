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

/** 封装动态布局的文字、尺寸和图片控件，统一动态按钮的图标与计数。
 * Shared primitives for the programmatic parts of photo pages. */
public final class PhotoViews {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private PhotoViews() {}

    /** 将状态栏与导航栏占用的安全区域应用到页面边距。 */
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

    /** 根据当前屏幕密度，把布局所用的 dp 换算成像素。 */
    public static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    /** 创建用于纵向排列内容的容器。 */
    static LinearLayout column(Context context) {
        var column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    /** 创建文字控件并设置字号、文字颜色，返回给上层排版。 */
    static TextView text(Context context, String value, int size, int color) {
        TextView label = new TextView(context);
        label.setText(value);
        label.setTextSize(size);
        label.setTextColor(color);
        return label;
    }

    /** 按颜色和圆角半径建立控件背景。 */
    static GradientDrawable roundedBackground(Context context, int color, int radius) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(context, radius));
        return shape;
    }

    /** 把动态发布时间转为列表中的日期文案。 */
    static String formatPostTime(long timestamp) {
        return Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MM.dd · HH:mm"));
    }

    /** 给行内的互动按钮分配相同宽度并居中排列图标和数字，点击热区覆盖整个按钮。 */
    static TextView addPostAction(LinearLayout row) {
        var c = row.getContext();
        TextView item = text(c,"",13,0xff53596b);
        item.setGravity(android.view.Gravity.CENTER);
        item.setSingleLine();
        item.setBackgroundResource(android.R.drawable.list_selector_background);
        row.addView(item,new LinearLayout.LayoutParams(0,dp(c,48),1));
        return item;
    }

    // 每次都从当前标签创建图文内容，避免复用旧卡片时把图标和数字重复拼接。
    /** 为这次的标签重新设置图标、文字和颜色，整段替换旧文本，避免复用时累加图标。 */
    static void bindPostAction(TextView view, String label, int resource, int tint) {
        var icon = view.getContext().getDrawable(resource).mutate();
        int side = dp(view.getContext(),18);
        icon.setBounds(0,0,side,side);
        icon.setTint(tint);
        var caption = new android.text.SpannableString("  "+label);
        caption.setSpan(new android.text.style.ImageSpan(icon, android.text.style.DynamicDrawableSpan.ALIGN_CENTER),
                0,1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(caption);
        view.setTextColor(tint);
    }

    /** 在当前容器加入可点击的操作控件。 */
    static TextView addAction(Context context, LinearLayout row) {
        var item = text(context, "", 16, 0xff34394d);
        item.setGravity(android.view.Gravity.CENTER);
        item.setBackground(roundedBackground(context, 0xfff4f5fb, 22));
        var layout = new LinearLayout.LayoutParams(0, dp(context, 48), 1);
        layout.setMarginEnd(dp(context, 6));
        row.addView(item, layout);
        return item;
    }

    /** 把请求尺寸限定在列表预览需要的范围，裁切到目标控件，滚动时复用图片缓存。 */
    static ImageView thumbnail(Context context, Photo photo) {
        ImageView image = new ImageView(context);
        image.setScaleType(ImageView.ScaleType.CENTER_CROP);
        image.setBackground(roundedBackground(context, 0xffe8e9ee, 8));
        image.setClipToOutline(true);
        PhotoGrid.show(image, photo);
        return image;
    }

    /** 创建按原图宽高比显示的大图控件，让 View 根据照片尺寸调整占用区域。 */
    static ImageView fullImage(Context context) {
        ImageView image=new ImageView(context);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        image.setBackground(roundedBackground(context,0xfff4f5f7,10));image.setClipToOutline(true);
        return image;
    }
    /** 先得到用于大图的基础控件，再为这张照片补上读屏说明并绑定图片。 */
    static ImageView fullImage(Context context,Photo photo) {
        ImageView image=fullImage(context);image.setContentDescription(photo.name());
        com.bumptech.glide.Glide.with(image).load(photo.uri(context.getFilesDir()))
                .signature(new com.bumptech.glide.signature.ObjectKey(photo.id()+":"+photo.modified()+":"+photo.size()))
                .override(1200,1200).fitCenter().into(image);
        return image;
    }
}
