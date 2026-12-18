package com.memoframe.app.ui;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/** Small, consistent press feedback for tappable controls. */
public final class UiMotion {
    private UiMotion() {}

    /** Keeps card feedback responsive while allowing navigation to happen immediately. */
    public static void press(View view) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(.985f, 90));
        states.addState(new int[]{}, scale(1f, 160));
        view.setStateListAnimator(states);
    }

    private static ObjectAnimator scale(float value, long duration) {
        ObjectAnimator animation = ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, value), PropertyValuesHolder.ofFloat(View.SCALE_Y, value));
        animation.setDuration(duration);
        animation.setInterpolator(new DecelerateInterpolator());
        return animation;
    }

    public static void tap(View view, Runnable action) {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        view.animate().cancel();
        view.animate().scaleX(.95f).scaleY(.95f).setDuration(45).withEndAction(() ->
                view.animate().scaleX(1f).scaleY(1f).setDuration(130)
                        .setInterpolator(new OvershootInterpolator(.75f)).withEndAction(action).start()).start();
    }
}
