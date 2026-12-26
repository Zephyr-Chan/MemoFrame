package com.memoframe.app.ui;

import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/** Shares the review gesture between photo cards: a tap opens the card action and an upward swipe stages it. */
final class PhotoSwipeTouch implements View.OnTouchListener {
    private final SwipeAway swipe = new SwipeAway();
    private final GestureDetector taps;
    private float startX, startY;
    private boolean horizontalOrDown;

    PhotoSwipeTouch(View view, Runnable click, Runnable swipeUp) {
        view.setClickable(true);
        taps = new GestureDetector(view.getContext(), new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent event) { return true; }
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
