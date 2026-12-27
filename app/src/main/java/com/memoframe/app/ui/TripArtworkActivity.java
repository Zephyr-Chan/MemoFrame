package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AlertDialog;
import com.memoframe.app.media.Photo;
import com.memoframe.app.story.TravelArtwork;
import java.util.List;

/** 选择行程素材并预览旅行作品，确认后执行导出。 */
public final class TripArtworkActivity extends ToolActivity {
    private long trip;
    private TravelArtwork.Result result;

    /** 构造打开 TripArtworkActivity 的 Intent，用 trip 传递入口参数。 */
    public static Intent open(Context context, long trip) {
        return new Intent(context, TripArtworkActivity.class).putExtra("trip", trip);
    }

    /** 从 Intent 读出入口参数，初始化行程作品预览。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        trip = getIntent().getLongExtra("trip", 0);
        title("旅行影像作品");
        status.setText("从行程中挑选照片，生成可保存和分享的明信片或旅行海报。\n带 ★ 的照片是你标记的珍藏。 ");
        action("选择旅行照片", this::choose);
    }

    /** 确定本次操作的候选。 */
    private void choose() {
        run(() -> stores.trips.photos(trip), photos -> {
            if (photos.isEmpty()) {
                status.setText("这段行程还没有照片。先返回行程地图添加照片。 ");
                return;
            }
            EventDialogs.photos(this, "选择喜欢的旅行照片", photos, 1, Math.min(6, photos.size()), selected -> style(selected));
        });
    }

    /** 将当前外观选择应用到预览。 */
    private void style(List<Photo> photos) {
        new AlertDialog.Builder(this).setTitle("选择旅行版式")
                .setItems(new String[]{"旅行明信片 · 横版", "旅行海报 · 竖版"}, (dialog, which) -> render(photos, which == 1)).show();
    }

    /** 用最新的编辑参数生成可显示的预览，操作完成前后同步页面可用状态。 */
    private void render(List<Photo> photos, boolean poster) {
        enableActions(false);
        status.setText("正在为所选照片排版…");
        run(() -> {
            var tripCard = stores.trips.get(trip);
            TravelArtwork.Result image = new TravelArtwork(this).save(tripCard, photos, poster);
            try {
                stores.trips.recordArtwork(trip, image.uri(), image.mime());
            } catch (RuntimeException ignored) { }
            return image;
        }, image -> {
            result = image;
            enableActions(true);
            status.setText("作品已保存到系统相册 › Pictures/MemoFrame/Trips");
            clearActions();
            action("分享作品", () -> startActivity(TravelArtwork.shareIntent(this, result)));
            action("再做一张", this::choose);
        }, error -> { enableActions(true); status.setText(errorMessage(error)); });
    }
}
