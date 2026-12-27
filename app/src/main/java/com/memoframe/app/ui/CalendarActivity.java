package com.memoframe.app.ui;

import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.GridLayout;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.bumptech.glide.Glide;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Organizer.Period;
import java.io.File;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

/** 用拍摄日期生成月历，点击有内容的日期查看照片。 */
public final class CalendarActivity extends AppCompatActivity {
    private Stores stores;
    private YearMonth month;
    private LocalDate selectedDay;
    private Map<LocalDate,Period> monthDays = Map.of();
    private Map<YearMonth,Period> yearMonths = Map.of();
    private com.memoframe.app.media.Organizer calendar;
    private boolean accessReady;
    private int generation;
    private boolean pick;
    private boolean yearMode;
    private CancellationSignal scan;

    /** 从 activity_month.xml 绑定页面控件。关联操作可从 shiftDate、setMode 的调用处定位。 */
    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        setContentView(R.layout.activity_month);
        PhotoViews.inset(findViewById(R.id.root));
        stores = Stores.get(this);
        calendar = stores.organizer.filtered(getIntent().getStringExtra("filter"),
                getIntent().getStringExtra("query"));
        pick = getIntent().getBooleanExtra("pick", false);
        if (state != null && state.containsKey("month")) month = YearMonth.parse(state.getString("month"));
        if (state != null && state.containsKey("selectedDay")) selectedDay = LocalDate.parse(state.getString("selectedDay"));
        if (selectedDay == null && getIntent().hasExtra("selected_date")) {
            selectedDay = LocalDate.parse(getIntent().getStringExtra("selected_date"));
            month = YearMonth.from(selectedDay);
        }
        yearMode = state != null && state.getBoolean("yearMode", false);
        View confirm = findViewById(R.id.confirm_date);
        confirm.setVisibility(pick ? View.VISIBLE : View.GONE);
        confirm.setEnabled(false);
        confirm.setOnClickListener(v -> {
            if (selectedDay == null || yearMode) return;
            setResult(RESULT_OK, new Intent().putExtra("date", selectedDay.toString()));
            finish();
        });
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.date_back).setOnClickListener(v -> shiftDate(-1));
        findViewById(R.id.date_next).setOnClickListener(v -> shiftDate(1));
        findViewById(R.id.month_now).setOnClickListener(v -> setMode(!yearMode));
        findViewById(R.id.month_title).setOnClickListener(v -> choosePeriod());
        updateModeLabel();
        LinearLayout week = findViewById(R.id.week);
        for (char c : "一二三四五六日".toCharArray()) {
            TextView label = new TextView(this);
            label.setText(String.valueOf(c));
            label.setTextColor(getColor(R.color.muted));
            label.setGravity(Gravity.CENTER);
            week.addView(label,new LinearLayout.LayoutParams(0,-1,1f));
        }
    }

    /** 页面恢复时重新核对月历和年份切换。具体入口见 showCalendar。 */
    @Override protected void onResume() {
        super.onResume();
        if (scan != null) scan.cancel();
        scan = new CancellationSignal();
        CancellationSignal current = scan;
        accessReady = false;
        ScreenTasks.run(this, () -> {
            stores.index.photos(current);
            return current;
        }, signal -> showCalendar(signal, null), error -> showCalendar(current, error));
    }

    /** 显示选定时间段对应的月历。 */
    private void showCalendar(CancellationSignal signal, Exception error) {
        if (scan != signal || signal.isCanceled()) return;
        accessReady = true;
        if (error != null) summary(ScreenTasks.errorMessage(error));
        load(month);
    }

    /** 查询当前年份的各月统计，月份格子下钻到所选月份的照片。 */
    private void months() {
        if (!accessReady) return;
        ScreenTasks.run(this, calendar::months, list -> {
            if (list.isEmpty()) { summary(getString(R.string.month_none)); return; }
            String[] months = list.stream().map(key -> getString(R.string.month_label,
                    key.getYear(), key.getMonthValue())).toArray(String[]::new);
            ChoiceSheet.show(this, getString(R.string.month_select), months, list.indexOf(month), at -> load(list.get(at)));
        }, error -> summary(ScreenTasks.errorMessage(error)));
    }

    /** 读取有照片的年份及各年数量，为长时间跨度选择年份。 */
    private void years() {
        if (!accessReady) return;
        ScreenTasks.run(this, calendar::years, list -> {
            if (list.isEmpty()) { summary(getString(R.string.month_none)); return; }
            String[] labels = list.stream().map(String::valueOf).toArray(String[]::new);
            int selected = selectedDay == null ? 0 : Math.max(0, list.indexOf(selectedDay.getYear()));
            ChoiceSheet.show(this, "选择年份", labels, selected, at -> {
                selectedDay = LocalDate.of(list.get(at), 1, 1);
                load(YearMonth.from(selectedDay));
            });
        }, error -> summary(ScreenTasks.errorMessage(error)));
    }

    /** 打开当前统计模式对应的日期选项。 */
    private void choosePeriod() { if (yearMode) years(); else months(); }

    /** 切换当前显示模式并同步选择控件的状态。 */
    private void setMode(boolean yearly) {
        if (yearMode == yearly) return;
        yearMode = yearly;
        updateModeLabel();
        if (month == null && selectedDay != null) month = YearMonth.from(selectedDay);
        load(month);
    }

    /** 同步模式按钮的文字和当前操作。 */
    private void updateModeLabel() {
        ((TextView) findViewById(R.id.month_now)).setText(yearMode ? "月份" : "年份");
    }

    /** 根据日历当前月份或年份查询分布，再填充日期网格与本段统计。 */
    private void load(YearMonth wanted) {
        int token = ++generation;
        month = wanted;
        if (!accessReady) return;
        java.util.function.Consumer<Exception> failed = error -> {
            if (token == generation) summary(ScreenTasks.errorMessage(error));
        };
        if (yearMode) {
            record Year(int number, Map<YearMonth, Period> months) {}
            ScreenTasks.run(this, () -> {
                int year = (wanted == null ? calendar.latestMonth() : wanted).getYear();
                return new Year(year, calendar.year(year));
            }, result -> {
                if (token != generation) return;
                if (selectedDay == null || selectedDay.getYear() != result.number())
                    selectedDay = LocalDate.of(result.number(), 1, 1);
                drawYear(result.number(), result.months());
            }, failed);
            return;
        }
        record Month(YearMonth key, Map<LocalDate, Period> days) {}
        ScreenTasks.run(this, () -> {
            YearMonth key = wanted == null ? calendar.latestMonth() : wanted;
            return new Month(key, calendar.calendar(key));
        }, result -> {
            if (token != generation) return;
            YearMonth key = result.key();
            if (selectedDay == null) {
                selectedDay = key.equals(YearMonth.now()) ? LocalDate.now()
                        : result.days().keySet().stream().max(LocalDate::compareTo).orElse(key.atDay(1));
            } else if (!YearMonth.from(selectedDay).equals(key)) {
                selectedDay = key.atDay(Math.min(selectedDay.getDayOfMonth(), key.lengthOfMonth()));
            }
            draw(key, result.days());
        }, failed);
    }

    /** 生成桌面组件的简短摘要。 */
    private void summary(String text) { ((TextView)findViewById(R.id.month_summary)).setText(text); }

    /** 按当前时间尺度前后移动日期。 */
    private void shiftDate(int delta) {
        if (selectedDay == null) selectedDay = LocalDate.now();
        selectedDay = yearMode ? selectedDay.plusYears(delta) : selectedDay.plusMonths(delta);
        YearMonth wanted = YearMonth.from(selectedDay);
        if (yearMode || !wanted.equals(month)) load(wanted);
        else updateDateHeader();
    }

    /** 根据当前年份或月份生成标题，检查前后两个方向是否还能继续跳转。 */
    private void updateDateHeader() {
        if (selectedDay == null) return;
        ((TextView)findViewById(R.id.timeline_year_label)).setText("YEAR");
        ((TextView)findViewById(R.id.timeline_month_label)).setText(yearMode ? "MONTHS" : "MONTH");
        ((TextView)findViewById(R.id.timeline_day_label)).setText(yearMode ? "ACTIVE" : "DAY");
        ((TextView)findViewById(R.id.timeline_year)).setText(Integer.toString(selectedDay.getYear()));
        ((TextView)findViewById(R.id.month_title)).setText(yearMode ? "全年"
                : String.format(java.util.Locale.ROOT, "%02d", selectedDay.getMonthValue()));
        ((TextView)findViewById(R.id.timeline_day)).setText(yearMode ? yearMonths.size() + " 个月"
                : String.format(java.util.Locale.ROOT, "%02d", selectedDay.getDayOfMonth()));
        String[] weekdays = {"周一", "周二", "周三", "周四", "周五", "周六", "周日"};
        ((TextView)findViewById(R.id.selected_date)).setText(yearMode ? selectedDay.getYear() + " 年 · 选择月份查看照片"
                : String.format(java.util.Locale.CHINA, "%d年%02d月%02d日  ·  %s",
                selectedDay.getYear(), selectedDay.getMonthValue(), selectedDay.getDayOfMonth(), weekdays[selectedDay.getDayOfWeek().getValue() - 1]));
        findViewById(R.id.date_back).setContentDescription(yearMode ? "上一年" : "上个月");
        findViewById(R.id.date_next).setContentDescription(yearMode ? "下一年" : "下个月");
        findViewById(R.id.confirm_date).setEnabled(pick && !yearMode && accessReady);
        findViewById(R.id.week).setVisibility(yearMode ? View.GONE : View.VISIBLE);
        findViewById(R.id.month_days).setVisibility(yearMode ? View.GONE : View.VISIBLE);
        findViewById(R.id.year_months).setVisibility(yearMode ? View.VISIBLE : View.GONE);
        if (yearMode) {
            int photoCount = yearMonths.values().stream().mapToInt(Period::count).sum();
            summary(photoCount + " 张照片 · " + yearMonths.size() + " 个月有影像");
            ((TextView)findViewById(R.id.month_tip)).setText("点按月份卡片进入月视图");
        } else {
            int total = monthDays.values().stream().mapToInt(Period::count).sum();
            Period selected = monthDays.get(selectedDay);
            summary(getString(R.string.month_overview, total, monthDays.size()) + "  ·  所选日期 "
                    + (selected == null ? 0 : selected.count()) + " 张");
        }
        if (!yearMode && month != null && YearMonth.from(selectedDay).equals(month)) {
            LinearLayout grid = findViewById(R.id.month_days);
            for (int row = 0; row < grid.getChildCount(); row++) {
                LinearLayout week = (LinearLayout) grid.getChildAt(row);
                for (int col = 0; col < week.getChildCount(); col++) {
                    View cell = week.getChildAt(col);
                    Object tag = cell.getTag();
                    if (tag instanceof LocalDate day) cell.setForeground(day.equals(selectedDay) ? getDrawable(R.drawable.day_selected) : null);
                }
            }
        }
    }

    /**
     * 按控件当前尺寸绘制内容，根据选择打开 GalleryActivity。
     * 通过 Intent 的 date、photo、query 传递这次操作所需参数。
     */
    private void draw(YearMonth key, Map<LocalDate,Period> days) {
        month = key;
        monthDays = days;
        yearMode = false;
        updateModeLabel();
        updateDateHeader();
        LinearLayout grid = findViewById(R.id.month_days);
        grid.removeAllViews();
        int gap = key.atDay(1).getDayOfWeek().getValue()-1;
        for (int start=1-gap;start<=key.lengthOfMonth();start+=7) {
            LinearLayout row = new LinearLayout(this);
            grid.addView(row,new LinearLayout.LayoutParams(-1,-2));
            for (int n=start;n<start+7;n++) {
                View cell = getLayoutInflater().inflate(R.layout.day_tile,row,false);
                row.addView(cell);
                if (n<1 || n>key.lengthOfMonth()) { cell.setVisibility(View.INVISIBLE); continue; }
                LocalDate day = key.atDay(n);
                cell.setTag(day);
                Period data = days.get(day);
                TextView number = cell.findViewById(R.id.day_number);
                number.setText(Integer.toString(n));
                if (day.equals(LocalDate.now())) cell.setBackgroundResource(R.drawable.action_soft);
                if (day.equals(selectedDay)) cell.setForeground(getDrawable(R.drawable.day_selected));
                if (pick) {
                    cell.setContentDescription(day + "，" + (data == null ? 0 : data.count()) + " 张照片");
                    cell.setOnClickListener(v -> { selectedDay = day; updateDateHeader(); });
                }
                if (data == null) continue;
                cell.setClipToOutline(true);
                ImageView image = cell.findViewById(R.id.day_photo);
                image.setVisibility(View.VISIBLE);
                Uri uri = data.file() == null ? Uri.parse(data.source()) : Uri.fromFile(new File(getFilesDir(),data.file()));
                Glide.with(this).load(uri).override(220,300).centerCrop().into(image);
                cell.findViewById(R.id.day_shade).setVisibility(View.VISIBLE);
                number.setTextColor(Color.WHITE);
                ((TextView)cell.findViewById(R.id.day_quantity)).setText(getString(R.string.month_qty,data.count()));
                cell.setContentDescription(day + "，" + data.count() + " 张照片");
                cell.setOnClickListener(v -> {
                    selectedDay = day;
                    updateDateHeader();
                    if (!pick) startActivity(new Intent(this, GalleryActivity.class).putExtra("date",day.toString())
                            .putExtra("photo",data.cover()).putExtra("query",""));
                });
            }
        }
        ((TextView)findViewById(R.id.month_tip)).setText(days.isEmpty() ? R.string.month_none :
                pick ? R.string.month_pick : R.string.month_hint);
        grid.setAlpha(.2f);
        grid.animate().alpha(1f).setDuration(220).start();
    }

    /** 把当前年份分成各月，再根据记录数量决定日期格的着色。 */
    private void drawYear(int year, Map<YearMonth,Period> months) {
        yearMode = true;
        yearMonths = months;
        monthDays = Map.of();
        if (selectedDay == null || selectedDay.getYear() != year) selectedDay = LocalDate.of(year, 1, 1);
        month = YearMonth.from(selectedDay);
        updateModeLabel();
        updateDateHeader();
        GridLayout grid = findViewById(R.id.year_months);
        grid.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        for (int number = 1; number <= 12; number++) {
            YearMonth key = YearMonth.of(year, number);
            Period data = months.get(key);
            FrameLayout tile = new FrameLayout(this);
            GradientDrawable background = new GradientDrawable();
            background.setColor(data == null ? 0xffe9edf6 : 0xff202a3a);
            background.setCornerRadius(16 * density);
            tile.setBackground(background);
            tile.setClipToOutline(true);
            GridLayout.LayoutParams params = new GridLayout.LayoutParams(
                    GridLayout.spec((number - 1) / 3), GridLayout.spec((number - 1) % 3, 1f));
            params.width = 0;
            params.height = Math.round(108 * density);
            int gap = Math.round(4 * density);
            params.setMargins(gap, gap, gap, gap);
            grid.addView(tile, params);
            if (data != null) {
                Uri uri = data.file() == null ? Uri.parse(data.source()) : Uri.fromFile(new File(getFilesDir(), data.file()));
                ImageView image = new ImageView(this);
                image.setScaleType(ImageView.ScaleType.CENTER_CROP);
                tile.addView(image, new FrameLayout.LayoutParams(-1, -1));
                Glide.with(this).load(uri).override(300, 220).centerCrop().into(image);
            }
            TextView label = new TextView(this);
            label.setText(String.format(java.util.Locale.ROOT, "%02d 月", number)
                    + (data == null ? "\n无照片" : "\n" + data.count() + " 张"));
            label.setTextSize(13);
            label.setTextColor(data == null ? getColor(R.color.ink) : Color.WHITE);
            label.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
            label.setGravity(Gravity.BOTTOM | Gravity.START);
            label.setPadding(Math.round(10 * density), Math.round(8 * density),
                    Math.round(6 * density), Math.round(9 * density));
            if (data != null) label.setBackgroundResource(R.drawable.day_shade);
            tile.addView(label, new FrameLayout.LayoutParams(-1, Math.round(58 * density), Gravity.BOTTOM));
            tile.setContentDescription(number + " 月" + (data == null ? "，没有照片" : "，" + data.count() + " 张照片"));
            if (data != null) tile.setOnClickListener(v -> {
                selectedDay = key.atDay(1);
                yearMode = false;
                updateModeLabel();
                load(key);
            });
        }
        ((TextView)findViewById(R.id.month_tip)).setText("点按有照片的月份，进入逐日照片日历");
        ((TextView)findViewById(R.id.month_tip)).setVisibility(View.VISIBLE);
        grid.setAlpha(.2f);
        grid.animate().alpha(1f).setDuration(180).start();
    }

    /** 把 month、selectedDay、yearMode 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        if (month != null) state.putString("month",month.toString());
        if (selectedDay != null) state.putString("selectedDay", selectedDay.toString());
        state.putBoolean("yearMode", yearMode);
        super.onSaveInstanceState(state);
    }
    /** 销毁时取消后台请求，取消后由父页面释放当前界面。 */
    @Override protected void onDestroy() { if (scan != null) scan.cancel(); super.onDestroy(); }
}
