package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.story.StoryExport;
import com.memoframe.app.story.StoryStore;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

public final class ArchiveActivity extends ToolActivity {
    public static Intent open(Context context) { return new Intent(context, ArchiveActivity.class); }

    private record Archive(List<StoryStore.Draft> drafts, List<StoryStore.Export> exports) {}

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("作品与记忆档案");
    }

    @Override protected void onResume() {
        super.onResume();
        status.setText("正在读取档案…");
        run(() -> new Archive(stores.stories.drafts(), stores.stories.exports()), result -> {
            Links rows = new Links(this);
            for (var draft : result.drafts()) rows.add(draft.title(), "草稿 · " + day(draft.updated()),
                    () -> startActivity(StoryActivity.edit(this, draft.id())));
            for (var export : result.exports()) rows.add(export.title(), "作品 · "
                    + ("image/png".equals(export.mime()) ? "PNG" : "JPEG") + " · " + day(export.created()),
                    () -> openExport(export));
            content(rows.view);
            status.setText(result.drafts().isEmpty() && result.exports().isEmpty() ? "还没有草稿或导出作品"
                    : result.drafts().size() + " 份草稿 · " + result.exports().size() + " 件作品");
        });
    }

    private void openExport(StoryStore.Export export) {
        run(() -> {
            try (var input = getContentResolver().openInputStream(export.uri())) { return input != null; }
            catch (IOException | SecurityException removed) { return false; }
        }, exists -> {
            if (!exists) {
                status.setText("此作品已移出系统相册。可以从原草稿再次导出。");
                if (export.story() > 0) new AlertDialog.Builder(this).setTitle("重新打开原草稿？")
                        .setPositiveButton("打开草稿", (dialog, which) -> startActivity(StoryActivity.edit(this, export.story())))
                        .setNegativeButton("取消", null).show();
                return;
            }
            new AlertDialog.Builder(this).setTitle(export.title()).setItems(
                    new String[]{"查看作品", "分享作品"}, (dialog, which) -> {
                        if (which == 1) StoryExport.share(this, export.uri(), export.mime());
                        else {
                            Intent view = new Intent(Intent.ACTION_VIEW).setDataAndType(export.uri(), export.mime())
                                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                            try { startActivity(view); }
                            catch (android.content.ActivityNotFoundException noViewer) { status.setText("未找到可查看该图片的应用"); }
                        }
                    }).show();
        });
    }

    private static String day(long time) {
        return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate().toString();
    }
}
