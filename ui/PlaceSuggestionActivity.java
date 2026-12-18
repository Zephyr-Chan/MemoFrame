package com.memoframe.app.ui;

import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.trip.PlaceIndexer;
import com.memoframe.app.trip.TripWidget;
import java.util.List;
import java.util.Locale;

/** Manual review queue for GPS estimates inferred from nearby photographs. */
public final class PlaceSuggestionActivity extends ToolActivity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        title("复核附近照片位置");
    }

    @Override protected void onResume() { super.onResume(); refresh(); }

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
            actions.removeAllViews();
            action("重新整理候选", () -> run(() -> stores.places.suggestNearby(), count -> refresh()));
        });
    }

    private void review(PlaceIndexer.Suggestion item) {
        String detail = "位置由相邻时间的 GPS 照片估算。\n时间差 " + (item.deltaMs() / 60_000) + " 分钟，置信度 "
                + Math.round(item.confidence() * 100) + "%。\n"
                + String.format(Locale.ROOT, "坐标 %.5f°, %.5f°", item.latitude(), item.longitude())
                + (item.anchor() == null ? "" : "\n参考「" + item.anchor().name() + "」");
        new AlertDialog.Builder(this).setTitle("确认照片地点？").setMessage(detail)
                .setNegativeButton("返回", null).setNeutralButton("拒绝这条推算", (dialog, which) -> decide(item, false))
                .setPositiveButton("确认并用于行程", (dialog, which) -> decide(item, true)).show();
    }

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
