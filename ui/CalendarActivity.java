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
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Organizer.Day;
import com.memoframe.app.media.Organizer.Month;
import java.io.File;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Map;

public final class CalendarActivity extends AppCompatActivity {
    private Stores stores;
    private YearMonth month;
    private LocalDate selectedDay;
    private Map<LocalDate,Day> monthDays = Map.of();
    private Map<YearMonth,Month> yearMonths = Map.of();
    private com.memoframe.app.media.Organizer calendar;
    private boolean accessReady;
    private int generation;
    private boolean pick;
    private boolean yearMode;
    private android.widget.Button monthModeButton, yearModeButton;
    private CancellationSignal scan;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_month);
        MainActivity.inset(findViewById(R.id.root));
        stores = Stores.get(this);
        calendar = new com.memoframe.app.media.Organizer(stores.db,getIntent().getStringExtra("filter"),
                getIntent().getStringExtra("query"));
        pick = getIntent().getBooleanExtra("pick", false);
        if (state != null && state.containsKey("month")) month = YearMonth.parse(state.getString("month"));
        if (state != null && state.containsKey("selectedDay")) selectedDay = LocalDate.parse(state.getString("selectedDay"));
        yearMode = state != null && state.getBoolean("yearMode", false);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        findViewById(R.id.date_back).setOnClickListener(v -> shiftDate(-1));
        findViewById(R.id.date_next).setOnClickListener(v -> shiftDate(1));
        findViewById(R.id.month_now).setOnClickListener(v -> { selectedDay = LocalDate.now(); load(YearMonth.now()); });
        findViewById(R.id.month_title).setOnClickListener(v -> choosePeriod());
        findViewById(R.id.month_jump).setOnClickListener(v -> choosePeriod());
        monthModeButton = findViewById(R.id.mode_month);
        yearModeButton = findViewById(R.id.mode_year);
        monthModeButton.setOnClickListener(v -> setMode(false));
        yearModeButton.setOnClickListener(v -> setMode(true));
        updateModeButtons();
        LinearLayout week = findViewById(R.id.week);
        for (char c : "一二三四五六日".toCharArray()) {
            TextView label = new TextView(this);
            label.setText(String.valueOf(c));
            label.setTextColor(getColor(R.color.muted));
            label.setGravity(Gravity.CENTER);
            week.addView(label,new LinearLayout.LayoutParams(0,-1,1f));
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (scan != null) scan.cancel();
        scan = new CancellationSignal();
        CancellationSignal current = scan;
        accessReady = false;
        stores.io.execute(() -> {
            try {
                stores.refreshMediaIndexIfNeeded(current, null, false);
                accessReady = true;
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && scan == current && !current.isCanceled()) load(month);
                });
            } catch (RuntimeException e) {
                if (!current.isCanceled()) runOnUiThread(() -> {
                    if (isFinishing() || isDestroyed() || scan != current) return;
                    accessReady = true;
                    summary(ToolActivity.errorMessage(e));
                    load(month);
                });
            }
        });
    }

    private void months() {
        stores.io.execute(() -> {
            if (!accessReady) return;
            var list = calendar.months();
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (list.isEmpty()) { summary(getString(R.string.month_none)); return; }
                String[] months = list.stream().map(key -> getString(R.string.month_label,
                        key.getYear(),key.getMonthValue())).toArray(String[]::new);
                ChoiceSheet.show(this,getString(R.string.month_select),months,list.indexOf(month),at -> load(list.get(at)));
            });
        });
    }

    private void years() {
        stores.io.execute(() -> {
            if (!accessReady) return;
            var list = calendar.years();
            runOnUiThread(() -> {
                if (isDestroyed() || isFinishing()) return;
                if (list.isEmpty()) { summary(getString(R.string.month_none)); return; }
                String[] labels = list.stream().map(String::valueOf).toArray(String[]::new);
                int selected = selectedDay == null ? 0 : Math.max(0, list.indexOf(selectedDay.getYear()));
                ChoiceSheet.show(this, "选择年份", labels, selected, at -> {
                    int year = list.get(at);
                    selectedDay = LocalDate.of(year, 1, 1);
                    month = YearMonth.of(year, 1);
                    load(month);
                });
            });
        });
    }

    private void choosePeriod() { if (yearMode) years(); else months(); }

    private void setMode(boolean yearly) {
        if (yearMode == yearly) return;
        yearMode = yearly;
        updateModeButtons();
        if (month == null && selectedDay != null) month = YearMonth.from(selectedDay);
        load(month);
    }

    private void updateModeButtons() {
        if (monthModeButton == null || yearModeButton == null) return;
        monthModeButton.setSelected(!yearMode);
        yearModeButton.setSelected(yearMode);
        monthModeButton.setTextColor(getColor(yearMode ? R.color.ink : R.color.on_accent));
        yearModeButton.setTextColor(getColor(yearMode ? R.color.on_accent : R.color.ink));
        monthModeButton.setBackgroundResource(yearMode ? R.drawable.action_soft : R.drawable.action_primary);
        yearModeButton.setBackgroundResource(yearMode ? R.drawable.action_primary : R.drawable.action_soft);
    }

    private void load(YearMonth wanted) {
        int token = ++generation;
        month = wanted;
        boolean yearly = yearMode;
        stores.io.execute(() -> {
            try {
                if (!accessReady) return;
                YearMonth key = wanted != null ? wanted : calendar.latestMonth();
                if (yearly) {
                    var months = calendar.year(key.getYear());
                    runOnUiThread(() -> {
                        if (!isDestroyed() && token == generation) {
                            if (selectedDay == null || selectedDay.getYear() != key.getYear())
                                selectedDay = LocalDate.of(key.getYear(), 1, 1);
                            drawYear(key.getYear(), months);
                        }
                    });
                    return;
                }
                var days = calendar.calendar(key);
                runOnUiThread(() -> {
                    if (!isDestroyed() && token == generation) {
                        if (selectedDay == null) {
                            selectedDay = key.equals(YearMonth.now()) ? LocalDate.now()
                                    : days.keySet().stream().max(LocalDate::compareTo).orElse(key.atDay(1));
                        } else if (!YearMonth.from(selectedDay).equals(key)) {
                            selectedDay = key.atDay(Math.min(selectedDay.getDayOfMonth(), key.lengthOfMonth()));
                        }
                        draw(key, days);
                    }
                });
            } catch (RuntimeException e) { runOnUiThread(() -> summary(ToolActivity.errorMessage(e))); }
        });
    }

    private void summary(String text) { ((TextView)findViewById(R.id.month_summary)).setText(text); }

    private void shiftDate(int delta) {
        if (selectedDay == null) selectedDay = LocalDate.now();
        selectedDay = yearMode ? selectedDay.plusYears(delta) : selectedDay.plusDays(delta);
        YearMonth wanted = YearMonth.from(selectedDay);
        if (yearMode || !wanted.equals(month)) load(wanted);
        else updateDateHeader();
    }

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
        findViewById(R.id.date_back).setContentDescription(yearMode ? "上一年" : "前一天");
        findViewById(R.id.date_next).setContentDescription(yearMode ? "下一年" : "后一天");
        findViewById(R.id.week).setVisibility(yearMode ? View.GONE : View.VISIBLE);
        findViewById(R.id.month_days).setVisibility(yearMode ? View.GONE : View.VISIBLE);
        findViewById(R.id.year_months).setVisibility(yearMode ? View.VISIBLE : View.GONE);
        if (yearMode) {
            int photoCount = yearMonths.values().stream().mapToInt(Month::count).sum();
            summary(photoCount + " 张照片 · " + yearMonths.size() + " 个月有影像");
            ((TextView)findViewById(R.id.month_tip)).setText("点按月份卡片进入月视图");
            ((android.widget.Button)findViewById(R.id.month_jump)).setText("选择年份");
        } else {
            int total = monthDays.values().stream().mapToInt(Day::count).sum();
            Day selected = monthDays.get(selectedDay);
            summary(getString(R.string.month_overview, total, monthDays.size()) + "  ·  所选日期 "
                    + (selected == null ? 0 : selected.count()) + " 张");
            ((android.widget.Button)findViewById(R.id.month_jump)).setText(R.string.month_select);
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

    private void draw(YearMonth key, Map<LocalDate,Day> days) {
        month = key;
        monthDays = days;
        yearMode = false;
        updateModeButtons();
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
                Day data = days.get(day);
                TextView number = cell.findViewById(R.id.day_number);
                number.setText(Integer.toString(n));
                if (day.equals(LocalDate.now())) cell.setBackgroundResource(R.drawable.action_soft);
                if (day.equals(selectedDay)) cell.setForeground(getDrawable(R.drawable.day_selected));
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
                    if (pick) {
                        setResult(RESULT_OK,new Intent().putExtra("date",day.toString()));
                        finish();
                    } else startActivity(new Intent(this, GalleryActivity.class).putExtra("date",day.toString())
                            .putExtra("photo",data.cover()).putExtra("query",""));
                });
            }
        }
        ((TextView)findViewById(R.id.month_tip)).setText(days.isEmpty() ? R.string.month_none :
                pick ? R.string.month_pick : R.string.month_hint);
        grid.setAlpha(.2f);
        grid.animate().alpha(1f).setDuration(220).start();
    }

    private void drawYear(int year, Map<YearMonth,Month> months) {
        yearMode = true;
        yearMonths = months;
        monthDays = Map.of();
        if (selectedDay == null || selectedDay.getYear() != year) selectedDay = LocalDate.of(year, 1, 1);
        month = YearMonth.from(selectedDay);
        updateModeButtons();
        updateDateHeader();
        GridLayout grid = findViewById(R.id.year_months);
        grid.removeAllViews();
        float density = getResources().getDisplayMetrics().density;
        for (int number = 1; number <= 12; number++) {
            YearMonth key = YearMonth.of(year, number);
            Month data = months.get(key);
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
                updateModeButtons();
                load(key);
            });
        }
        ((TextView)findViewById(R.id.month_tip)).setText("点按有照片的月份，进入逐日照片日历");
        ((TextView)findViewById(R.id.month_tip)).setVisibility(View.VISIBLE);
        findViewById(R.id.month_jump).setVisibility(View.VISIBLE);
        grid.setAlpha(.2f);
        grid.animate().alpha(1f).setDuration(180).start();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        if (month != null) state.putString("month",month.toString());
        if (selectedDay != null) state.putString("selectedDay", selectedDay.toString());
        state.putBoolean("yearMode", yearMode);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() { if (scan != null) scan.cancel(); super.onDestroy(); }
}
