package com.memoframe.app.ui;

import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** 跟踪触摸距离，达到条件时通知页面完成滑动操作。
 * Lock onto a single upward stroke. Horizontal paging and two-finger zoom always take precedence. */
final class SwipeAway {
    private float x, y, threshold;
    private boolean blocked, dragging, armed;

    /** 按按下、移动和抬起的顺序接收手势，决定是否继续接管这次触摸。 */
    void onTouch(View view, MotionEvent e, boolean enabled, Runnable remove) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            x = e.getX() + view.getTranslationX();
            y = e.getY() + view.getTranslationY();
            blocked = !enabled;
            dragging = armed = false;
            float density = view.getResources().getDisplayMetrics().density;
            threshold = Math.min(116 * density, Math.max(64 * density, view.getHeight() * .28f));
            return;
        }
        if (e.getPointerCount() != 1 || !enabled || action == MotionEvent.ACTION_CANCEL) blocked = true;
        float up = y - e.getY() - view.getTranslationY();
        float dx = Math.abs(e.getX() + view.getTranslationX() - x);
        if (!blocked && action == MotionEvent.ACTION_MOVE && !dragging) {
            int slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
            if (dx > slop && dx * 1.35f >= up || up < -slop) blocked = true;
            if (!blocked && up > slop && up > dx * 1.35f) {
                dragging = true;
                view.getParent().requestDisallowInterceptTouchEvent(true);
            }
        }
        if (!dragging) return;
        if (blocked || action == MotionEvent.ACTION_UP) {
            boolean commit = !blocked && armed && up >= threshold && up > dx * 1.35f;
            dragging = false;
            view.setTranslationY(0);
            view.setAlpha(1f);
            if (commit) remove.run();
            return;
        }
        if (up >= threshold && !armed) view.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
        armed = up >= threshold;
        view.setTranslationY(-Math.max(0, up) * .55f);
        view.setAlpha(1f - .48f * Math.min(1, Math.max(0, up) / Math.max(1f, threshold)));
    }
}
