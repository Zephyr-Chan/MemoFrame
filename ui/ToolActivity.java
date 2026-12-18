package com.memoframe.app.ui;

import android.os.Bundle;
import android.os.OperationCanceledException;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.memoframe.app.MainActivity;
import com.memoframe.app.R;
import com.memoframe.app.data.Stores;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

public abstract class ToolActivity extends AppCompatActivity {
    protected Stores stores;
    protected FrameLayout body;
    protected LinearLayout actions;
    protected TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_tool);
        MainActivity.inset(findViewById(R.id.root));
        findViewById(R.id.back).setOnClickListener(view -> finish());
        body = findViewById(R.id.tool_body);
        actions = findViewById(R.id.actions);
        status = findViewById(R.id.status);
        stores = Stores.get(this);
    }

    protected void title(String value) {
        ((TextView) findViewById(R.id.tool_title)).setText(value);
        setTitle(value);
    }

    protected void content(View view) {
        body.removeAllViews();
        body.addView(view);
    }

    protected Button action(String label, Runnable click) {
        Button button = (Button) getLayoutInflater().inflate(R.layout.view_action, actions, false);
        button.setText(label);
        button.setOnClickListener(view -> click.run());
        actions.addView(button);
        return button;
    }

    protected void enableActions(boolean enabled) {
        for (int i = 0; i < actions.getChildCount(); i++) actions.getChildAt(i).setEnabled(enabled);
    }

    protected <T> void run(Callable<T> operation, Consumer<T> done) {
        run(operation, done, error -> {
            enableActions(true);
            status.setText(errorMessage(error));
        });
    }

    protected <T> void run(Callable<T> operation, Consumer<T> done, Consumer<Exception> failed) {
        stores.io.execute(() -> {
            try {
                T result = operation.call();
                runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) done.accept(result); });
            } catch (Exception error) {
                runOnUiThread(() -> { if (!isDestroyed() && !isFinishing()) failed.accept(error); });
            }
        });
    }

    public static String errorMessage(Exception error) {
        if (error instanceof IllegalArgumentException) return error.getMessage();
        if (error instanceof SecurityException) return "权限已更改，请重新授权或选择照片";
        if (error instanceof OperationCanceledException) return "操作已取消";
        if (error instanceof java.io.IOException) return "无法读写照片，请检查空间和照片权限";
        return "本地操作失败，请重试";
    }
}
