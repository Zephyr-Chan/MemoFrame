package com.memoframe.app.ui;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.revisit.LocalInbox;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** 展示本地提醒并处理已读状态与目标页面跳转。
 * In-app inbox for local reminders and completed work. */
public final class InboxActivity extends ToolActivity {
    /** 构造打开 InboxActivity 的 Intent，供其他页面或系统组件发起跳转。 */
    public static Intent open(android.content.Context context) { return new Intent(context, InboxActivity.class); }

    /** 绑定本地消息与未读状态。 */
    @Override protected void onCreate(Bundle state) { super.onCreate(state); }
    /** 每次返回前台都调用 render，保证显示的是本次返回时的内容。 */
    @Override protected void onResume() { super.onResume(); render(); }

    /** 用最新的编辑参数生成可显示的预览，操作完成前后同步页面可用状态。 */
    private void render() {
        title("通知收件箱");
        clearActions();
        var items = stores.inbox.list();
        int unread = stores.inbox.unreadCount();
        status.setText(items.isEmpty() ? "本机提醒会显示在这里" : items.size() + " 条通知 · " + unread + " 条未读");
        Links list = new Links(this);
        DateTimeFormatter format = DateTimeFormatter.ofPattern("MM月dd日  HH:mm", Locale.CHINA);
        for (LocalInbox.Notice item : items) {
            String at = Instant.ofEpochMilli(item.createdAt()).atZone(ZoneId.systemDefault()).format(format);
            String unreadMark = item.read() ? "" : "  ·  未读";
            list.add(item.title(), at + unreadMark + (item.body().isBlank() ? "" : "\n" + item.body()),
                    null, () -> openNotice(item));
        }
        content(list.view);
        action("通知偏好", () -> startActivity(NotificationPreferencesActivity.open(this)));
        if (unread > 0) action("全部设为已读", () -> { stores.inbox.markAllRead(); render(); });
        if (!items.isEmpty()) action("清空收件箱", () -> new AlertDialog.Builder(this).setTitle("清空本机通知？")
                .setMessage("这只会清除 MemoFrame 的收件箱记录，不影响照片和作品。")
                .setNegativeButton("取消", null).setPositiveButton("清空", (dialog, which) -> {
                    stores.inbox.clear();
                    render();
                }).show());
    }

    /** 先取得该条提醒关联的媒体或事件，再按提醒类型跳转到对应内容。 */
    private void openNotice(LocalInbox.Notice notice) {
        stores.inbox.markRead(notice.id());
        switch (notice.destination()) {
            case "timeline" -> startActivity(new Intent(this, CalendarActivity.class));
            case "archive" -> startActivity(ArchiveActivity.open(this));
            case "places" -> startActivity(new Intent(this, PlaceSuggestionActivity.class));
            default -> { }
        }
        render();
    }
}
