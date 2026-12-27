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

/** 提供二级页的标题、返回、操作菜单和后台任务状态。 */
public abstract class ToolActivity extends AppCompatActivity {
    protected Stores stores;
    protected FrameLayout body;
    private Menu actions;
    private View more;
    private int nextActionId;
    protected TextView status;

    /** 加载共用工具页骨架，绑定返回与更多操作，初始隐藏还没有菜单项的按钮。 */
    @Override protected void onCreate(Bundle state) {
        getDelegate().setLocalNightMode(androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO);
        super.onCreate(state);
        setContentView(R.layout.activity_tool);
        PhotoViews.inset(findViewById(R.id.root));
        findViewById(R.id.back).setOnClickListener(view -> finish());
        body = findViewById(R.id.tool_body);
        status = findViewById(R.id.status);
        stores = Stores.get(this);
        more = findViewById(R.id.tool_menu);
        more.setVisibility(View.GONE);
        PopupMenu popup = new PopupMenu(this, more);
        actions = popup.getMenu();
        more.setOnClickListener(view -> popup.show());
    }

    /** 交给共用的尺寸方法把布局单位换算为像素。 */
    protected final int dp(int value) {
        return PhotoViews.dp(this, value);
    }

    /** 只替换二级页标题，让返回按钮和菜单沿用公共布局。 */
    protected void title(String value) {
        ((TextView) findViewById(R.id.tool_title)).setText(value);
        setTitle(value);
    }

    /** 将具体页面创建的控件放到公共工具栏下方的内容容器。 */
    protected void content(View view) {
        body.removeAllViews();
        body.addView(view);
    }

    /** 将标题和点击回调一起加入菜单，让更多按钮可见，并返回菜单项以便后续移除。 */
    protected MenuItem action(String label, Runnable click) {
        more.setVisibility(View.VISIBLE);
        return actions.add(Menu.NONE, ++nextActionId, Menu.NONE, label)
                .setOnMenuItemClickListener(item -> {
                    click.run();
                    return true;
                });
    }

    /** 清空菜单并隐藏更多按钮，让没有额外操作的页面只显示返回和标题。 */
    protected void clearActions() { actions.clear(); more.setVisibility(View.GONE); }
    /** 按菜单 ID 移除指定操作，移除后检查是否还需要显示更多按钮。 */
    protected void removeAction(MenuItem action) {
        actions.removeItem(action.getItemId());
        if (!actions.hasVisibleItems()) more.setVisibility(View.GONE);
    }

    // 页面刷新可能多次注册同一操作。已有项保留原来的回调与菜单顺序。
    /** 遍历已经注册的菜单标题。命中同名项直接返回，保留按钮顺序和第一次的回调；没找到才调用 action 新增。 */
    protected void addActionIfAbsent(String label, Runnable onClick) {
        for (int index = 0; index < actions.size(); index++) {
            if (label.contentEquals(actions.getItem(index).getTitle())) return;
        }
        action(label, onClick);
    }

    /** 按组更新菜单的可用状态，耗时工作期间阻止重复提交。 */
    protected void enableActions(boolean enabled) {
        actions.setGroupEnabled(Menu.NONE, enabled);
    }

    /** 沿用共用后台调用入口，补上这次没有传入的错误处理回调。 */
    protected <T> void run(Callable<T> operation, Consumer<T> done) {
        run(operation, done, error -> {
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }

    /** 后台执行页面提交的工作，结束时恢复操作入口，再把结果或错误交给回调，具体执行交给 run。 */
    protected <T> void run(Callable<T> operation, Consumer<T> done, Consumer<Exception> failed) {
        ScreenTasks.run(this, operation, done, failed);
    }
}
