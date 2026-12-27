package com.memoframe.app.ui;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.ImageView;
import com.memoframe.app.R;
import com.memoframe.app.media.Photo;

/** 用纵向容器组装可点击的工具行和说明文字。 */
public final class Links {
    public final ScrollView view;
    private final LinearLayout rows;

    /** 创建 Links，保存context供后续方法使用。 */
    public Links(Context context) {
        view = new ScrollView(context);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        view.addView(rows);
    }

    /** 没有封面时给图片参数传 null，使用同一行布局展示标题和说明。 */
    public void add(String title, String note, Runnable click) {
        add(title, note, null, click);
    }

    /** 从 row_link.xml 加载一行，按图像是否存在设置缩略图区域，并把整行点击交给传入动作。 */
    public void add(String title, String note, Photo photo, Runnable click) {
        View row = LayoutInflater.from(rows.getContext()).inflate(R.layout.row_link, rows, false);
        if (photo != null) {
            ImageView cover = row.findViewById(R.id.row_cover);
            cover.setClipToOutline(true);
            cover.setVisibility(View.VISIBLE);
            PhotoGrid.show(cover, photo);
        }
        ((TextView) row.findViewById(R.id.row_title)).setText(title);
        TextView noteView = row.findViewById(R.id.row_note);
        noteView.setText(note);
        noteView.setVisibility(note.isEmpty() ? View.GONE : View.VISIBLE);
        row.setOnClickListener(view -> click.run());
        rows.addView(row);
    }
}
