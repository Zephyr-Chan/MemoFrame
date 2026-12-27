package com.memoframe.app.ui;

import android.animation.ObjectAnimator;
import android.animation.PropertyValuesHolder;
import android.animation.StateListAnimator;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;

/** 封装页面控件的过渡动画与时长。
 * Small, consistent press feedback for tappable controls. */
public final class UiMotion {
    /** 本类只提供静态入口，隐藏构造方法以免调用方创建多余实例。 */
    private UiMotion() {}

    /** 绑定按下与松开时的缩放反馈。
     *  Keeps card feedback responsive while allowing navigation to happen immediately. */
    public static void press(View view) {
        StateListAnimator states = new StateListAnimator();
        states.addState(new int[]{android.R.attr.state_pressed, android.R.attr.state_enabled},
                scale(.985f, 90));
        states.addState(new int[]{}, scale(1f, 160));
        view.setStateListAnimator(states);
    }

    /** 将控件平滑缩放到目标比例。 */
    private static ObjectAnimator scale(float value, long duration) {
        ObjectAnimator animation = ObjectAnimator.ofPropertyValuesHolder((Object) null,
                PropertyValuesHolder.ofFloat(View.SCALE_X, value), PropertyValuesHolder.ofFloat(View.SCALE_Y, value));
        animation.setDuration(duration);
        animation.setInterpolator(new DecelerateInterpolator());
        return animation;
    }

    /** 为点击操作加上短暂的按压反馈。 */
    public static void tap(View view, Runnable action) {
        view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        view.animate().cancel();
        view.setScaleX(.96f);
        view.setScaleY(.96f);
        view.animate().scaleX(1f).scaleY(1f).setDuration(150)
                .setInterpolator(new OvershootInterpolator(.75f)).start();
        action.run();
    }
}
