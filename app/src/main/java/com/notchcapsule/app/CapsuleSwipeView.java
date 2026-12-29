package com.notchcapsule.app;

import android.content.Context;
import android.graphics.Color;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * Invisible touch strip under the notch. The controller adds this window only
 * while the capsule is showing. It catches one gesture, a swipe up, and lets
 * touches outside the strip go to the app underneath.
 */
final class CapsuleSwipeView extends View {

    interface Listener {
        void onTouchStart();
        void onSwipeUp();
        void onTouchEnd();
    }

    private final Listener listener;
    private final float thresholdPx;
    private float downX;
    private float downY;
    private boolean tracking;
    private boolean fired;

    CapsuleSwipeView(Context context, Listener listener) {
        super(context);
        this.listener = listener;
        thresholdPx = Math.max(dp(context, 14f),
                ViewConfiguration.get(context).getScaledTouchSlop() * 1.4f);
        setBackgroundColor(Color.TRANSPARENT);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                tracking = true;
                fired = false;
                listener.onTouchStart();
                return true;
            case MotionEvent.ACTION_MOVE:
                if (tracking && !fired && isSwipeUp(event.getX(), event.getY())) {
                    fired = true;
                    listener.onSwipeUp();
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (tracking && !fired && isSwipeUp(event.getX(), event.getY())) {
                    fired = true;
                    listener.onSwipeUp();
                }
                tracking = false;
                listener.onTouchEnd();
                return true;
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                listener.onTouchEnd();
                return true;
            default:
                return true;
        }
    }

    private boolean isSwipeUp(float x, float y) {
        float dx = Math.abs(x - downX);
        float dy = downY - y;
        return dy >= thresholdPx && dy >= dx * 1.25f;
    }

    private static float dp(Context context, float value) {
        return value * context.getResources().getDisplayMetrics().density;
    }
}
