package com.memoframe.app.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.LayoutInflater;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.memoframe.app.R;
import java.util.function.IntConsumer;

/** 统一展示选项列表，把用户选中的位置回传给发起页面。
 * Small option lists shared by the deck, library and settings. */
final class ChoiceSheet {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private ChoiceSheet() {}

    /** 为未指定的说明或选中项传入默认参数，再调用完整选项面板。 */
    static void show(Context context, String title, String[] labels, int selected, IntConsumer choose) {
        show(context, title, "", labels, selected, choose);
    }

    /** 按标题、说明和选项创建选择弹层，标记当前值，点击后回传选项下标。后台结果到达时如果页面已经关闭，就跳过本次界面更新。 */
    static void show(Context context, String title, String note, String[] labels, int selected, IntConsumer choose) {
        if (context instanceof android.app.Activity activity && (activity.isFinishing() || activity.isDestroyed())) return;
        Dialog dialog = new Dialog(context);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setContentView(R.layout.dialog_choice);
        dialog.setCanceledOnTouchOutside(true);
        ((TextView) dialog.findViewById(R.id.choice_title)).setText(title);
        if (!note.isEmpty()) {
            TextView detail = dialog.findViewById(R.id.choice_note);
            detail.setText(note);
            detail.setVisibility(android.view.View.VISIBLE);
        }
        LinearLayout list = dialog.findViewById(R.id.choice_list);
        for (int i = 0; i < labels.length; i++) {
            int at = i;
            TextView row = (TextView) LayoutInflater.from(context).inflate(R.layout.row_choice, list, false);
            row.setText(labels[i]);
            if (selected == i) {
                row.setSelected(true);
                row.setTextColor(context.getColor(R.color.accent));
                row.setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_check, 0);
                row.setBackgroundResource(R.drawable.action_soft);
            }
            row.setOnClickListener(v -> {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                dialog.dismiss();
                if (!(context instanceof android.app.Activity activity) || (!activity.isFinishing() && !activity.isDestroyed())) choose.accept(at);
            });
            list.addView(row);
        }
        Window window = dialog.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        window.setGravity(Gravity.BOTTOM);
        window.setWindowAnimations(android.R.style.Animation_InputMethod);
        window.setDimAmount(.42f);
        dialog.show();
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }
}
