package com.memoframe.app;

import android.os.Bundle;
import android.view.View;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.fragment.app.Fragment;
import com.memoframe.app.data.Stores;
import com.memoframe.app.ui.DiscoverFragment;

public final class MainActivity extends AppCompatActivity {
    private final int[] navigation = {R.id.nav_discover, R.id.nav_community, R.id.nav_library, R.id.nav_memory, R.id.nav_create};
    private int selected;

    @Override protected void onCreate(Bundle state) {
        int night = Stores.get(this).preferences.getInt("theme_index", 0);
        androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(switch (night) {
            case 1 -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO;
            case 2 -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES;
            default -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM;
        });
        super.onCreate(state);
        setContentView(R.layout.activity_main);
        inset(findViewById(R.id.root));
        for (int i = 0; i < navigation.length; i++) {
            int tab = i;
            findViewById(navigation[i]).setOnClickListener(view -> {
                if (tab != selected) com.memoframe.app.ui.UiMotion.tap(view, () -> open(tab));
            });
        }
        selected = state == null ? getIntent().getIntExtra("tab", 0) : state.getInt("tab");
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

    public void open(int tab) {
        Fragment fragment = switch (tab) {
            case 1 -> new com.memoframe.app.ui.CommunityFragment();
            case 2 -> new com.memoframe.app.ui.LibraryFragment();
            case 3 -> new com.memoframe.app.ui.MemoryFragment();
            case 4 -> new com.memoframe.app.ui.CreateFragment();
            default -> new com.memoframe.app.ui.ReviewHubFragment();
        };
        show(tab, fragment);
    }

    public void openDemoLibrary() {
        show(2, com.memoframe.app.ui.LibraryFragment.demo());
    }

    public void openLibrarySearch() {
        show(2, com.memoframe.app.ui.LibraryFragment.search());
    }

    @Override protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!intent.hasExtra("tab")) return;
        int tab = intent.getIntExtra("tab", 0);
        if (tab == 2 && intent.getBooleanExtra("demo", false)) openDemoLibrary();
        else open(tab);
    }

    private void show(int tab, Fragment fragment) {
        selected = tab;
        markSelected();
        getSupportFragmentManager().beginTransaction()
                .setCustomAnimations(R.anim.fragment_enter, R.anim.fragment_exit)
                .replace(R.id.page, fragment).commit();
    }

    private void markSelected() {
        boolean immersive = selected == 0;
        boolean memoryPage = selected != 0;
        View root = findViewById(R.id.root);
        root.setBackgroundColor(selected == 0 ? getColor(R.color.night_base)
                : memoryPage ? getColor(R.color.timeline_paper) : getColor(R.color.paper));
        boolean light = memoryPage || (!immersive && (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK) != android.content.res.Configuration.UI_MODE_NIGHT_YES);
        var bars = androidx.core.view.WindowCompat.getInsetsController(getWindow(), root);
        bars.setAppearanceLightStatusBars(light);
        bars.setAppearanceLightNavigationBars(light);
        findViewById(R.id.nav_shell).setBackgroundResource(immersive ? R.drawable.nav_glass
                : memoryPage ? R.drawable.timeline_card : R.drawable.nav_shell);
        for (int i = 0; i < navigation.length; i++) {
            android.widget.TextView tab = findViewById(navigation[i]);
            tab.setBackgroundResource(immersive ? R.drawable.nav_focus
                    : memoryPage ? R.drawable.nav_memory_item : R.drawable.nav_item);
            var tint = getColorStateList(immersive ? R.color.nav_glow
                    : memoryPage ? R.color.nav_memory : R.color.nav_ink);
            tab.setCompoundDrawableTintList(tint);
            tab.setTextColor(tint);
            tab.setSelected(i == selected);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("tab", selected);
        super.onSaveInstanceState(state);
    }

    public static void inset(View root) {
        int left = root.getPaddingLeft(), top = root.getPaddingTop();
        int right = root.getPaddingRight(), bottom = root.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, window) -> {
            Insets bars = window.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            Insets ime = window.getInsets(WindowInsetsCompat.Type.ime());
            view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + Math.max(bars.bottom, ime.bottom));
            return window;
        });
    }
}
