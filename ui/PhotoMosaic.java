package com.memoframe.app.ui;

import android.content.Context;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;
import java.util.List;
import java.util.function.Consumer;

/** A small two-column preview for the home page. The full library remains independently scrollable. */
final class PhotoMosaic {
    private PhotoMosaic() {}

    static void bind(LinearLayout parent, List<Photo> photos, Consumer<Photo> open) {
        parent.removeAllViews();
        Context context = parent.getContext();
        LinearLayout[] columns = {new LinearLayout(context), new LinearLayout(context)};
        for (int i = 0; i < columns.length; i++) {
            columns[i].setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams column = new LinearLayout.LayoutParams(0, -2, 1);
            if (i == 0) column.rightMargin = dp(context, 5);
            else column.leftMargin = dp(context, 5);
            parent.addView(columns[i], column);
        }
        int[] heights = {174, 128, 128, 174, 160, 128};
        for (int i = 0; i < Math.min(photos.size(), heights.length); i++) {
            Photo photo = photos.get(i);
            FrameLayout tile = new FrameLayout(context);
            tile.setBackgroundResource(R.drawable.home_hero_frame);
            tile.setClipToOutline(true);
            UiMotion.press(tile);
            ImageView image = new ImageView(context);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
            PhotoGrid.show(image, photo);
            tile.setContentDescription(photo.name());
            tile.setOnClickListener(v -> open.accept(photo));
            LinearLayout.LayoutParams item = new LinearLayout.LayoutParams(-1, dp(context, heights[i]));
            item.bottomMargin = dp(context, 10);
            columns[i % 2].addView(tile, item);
        }
        parent.setVisibility(photos.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }
}
