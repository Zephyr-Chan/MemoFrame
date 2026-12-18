package com.memoframe.app.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.SearchView;

final class SearchStyle {
    static void apply(SearchView search) {
        search.setIconifiedByDefault(false);
        search.setMaxWidth(Integer.MAX_VALUE);
        style(search);
    }
    private static void style(View view) {
        if(view instanceof EditText text) {
            text.setTextSize(14); text.setTextColor(0xff30343c); text.setHintTextColor(0xff9b9fa8);
            text.setSingleLine(true);
        } else if(view instanceof ImageView icon) icon.setColorFilter(0xff5e636d);
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) style(group.getChildAt(i));
    }
}
