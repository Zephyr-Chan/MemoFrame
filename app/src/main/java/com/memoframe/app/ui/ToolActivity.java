package com.memoframe.app.ui;

import static com.memoframe.app.ui.ScreenTasks.errorMessage;

import android.os.Bundle;
import android.view.View;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.PopupMenu;
import android.widget.FrameLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public abstract class ToolActivity extends AppCompatActivity {
    protected Stores stores;
    protected FrameLayout body;
    private Menu actions;
    private int nextActionId;
    protected TextView status;

    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        setContentView(R.layout.activity_tool);
        PhotoViews.inset(findViewById(R.id.root));
        findViewById(R.id.back).setOnClickListener(view -> finish());
        body = findViewById(R.id.tool_body);
        status = findViewById(R.id.status);
        stores = Stores.get(this);
        View more = findViewById(R.id.tool_menu);
        PopupMenu popup = new PopupMenu(this, more);
        actions = popup.getMenu();
        more.setOnClickListener(view -> popup.show());
    }

    protected final int dp(int value) {
        return PhotoViews.dp(this, value);
    }

    protected void title(String value) {
        ((TextView) findViewById(R.id.tool_title)).setText(value);
        setTitle(value);
    }

    protected void content(View view) {
        body.removeAllViews();
        body.addView(view);
    }

    protected MenuItem action(String label, Runnable click) {
        return actions.add(Menu.NONE, ++nextActionId, Menu.NONE, label)
                .setOnMenuItemClickListener(item -> {
                    click.run();
                    return true;
                });
    }

    protected void clearActions() { actions.clear(); }
    protected void removeAction(MenuItem action) { actions.removeItem(action.getItemId()); }

    protected boolean hasAction(String label) {
        for (int i = 0; i < actions.size(); i++) {
            if (label.contentEquals(actions.getItem(i).getTitle())) return true;
        }
        return false;
    }

    protected void enableActions(boolean enabled) {
        actions.setGroupEnabled(Menu.NONE, enabled);
    }

    protected <T> void run(Callable<T> operation, Consumer<T> done) {
        run(operation, done, error -> {
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }

    protected <T> void run(Callable<T> operation, Consumer<T> done, Consumer<Exception> failed) {
        ScreenTasks.run(this, operation, done, failed);
    }
}
