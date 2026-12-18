package com.memoframe.app.ui;

import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.revisit.LocalInbox;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** In-app inbox for local reminders and completed work. */
public final class InboxActivity extends ToolActivity {
    public static Intent open(android.content.Context context) { return new Intent(context, InboxActivity.class); }

    @Override protected void onCreate(Bundle state) { super.onCreate(state); }
    @Override protected void onResume() { super.onResume(); render(); }

    private void render() {
        title("通知收件箱");
        actions.removeAllViews();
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
