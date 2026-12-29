package com.notchcapsule.app;

import android.app.Notification;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import java.util.HashMap;

/**
 * Feeds new notifications and media sessions to CapsuleController.
 * Existing notifications at connect time are remembered, not replayed.
 */
public class CapsuleNotificationListener extends NotificationListenerService {

    private final HashMap<String, String> known = new HashMap<>();

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        known.clear();
        StatusBarNotification[] active = null;
        try {
            active = getActiveNotifications();
            if (active != null) {
                for (StatusBarNotification sbn : active) {
                    known.put(sbn.getKey(), CapsuleNotification.signature(sbn));
                }
            }
        } catch (Exception ignored) {
            // The listener is still usable; only the de-duplication seed is missing.
        }
        CapsuleController.get(this).onListenerConnected(this);
        if (active != null) {
            for (StatusBarNotification sbn : active) {
                offerMediaArt(sbn);
            }
        }
    }

    @Override
    public void onListenerDisconnected() {
        known.clear();
        CapsuleController.get(this).onListenerDisconnected(this);
        super.onListenerDisconnected();
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null) {
            return;
        }
        offerMediaArt(sbn);
        String key = sbn.getKey();
        if (eligible(sbn)) {
            String signature = CapsuleNotification.signature(sbn);
            String previous = known.put(key, signature);
            if (signature.equals(previous)) {
                return;
            }
            CapsuleController.get(this).onNotificationPosted(this, sbn);
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (sbn != null) {
            known.remove(sbn.getKey());
        }
    }

    @Override
    public void onDestroy() {
        CapsuleController.get(this).onListenerDisconnected(this);
        super.onDestroy();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        CapsuleController.get(this).onConfigurationChanged();
    }

    /**
     * Some players put album art only in the media notification, not in the
     * session metadata. Pass its large icon to the music monitor as a fallback.
     */
    private void offerMediaArt(StatusBarNotification sbn) {
        if (sbn == null || getPackageName().equals(sbn.getPackageName())) {
            return;
        }
        Notification notification = sbn.getNotification();
        if (notification == null) {
            return;
        }
        Bundle extras = notification.extras;
        boolean media = Notification.CATEGORY_TRANSPORT.equals(notification.category)
                || (extras != null && extras.containsKey(Notification.EXTRA_MEDIA_SESSION));
        if (!media) {
            return;
        }
        Bitmap art = null;
        try {
            if (notification.getLargeIcon() != null) {
                Drawable drawable = notification.getLargeIcon().loadDrawable(this);
                art = IconLoader.drawableToSquare(drawable, 256);
            }
        } catch (Exception ignored) {
            // Fall through to the extra bitmaps.
        }
        if (art == null && extras != null) {
            try {
                Object large = extras.get(Notification.EXTRA_LARGE_ICON_BIG);
                if (!(large instanceof Bitmap)) {
                    large = extras.get(Notification.EXTRA_LARGE_ICON);
                }
                if (large instanceof Bitmap) {
                    art = IconLoader.drawableToSquare(
                            new BitmapDrawable(getResources(), (Bitmap) large), 256);
                }
            } catch (Exception ignored) {
                // No usable bitmap in the extras.
            }
        }
        if (art != null) {
            CapsuleController.get(this).onMediaNotificationArt(sbn.getPackageName(), art);
        }
    }

    private boolean eligible(StatusBarNotification sbn) {
        if (getPackageName().equals(sbn.getPackageName()) || sbn.isOngoing()) {
            return false;
        }
        Notification notification = sbn.getNotification();
        if (notification == null) {
            return false;
        }
        int flags = notification.flags;
        if ((flags & Notification.FLAG_GROUP_SUMMARY) != 0
                || (flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) {
            return false;
        }
        if (Notification.CATEGORY_TRANSPORT.equals(notification.category)) {
            return false;
        }
        Bundle extras = notification.extras;
        return extras == null || !extras.containsKey(Notification.EXTRA_MEDIA_SESSION);
    }
}
