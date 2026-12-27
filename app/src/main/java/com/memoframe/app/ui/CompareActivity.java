package com.memoframe.app.ui;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.text.format.Formatter;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.engine.DiskCacheStrategy;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import com.memoframe.app.media.Photo;

/** 并排展示待比较的照片，处理用户选片与原图查看。 */
public final class CompareActivity extends AppCompatActivity {
    private final InspectPhoto[] images = new InspectPhoto[2];
    private final View[] panes = new View[2];
    private Stores stores;
    private TextView note, sync;
    private boolean linked = true;
    private int last;

    /** 构造打开 CompareActivity 的 Intent，用 pair 传递入口参数。 */
    public static Intent open(Context context, long[] pair) {
        return new Intent(context, CompareActivity.class).putExtra("pair", pair);
    }

    /** 从 activity_compare.xml 绑定页面控件。具体入口见 bind。 */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        long[] ids = getIntent().getLongArrayExtra("pair");
        if (ids == null || ids.length != 2) { finish(); return; }
        setContentView(R.layout.activity_compare);
        View root = findViewById(R.id.root);
        PhotoViews.inset(root);
        var bars = WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(false);
        bars.setAppearanceLightNavigationBars(false);
        stores = Stores.get(this);
        note = findViewById(R.id.compare_note);
        sync = findViewById(R.id.compare_sync);
        linked = state == null || state.getBoolean("linked");
        sync.setText(linked ? R.string.compare_sync : R.string.compare_free);
        findViewById(R.id.back).setOnClickListener(v -> finish());
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout pair = findViewById(R.id.compare_pair);
        pair.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (wide) note.setVisibility(View.GONE);
        for (int i = 0; i < 2; i++) {
            int at = i;
            View pane = panes[i] = findViewById(i == 0 ? R.id.compare_first : R.id.compare_second);
            pane.setClipToOutline(true);
            if (wide) {
                pane.getLayoutParams().width = 0;
                pane.getLayoutParams().height = LinearLayout.LayoutParams.MATCH_PARENT;
            }
            InspectPhoto image = images[i] = pane.findViewById(R.id.inspect_image);
            if (state != null) image.show(new InspectPhoto.Focus(state.getFloat("z"+i, 1),
                    state.getFloat("x"+i, .5f), state.getFloat("y"+i, .5f)));
            image.onChange(focus -> {
                last = at;
                if (linked) images[1 - at].show(focus);
            });
        }
        sync.setOnClickListener(v -> {
            linked = !linked;
            if (linked) images[1 - last].show(images[last].focus());
            sync.setText(linked ? R.string.compare_sync : R.string.compare_free);
            v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        });
        findViewById(R.id.compare_reset).setOnClickListener(v -> {
            for (InspectPhoto image : images) image.show(InspectPhoto.FIT);
        });
        View story = findViewById(R.id.compare_story);
        story.setEnabled(false);
        ScreenTasks.run(this, () -> stores.media.selection(ids), photos -> {
            for (int i = 0; i < 2; i++) bind(i, photos.get(i));
            story.setEnabled(true);
            story.setOnClickListener(v -> startActivity(StoryActivity.create(this, 0).putExtra("pair", ids)));
        }, error -> {
            note.setVisibility(View.VISIBLE);
            note.setText(R.string.gallery_error);
        });
    }

    /** 将比较的两张照片分别交给对应图片控件，按用户选择连接或独立控制缩放。 */
    private void bind(int at, Photo item) {
        InspectPhoto image = images[at];
        String label = at == 0 ? "A" : "B";
        image.setContentDescription(label + " · " + item.name());
        Glide.with(this).load(item.uri(getFilesDir())).override(2200, 2400).fitCenter()
                .diskCacheStrategy(DiskCacheStrategy.NONE).skipMemoryCache(true)
                .error(R.drawable.ic_library).into(image);
        var badge = (TextView) panes[at].findViewById(R.id.compare_badge);
        badge.setText(getString(R.string.compare_size, label, Formatter.formatFileSize(this, item.size())));
        ImageButton heart = panes[at].findViewById(R.id.compare_heart);
        like(heart, label, item.favorite());
        heart.setOnClickListener(v -> {
            boolean favorite = !heart.isSelected();
            heart.setEnabled(false);
            ScreenTasks.run(this, () -> {
                stores.media.favorite(item.id(), favorite);
                return favorite;
            }, value -> {
                like(heart, label, value);
                heart.setEnabled(true);
                heart.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            }, error -> {
                heart.setEnabled(true);
                note.setText(ScreenTasks.errorMessage(error));
            });
        });
    }

    /** 切换当前项目的喜欢状态。 */
    private void like(ImageButton heart, String label, boolean value) {
        heart.setSelected(value);
        heart.setImageResource(value ? R.drawable.ic_hearted : R.drawable.ic_heart);
        heart.setColorFilter(value ? 0xffff6683 : 0xffffffff);
        heart.setContentDescription((value ? "取消珍藏 " : "珍藏 ") + label);
    }

    /** 把 linked、z、x、y 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("linked", linked);
        for (int i = 0; i < 2; i++) {
            var point = images[i].focus();
            state.putFloat("z"+i, point.zoom());
            state.putFloat("x"+i, point.x());
            state.putFloat("y"+i, point.y());
        }
    }
}
