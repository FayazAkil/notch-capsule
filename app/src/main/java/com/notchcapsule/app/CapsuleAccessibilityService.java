package com.notchcapsule.app;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.content.res.Configuration;
import android.view.accessibility.AccessibilityEvent;

/**
 * Hosts the capsule window above the status bar. The service never reads or
 * acts on screen content; it only provides a window for CapsuleView.
 */
public class CapsuleAccessibilityService extends AccessibilityService {

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        CapsuleController.get(this).onAccessibilityConnected(this);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // Intentionally empty. The capsule is fed by the notification listener.
    }

    @Override
    public void onInterrupt() {
        // Nothing to interrupt.
    }

    @Override
    public boolean onUnbind(Intent intent) {
        CapsuleController.get(this).onAccessibilityDisconnected(this);
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        CapsuleController.get(this).onAccessibilityDisconnected(this);
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        CapsuleController.get(this).onConfigurationChanged();
    }
}
