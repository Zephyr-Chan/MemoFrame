package com.memoframe.app;

import android.os.Bundle;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import com.memoframe.app.data.Stores;

/** 底栏入口。按标签切换 Fragment，恢复选中项时沿用已保存的页面状态。 */
public final class MainActivity extends AppCompatActivity {
    private final int[] navigation = {R.id.nav_discover, R.id.nav_community, R.id.nav_library, R.id.nav_memory, R.id.nav_create};
    private int selected;
    private Fragment pendingPage;
    private int pendingTab;

    /** 先恢复主题并加载主布局，再绑定底栏。首次进入按 Intent 选择内容，重建时只还原已选标签，已有的 Fragment 由系统恢复。 */
    @Override protected void onCreate(Bundle state) {
        int night = Stores.get(this).preferences.getInt("theme_index", 0);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(switch (night) {
            case 1 -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO;
            case 2 -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES;
            default -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        });
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        com.memoframe.app.ui.PhotoViews.inset(findViewById(R.id.root));
        for (int i = 0; i < navigation.length; i++) {
            int tab = i;
            findViewById(navigation[i]).setOnClickListener(view -> {
                if (tab != selected) com.memoframe.app.ui.UiMotion.tap(view, () -> open(tab));
            });
        }
        selected = Math.max(0, Math.min(navigation.length - 1, state == null ? getIntent().getIntExtra("tab", 0) : state.getInt("tab")));
        markSelected();
        if (state == null) {
            if (selected == 2 && getIntent().getBooleanExtra("demo", false)) openDemoLibrary();
            else open(selected);
        }
        com.memoframe.app.revisit.DailyMemoryWorker.schedule(this);
        Stores stores = Stores.get(this);
        stores.io.execute(() -> {
            try {
                stores.db.getWritableDatabase();
            } catch (RuntimeException error) {
                android.util.Log.e("MemoFrame", "Database initialization failed", error);
                runOnUiThread(() -> {
                    if (!isDestroyed()) android.widget.Toast.makeText(this, R.string.db_error, android.widget.Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    /** 先将目标下标限制在五个标签内，再通过 switch 创建对应的 Fragment，最后交给 show 切换。 */
    public void open(int tab) {
        tab = Math.max(0, Math.min(navigation.length - 1, tab));
        Fragment fragment = switch (tab) {
            case 1 -> new com.memoframe.app.ui.CommunityFragment();
            case 2 -> new com.memoframe.app.ui.LibraryFragment();
            case 3 -> new com.memoframe.app.ui.MemoryFragment();
            case 4 -> new com.memoframe.app.ui.CreateFragment();
            default -> new com.memoframe.app.ui.ReviewHubFragment();
        };
        show(tab, fragment);
    }

    /** 直接切到图库的样片模式，供没有本机照片的游客演示。 */
    public void openDemoLibrary() {
        show(2, com.memoframe.app.ui.LibraryFragment.demo());
    }

    /** 已有主界面收到另一条 Intent 时读取最新标签参数，让桌面小组件可以定位到正确入口。 */
    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!intent.hasExtra("tab")) return;
        int tab = intent.getIntExtra("tab", 0);
        if (tab == 2 && intent.getBooleanExtra("demo", false)) openDemoLibrary();
        else open(tab);
    }

    // 切换标签前检查 Fragment 状态，避免在系统保存页面后提交事务。
    /** 如果 Fragment 状态已经保存，先暂存目标页面和下标，等恢复后再替换内容，避免丢失这次跳转。 */
    private void show(int tab, Fragment fragment) {
        if (isFinishing() || isDestroyed()) return;
        if (getSupportFragmentManager().isStateSaved()) {
            pendingTab = tab;
            pendingPage = fragment;
            return;
        }
        selected = tab;
        markSelected();
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(R.anim.fragment_enter, R.anim.fragment_exit)
                .replace(R.id.page, fragment).commit();
    }

    /** 系统重新允许 Fragment 事务后取出暂存的标签和页面，清空待办标记，再继续执行上一次导航。 */
    @Override protected void onPostResume() {
        super.onPostResume();
        if (pendingPage != null) {
            Fragment page = pendingPage;
            pendingPage = null;
            show(pendingTab, page);
        }
    }

    /** 逐项比较底栏索引与当前标签，让图标和文字使用对应的选中样式。 */
    private void markSelected() {
        View root = findViewById(R.id.root);
        root.setBackgroundColor(getColor(R.color.timeline_paper));
        var bars = androidx.core.view.WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(true);
        bars.setAppearanceLightNavigationBars(true);
        findViewById(R.id.nav_shell).setBackgroundResource(R.drawable.timeline_card);
        var tint = getColorStateList(R.color.nav_memory);
        for (int i = 0; i < navigation.length; i++) {
            android.widget.TextView tab = findViewById(navigation[i]);
            tab.setBackgroundResource(R.drawable.nav_memory_item);
            tab.setCompoundDrawableTintList(tint);
            tab.setTextColor(tint);
            tab.setSelected(i == selected);
        }
    }

    /** 把 tab 写入 Bundle，系统重建时按相同的键恢复选择。 */
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", selected);
        super.onSaveInstanceState(state);
    }
}
