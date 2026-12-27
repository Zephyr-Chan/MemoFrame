package com.memoframe.app.ui;

import android.Manifest;
import android.app.DatePickerDialog;
import android.app.NotificationManager;
import android.appwidget.AppWidgetManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import com.memoframe.app.revisit.DailyMemoryWorker;
import com.memoframe.app.revisit.MemoryWidget;
import com.memoframe.app.revisit.Recalls;
import java.io.IOException;
import java.time.LocalDate;

/** 读取并保存应用设置，分派到各专项设置入口。 */
public final class SettingsActivity extends ToolActivity {
    private final androidx.activity.result.ActivityResultLauncher<String> notificationPermission =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), this::remind);

    /** 构造打开 SettingsActivity 的 Intent，供其他页面或系统组件发起跳转。 */
    public static Intent open(Context context) { return new Intent(context, SettingsActivity.class); }

    /** 绑定当前偏好和各项设置。 */
    @Override protected void onCreate(Bundle state) { super.onCreate(state); }

    /** 每次返回前台都调用 settings，保证显示的是本次返回时的内容。 */
    @Override protected void onResume() { super.onResume(); settings(); }

    /** 显示设置条目并绑定各自入口。可从「设置与统计」、「个人中心」定位这段界面代码。 */
    private void settings() {
        title("设置与统计");
        boolean recalls = stores.preferences.getBoolean(Recalls.ENABLED, true);
        boolean reminders = stores.preferences.getBoolean(Recalls.REMIND, false);
        Links list = new Links(this);
        list.add("个人中心", "精选项目、行程、档案与扩展样片",
                () -> startActivity(ProfileActivity.open(this)));
        list.add("主题", "跟随系统、浅色或深色", this::theme);
        list.add("通知收件箱", stores.inbox.unreadCount() + " 条未读本机通知",
                () -> startActivity(InboxActivity.open(this)));
        list.add("通知偏好", "回顾、创作、地点消息与免打扰",
                () -> startActivity(NotificationPreferencesActivity.open(this)));
        list.add("回顾", recalls ? "已开启" : "已关闭", () -> {
            stores.preferences.edit().putBoolean(Recalls.ENABLED, !recalls).apply();
            if (recalls) cancelReminder();
            MemoryWidget.refresh(this);
            settings();
        });
        list.add("回顾提醒", reminders ? "最多每天一次" : "已关闭", () -> {
            if (reminders) remind(false);
            else if (!recalls) status.setText("请先开启回顾");
            else if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS);
            else remind(true);
        });
        list.add("重置回顾顺序", "让看过的照片也能优先抽到", this::resetHistory);
        list.add("管理隐藏日期", "指定日期可恢复", this::hiddenDates);
        list.add("管理隐藏事件", "恢复事件里的影像回顾", this::hiddenEvents);
        list.add("桌面小组件", "显示回顾数量摘要", this::widget);
        list.add("开源声明", "", this::licenses);
        content(list.view);
        run(() -> {
            var history = stores.organizer.history();
            return "已回顾 " + stores.review.viewed() + " 张 · " + history.events() + " 个事件 · "
                    + history.stories() + " 件作品";
        }, status::setText);
    }

    /** 确认后清除回顾进度，供下一次重新选片。 */
    private void resetHistory() {
        new AlertDialog.Builder(this).setTitle("重置回顾顺序？")
                .setMessage("已回顾张数将清零，照片、珍藏和记忆都会保留。")
                .setNegativeButton("取消", null).setPositiveButton("重置", (d, which) -> run(() -> {
                    stores.review.reset();
                    return true;
                }, done -> settings())).show();
    }

    /** 保存选择的主题并使新配色生效。 */
    private void theme() {
        String[] themes = {"跟随系统", "浅色", "深色"};
        int[] modes = {AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.MODE_NIGHT_NO, AppCompatDelegate.MODE_NIGHT_YES};
        ChoiceSheet.show(this, "主题", themes, stores.preferences.getInt("theme_index", 0), selected -> {
                    stores.preferences.edit().putInt("theme_index", selected).apply();
                    AppCompatDelegate.setDefaultNightMode(modes[selected]);
                });
    }

    /** 结合提醒偏好和系统通知许可，决定启用回顾推送还是先申请权限。 */
    private void remind(boolean enabled) {
        stores.preferences.edit().putBoolean(Recalls.REMIND, enabled).apply();
        if (enabled) DailyMemoryWorker.schedule(this);
        else cancelReminder();
        settings();
        if (!enabled && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) status.setText("通知权限未授予，提醒保持关闭");
    }

    /** 取消已经安排的定期提醒。 */
    private void cancelReminder() {
        getSystemService(NotificationManager.class).cancel(91);
    }

    /** 逐项显示已排除的日期，点击恢复后将该日期放回回顾范围。 */
    private void hiddenDates() {
        title("隐藏日期");
        clearActions();
        run(() -> stores.recalls.hiddenDates(), dates -> {
            status.setText(dates.isEmpty() ? "没有已隐藏的日期" : "点击日期恢复回顾");
            Links list = new Links(this);
            for (LocalDate date : dates) list.add(date.toString(), "", () ->
                    new AlertDialog.Builder(this).setTitle("恢复这一天？").setNegativeButton("取消", null)
                            .setPositiveButton("恢复", (dialog, which) -> run(() -> {
                                stores.recalls.unhide(date);
                                return date;
                            }, changed -> { MemoryWidget.refresh(this); hiddenDates(); })).show());
            content(list.view);
            action("新增隐藏日期", this::addDate);
            action("返回设置", this::returnToSettings);
        });
    }

    /** 让用户在日历里指定要隐藏的日子，确认后写入本机排除清单。 */
    private void addDate() {
        LocalDate today = LocalDate.now();
        new DatePickerDialog(this, (view, year, month, day) -> run(() -> {
            LocalDate selected = LocalDate.of(year, month + 1, day);
            stores.recalls.hide(selected);
            return selected;
        }, added -> {
            MemoryWidget.refresh(this);
            hiddenDates();
        }), today.getYear(), today.getMonthValue() - 1, today.getDayOfMonth()).show();
    }

    /** 列出用户已经选择隐藏的事件，按事件标识提供恢复入口。 */
    private void hiddenEvents() {
        title("隐藏事件");
        clearActions();
        run(() -> stores.memories.search(""), events -> {
            Links list = new Links(this);
            int count = 0;
            for (var event : events) {
                if (!event.hidden()) continue;
                count++;
                list.add(event.title(), event.date().toString(), () ->
                        new AlertDialog.Builder(this).setTitle("恢复这个事件？").setNegativeButton("取消", null)
                                .setPositiveButton("恢复", (dialog, which) -> run(() -> {
                                    stores.memories.hidden(event.id(), false);
                                    return event.id();
                                }, changed -> { MemoryWidget.refresh(this); hiddenEvents(); })).show());
            }
            status.setText(count == 0 ? "没有已隐藏的事件" : "点击事件恢复回顾");
            content(list.view);
            action("返回设置", this::returnToSettings);
        });
    }

    /** 返回到当前用户之前打开的设置入口。 */
    private void returnToSettings() { clearActions(); settings(); }

    /** 引导用户将当前内容添加到桌面组件。 */
    private void widget() {
        AppWidgetManager manager = AppWidgetManager.getInstance(this);
        if (manager.isRequestPinAppWidgetSupported()) {
            manager.requestPinAppWidget(new ComponentName(this, MemoryWidget.class), null, null);
        } else new AlertDialog.Builder(this).setTitle("添加桌面小组件")
                .setMessage("长按桌面空白处，打开小组件列表，再选择拾忆。").setPositiveButton("关闭", null).show();
    }

    /** 展示随包素材与第三方依赖的许可说明。 */
    private void licenses() {
        run(() -> {
            try (var input = getAssets().open("licenses/NOTICE.txt");
                 var reader = new java.io.BufferedReader(new java.io.InputStreamReader(input, java.nio.charset.StandardCharsets.UTF_8))) {
                StringBuilder notice = new StringBuilder();
                for (String line; (line = reader.readLine()) != null; ) notice.append(line).append('\n');
                return notice.toString();
            } catch (IOException error) {
                throw new IllegalArgumentException("无法读取开源声明", error);
            }
        }, notice -> {
            TextView label = new TextView(this);
            label.setText(notice);
            int inset = Math.round(24 * getResources().getDisplayMetrics().density);
            label.setPadding(inset, inset / 2, inset, inset / 2);
            ScrollView text = new ScrollView(this);
            text.addView(label);
            new AlertDialog.Builder(this).setTitle("开源声明").setView(text).setPositiveButton("关闭", null).show();
        });
    }
}
