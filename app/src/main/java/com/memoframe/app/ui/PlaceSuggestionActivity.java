package com.memoframe.app.ui;

import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.trip.PlaceIndexer;
import com.memoframe.app.trip.TripWidget;
import java.util.Locale;

/** 列出需要人工确认的推断地点，把复核结果写回照片记录。
 * Manual review queue for GPS estimates inferred from nearby photographs. */
public final class PlaceSuggestionActivity extends ToolActivity {
    /** 绑定待人工确认的地点列表。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("复核附近照片位置");
    }

    /** 每次返回前台都调用 refresh，保证显示的是本次返回时的内容。 */
    @Override protected void onResume() { super.onResume(); refresh(); }

    /** 从位置仓库重取还没有复核的附近地点建议，按推断来源和数量重建界面。 */
    private void refresh() {
        run(() -> stores.places.pending(), suggestions -> {
            status.setText(suggestions.isEmpty() ? "没有待复核地点" : suggestions.size() + " 张缺少 GPS 的照片有附近位置候选。每条都需要你确认。 ");
            if (!suggestions.isEmpty() && stores.inbox.enabled(com.memoframe.app.revisit.LocalInbox.LOCATION)) {
                String key = suggestions.stream().map(item -> Long.toString(item.photo().id())).sorted()
                        .collect(java.util.stream.Collectors.joining(","));
                stores.inbox.add(com.memoframe.app.revisit.LocalInbox.LOCATION, "有照片地点待复核",
                        suggestions.size() + " 张照片有附近位置推算候选，请逐条确认。", "places", "places:" + key);
            }
            Links links = new Links(this);
            for (PlaceIndexer.Suggestion item : suggestions) {
                String note = item.photo().date() + " · " + (item.deltaMs() / 60_000) + " 分钟时间差"
                        + "\n估算坐标 " + String.format(Locale.ROOT, "%.4f, %.4f", item.latitude(), item.longitude())
                        + " · 置信度 " + Math.round(item.confidence() * 100) + "%"
                        + (item.anchor() == null ? "" : "\n参考照片：" + item.anchor().name());
                links.add(item.photo().name(), note, item.photo(), () -> review(item));
            }
            content(links.view);
            clearActions();
            action("重新整理候选", () -> run(() -> stores.places.suggestNearby(), count -> refresh()));
        });
    }

    /** 逐项展示推断的相片位置，用户确认后才应用该建议。 */
    private void review(PlaceIndexer.Suggestion item) {
        String detail = "位置由相邻时间的 GPS 照片估算。\n时间差 " + (item.deltaMs() / 60_000) + " 分钟，置信度 "
                + Math.round(item.confidence() * 100) + "%。\n"
                + String.format(Locale.ROOT, "坐标 %.5f°, %.5f°", item.latitude(), item.longitude())
                + (item.anchor() == null ? "" : "\n参考「" + item.anchor().name() + "」");
        new AlertDialog.Builder(this).setTitle("确认照片地点？").setMessage(detail)
                .setNegativeButton("返回", null).setNeutralButton("拒绝这条推算", (dialog, which) -> decide(item, false))
                .setPositiveButton("确认并用于行程", (dialog, which) -> decide(item, true)).show();
    }

    /** 根据用户接受还是忽略更新当前建议，处理完毕后刷新剩余待审核条目。 */
    private void decide(PlaceIndexer.Suggestion item, boolean accept) {
        run(() -> {
            stores.places.review(item.photo().id(), accept);
            TripWidget.refresh(this);
            return true;
        }, done -> {
            status.setText(accept ? "位置已加入照片并可用于行程路线" : "已拒绝这条位置推算");
            refresh();
        });
    }
}
