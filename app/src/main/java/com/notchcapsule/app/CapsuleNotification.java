package com.notchcapsule.app;

import android.app.Notification;
import android.content.Context;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.service.notification.StatusBarNotification;

/** One alert shown as an expanded capsule. */
final class CapsuleNotification {

    final String appName;
    final String title;
    final String text;
    final Bitmap icon;
    final Bitmap badge;
    final int[] palette;

    CapsuleNotification(String appName, String title, String text, Bitmap icon, int[] palette) {
        this(appName, title, text, icon, null, palette);
    }

    CapsuleNotification(String appName, String title, String text, Bitmap icon, Bitmap badge, int[] palette) {
        this.appName = appName == null ? "" : appName;
        this.title = title == null ? "" : title;
        this.text = text == null ? "" : text;
        this.icon = icon;
        this.badge = badge;
        this.palette = palette == null || palette.length < 3 ? ArtworkPalette.DEFAULT.clone() : palette;
    }

    static CapsuleNotification fromSbn(Context context, StatusBarNotification sbn, int iconSizePx) {
        Notification notification = sbn.getNotification();
        if (notification == null) {
            return null;
        }
        Bundle extras = notification.extras == null ? Bundle.EMPTY : notification.extras;

        String title = clean(extras.getCharSequence(Notification.EXTRA_TITLE));
        if (title.isEmpty()) {
            title = clean(extras.getCharSequence(Notification.EXTRA_TITLE_BIG));
        }
        String text = clean(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (text.isEmpty()) {
            text = clean(extras.getCharSequence(Notification.EXTRA_TEXT));
        }
        if (text.isEmpty()) {
            text = clean(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT));
        }
        if (text.isEmpty()) {
            CharSequence[] lines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);
            if (lines != null) {
                StringBuilder builder = new StringBuilder();
                for (CharSequence line : lines) {
                    String value = clean(line);
                    if (value.isEmpty()) {
                        continue;
                    }
                    if (builder.length() > 0) {
                        builder.append(" · ");
                    }
                    builder.append(value);
                    if (builder.length() > 160) {
                        break;
                    }
                }
                text = builder.toString();
            }
        }
        if (text.isEmpty()) {
            text = clean(notification.tickerText);
        }

        String appName = appLabel(context, sbn.getPackageName());
        if (title.isEmpty() && text.isEmpty()) {
            return null;
        }
        if (title.isEmpty()) {
            title = appName.isEmpty() ? "New notification" : appName;
        }
        if (appName.isEmpty()) {
            appName = "Notification";
        }

        Bitmap icon = IconLoader.loadNotificationIcon(context, sbn, iconSizePx);
        Bitmap badge = null;
        try {
            Notification live = sbn.getNotification();
            if (live != null && live.getLargeIcon() != null) {
                badge = IconLoader.loadAppIcon(context, sbn.getPackageName(), iconSizePx);
            }
        } catch (Exception ignored) {
            // No app badge; the avatar still carries the notification.
        }
        int[] palette = icon == null ? ArtworkPalette.DEFAULT.clone() : ArtworkPalette.fromArtwork(icon);
        return new CapsuleNotification(appName, title, text, icon, badge, palette);
    }

    static String signature(StatusBarNotification sbn) {
        Notification notification = sbn.getNotification();
        if (notification == null) {
            return "";
        }
        Bundle extras = notification.extras == null ? Bundle.EMPTY : notification.extras;
        String title = clean(extras.getCharSequence(Notification.EXTRA_TITLE));
        String bigTitle = clean(extras.getCharSequence(Notification.EXTRA_TITLE_BIG));
        String text = clean(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        String shortText = clean(extras.getCharSequence(Notification.EXTRA_TEXT));
        return title + "\u0001" + bigTitle + "\u0001" + text + "\u0001" + shortText
                + "\u0001" + notification.when;
    }

    static String appLabel(Context context, String packageName) {
        try {
            CharSequence label = context.getPackageManager().getApplicationLabel(
                    context.getPackageManager().getApplicationInfo(packageName, 0));
            return label == null ? "" : label.toString().trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String clean(CharSequence value) {
        if (value == null) {
            return "";
        }
        String string = value.toString().trim().replaceAll("\\s+", " ");
        return string.length() > 220 ? string.substring(0, 220) + "…" : string;
    }
}
