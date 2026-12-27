package com.memoframe.app.ui;

import android.app.DatePickerDialog;
import android.content.Context;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.R;
import com.memoframe.app.revisit.ReviewRange;
import java.time.LocalDate;
import java.util.function.Consumer;

/** 管理起止日期，在确认时把选定范围交给调用页面。
 * A single confirmation sheet keeps both endpoints visible until the range is applied. */
final class DateRangeDialog {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private DateRangeDialog() {}

    /** 让起止日期在同一次对话中调整，校验起始日不晚于结束日后再回传结果。显示后重新绑定确认按钮，校验失败时可留在对话框内修改。 */
    static void show(Context context, String title, ReviewRange initial, String confirm, Consumer<ReviewRange> apply) {
        LocalDate today = LocalDate.now();
        LocalDate[] dates = {initial.start() == null ? today.minusDays(29) : initial.start(),
                initial.end() == null ? today : initial.end()};
        LinearLayout form = new LinearLayout(context);
        form.setOrientation(LinearLayout.VERTICAL);
        int padding = Math.round(20 * context.getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding / 2, padding, 0);
        Button start = new Button(context), end = new Button(context);
        start.setAllCaps(false); end.setAllCaps(false);
        TextView message = new TextView(context);
        message.setTextColor(context.getColor(R.color.muted));
        form.addView(start); form.addView(end); form.addView(message);
        Runnable update = () -> {
            start.setText("开始日期  " + dates[0]);
            end.setText("结束日期  " + dates[1]);
            message.setText(dates[1].isBefore(dates[0]) ? "结束日期不能早于开始日期" : "包含开始和结束当天的照片");
        };
        start.setOnClickListener(v -> pick(context, dates, 0, update));
        end.setOnClickListener(v -> pick(context, dates, 1, update));
        update.run();
        AlertDialog dialog = new AlertDialog.Builder(context).setTitle(title).setView(form)
                .setNegativeButton("取消", null).setPositiveButton(confirm, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (dates[1].isBefore(dates[0])) { message.setText("结束日期不能早于开始日期，请调整"); return; }
            ReviewRange range = new ReviewRange(dates[0], dates[1]);
            dialog.dismiss();
            apply.accept(range);
        }));
        dialog.show();
    }

    /** 从系统或本机地址读取视频名称、时长和拍摄时间，再登记到视频索引。 */
    private static void pick(Context context, LocalDate[] dates, int index, Runnable update) {
        LocalDate initial = dates[index];
        DatePickerDialog picker = new DatePickerDialog(context, (view, year, month, day) -> {
            dates[index] = LocalDate.of(year, month + 1, day);
            update.run();
        }, initial.getYear(), initial.getMonthValue() - 1, initial.getDayOfMonth());
        picker.setTitle(index == 0 ? "选择开始日期" : "选择结束日期");
        picker.show();
    }
}
