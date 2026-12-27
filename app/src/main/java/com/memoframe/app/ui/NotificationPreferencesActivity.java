package com.memoframe.app.ui;

import android.app.TimePickerDialog;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import com.memoframe.app.revisit.LocalInbox;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

/** 根据提醒开关保存本机偏好，协调通知授权和任务调度。
 * Local category switches and quiet hours; online collaboration events remain unavailable until a backend exists. */
public final class NotificationPreferencesActivity extends ToolActivity {
    /** 构造打开 NotificationPreferencesActivity 的 Intent，供其他页面或系统组件发起跳转。 */
    public static Intent open(android.content.Context context) {
        return new Intent(context, NotificationPreferencesActivity.class);
    }

    /** 绑定通知偏好及静默时间。 */
    @Override protected void onCreate(Bundle state) { super.onCreate(state); }
    /** 每次返回前台都调用 render，保证显示的是本次返回时的内容。 */
    @Override protected void onResume() { super.onResume(); render(); }

    /** 用最新的编辑参数生成可显示的预览，操作完成前后同步页面可用状态。 */
    private void render() {
        title("通知偏好");
        clearActions();
        status.setText("本机消息最多保存 100 条；系统回顾提醒还需在设置中开启，并获得 Android 通知权限。");
        Links links = new Links(this);
        links.add("系统回顾提醒", "前往设置开启每日系统通知", () -> startActivity(SettingsActivity.open(this)));
        links.add("回顾收件箱消息", state(stores.inbox.enabled(LocalInbox.RECALL)),
                () -> toggle(LocalInbox.RECALL));
        links.add("创作完成", state(stores.inbox.enabled(LocalInbox.CREATION)),
                () -> toggle(LocalInbox.CREATION));
        links.add("位置建议", state(stores.inbox.enabled(LocalInbox.LOCATION)),
                () -> toggle(LocalInbox.LOCATION));
        int start = stores.inbox.quietStart(), end = stores.inbox.quietEnd();
        links.add("免打扰时段", start < 0 || end < 0 || start == end
                ? "关闭" : time(start) + " — " + time(end), this::quietHours);
        links.add("系统通知权限", "打开 Android 应用通知设置", () -> {
            Intent intent = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
            startActivity(intent);
        });
        links.add("共享空间动态", "邀请、上传、评论和删除通知需要后续接入服务端", () ->
                new android.app.AlertDialog.Builder(this).setMessage("课程版目前只有本地空间角色模型，没有真实成员和云端事件。接入服务端后再启用这类通知。")
                        .setPositiveButton("知道了", null).show());
        content(links.view);
        action("打开通知收件箱", () -> startActivity(InboxActivity.open(this)));
    }

    /** 读取当前选项的显示状态。 */
    private String state(boolean enabled) { return enabled ? "已开启" : "已关闭"; }

    /** 切换当前项目的选中状态，随后同步依赖该状态的按钮。 */
    private void toggle(String category) {
        stores.inbox.setEnabled(category, !stores.inbox.enabled(category));
        render();
    }

    /** 以已有免打扰时段作为初值，分别让用户确认开始时间和结束时间。 */
    private void quietHours() {
        int start = stores.inbox.quietStart();
        int end = stores.inbox.quietEnd();
        int startHour = start < 0 ? 22 : start / 60;
        int startMinute = start < 0 ? 0 : start % 60;
        TimePickerDialog first = new TimePickerDialog(this, (picker, hour, minute) -> {
            int from = hour * 60 + minute;
            int endHour = end < 0 ? 8 : end / 60;
            int endMinute = end < 0 ? 0 : end % 60;
            new TimePickerDialog(this, (next, h, m) -> {
                stores.inbox.setQuietHours(from, h * 60 + m);
                render();
            }, endHour, endMinute, true).show();
        }, startHour, startMinute, true);
        first.setTitle("免打扰开始时间");
        first.setButton(TimePickerDialog.BUTTON_NEUTRAL, "关闭免打扰", (dialog, which) -> {
            stores.inbox.clearQuietHours();
            render();
        });
        first.show();
    }

    /** 把时间值转换成界面显示格式。 */
    private String time(int minute) {
        return LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern("HH:mm"));
    }
}
