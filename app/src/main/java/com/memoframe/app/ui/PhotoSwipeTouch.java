package com.memoframe.app.ui;

import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** 根据触摸位移识别照片手势，交由宿主执行已定义的操作。
 * Shares the review gesture between photo cards: a tap opens the card action and an upward swipe stages it. */
final class PhotoSwipeTouch implements View.OnTouchListener {
    private final SwipeAway swipe = new SwipeAway();
    private final GestureDetector taps;
    private float startX, startY;
    private boolean horizontalOrDown;

    /** 创建 PhotoSwipeTouch，保存view、click、swipeUp供后续方法使用。 */
    PhotoSwipeTouch(View view, Runnable click, Runnable swipeUp) {
        view.setClickable(true);
        taps = new GestureDetector(view.getContext(), new GestureDetector.SimpleOnGestureListener() {
            /** 告诉手势识别器本次按下已接管，后续移动事件才会继续传来。 */
            @Override public boolean onDown(MotionEvent event) { return true; }
            /** 手指轻触后抬起时执行单击操作。 */
            @Override public boolean onSingleTapUp(MotionEvent event) {
                view.performClick();
                click.run();
                return true;
            }
        });
        taps.setIsLongpressEnabled(false);
        this.swipeUp = swipeUp;
    }

    private final Runnable swipeUp;

    /** 按按下、移动和抬起的顺序接收手势，决定是否继续接管这次触摸。 */
    @Override public boolean onTouch(View view, MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            startX = event.getX();
            startY = event.getY();
            horizontalOrDown = false;
            // Hold interception until the direction is clear so an upward delete can beat the date list.
            if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(true);
        } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE && !horizontalOrDown) {
            float dx = event.getX() - startX;
            float up = startY - event.getY();
            int slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
            if (Math.max(Math.abs(dx), Math.abs(up)) > slop && !(up > Math.abs(dx) * 1.35f)) {
                horizontalOrDown = true;
                if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(false);
            }
        }
        swipe.onTouch(view, event, true, swipeUp);
        taps.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (view.getParent() != null) view.getParent().requestDisallowInterceptTouchEvent(false);
        }
        return true;
    }
}
