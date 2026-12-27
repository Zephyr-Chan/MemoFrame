package com.memoframe.app.ui;

import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.SearchView;

/** 为输入框设置搜索页面共用的外观与间距。 */
final class SearchStyle {
    /** 直接展开 SearchView 并调整输入区宽度和文字样式。 */
    static void apply(SearchView search) {
        search.setIconifiedByDefault(false);
        search.setMaxWidth(Integer.MAX_VALUE);
        style(search);
    }
    /** 去掉系统搜索框的多余边缘，调整输入提示、图标和文字颜色，让输入区保持舒展。 */
    private static void style(View view) {
        if(view instanceof EditText text) {
            text.setTextSize(14); text.setTextColor(0xff30343c); text.setHintTextColor(0xff9b9fa8);
            text.setSingleLine(true);
        } else if(view instanceof ImageView icon) icon.setColorFilter(0xff5e636d);
        if(view instanceof ViewGroup group) for(int i=0;i<group.getChildCount();i++) style(group.getChildAt(i));
    }
}
