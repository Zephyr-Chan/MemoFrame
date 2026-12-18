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

public final class Links {
    public final ScrollView view;
    private final LinearLayout rows;

    public Links(Context context) {
        view = new ScrollView(context);
        rows = new LinearLayout(context);
        rows.setOrientation(LinearLayout.VERTICAL);
        view.addView(rows);
    }

    public void add(String title, String note, Runnable click) {
        add(title, note, null, click);
    }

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
