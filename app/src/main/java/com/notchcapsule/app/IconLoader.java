package com.notchcapsule.app;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.service.notification.StatusBarNotification;

/** Loads small, square bitmaps for notification icons and app icons. */
final class IconLoader {

    private IconLoader() {
    }

    static Bitmap loadNotificationIcon(Context context, StatusBarNotification sbn, int sizePx) {
        try {
            if (sbn.getNotification().getLargeIcon() != null) {
                Drawable large = sbn.getNotification().getLargeIcon().loadDrawable(context);
                Bitmap bitmap = drawableToSquare(large, sizePx);
                if (bitmap != null) {
                    return bitmap;
                }
            }
        } catch (Exception ignored) {
            // Fall through to the app icon.
        }

        Bitmap appIcon = loadAppIcon(context, sbn.getPackageName(), sizePx);
        if (appIcon != null) {
            return appIcon;
        }

        try {
            if (sbn.getNotification().getSmallIcon() != null) {
                Drawable small = sbn.getNotification().getSmallIcon().loadDrawable(context);
                return drawableToSquare(small, sizePx);
            }
        } catch (Exception ignored) {
            // The capsule draws a neon placeholder when no icon can be loaded.
        }
        return null;
    }

    static Bitmap loadAppIcon(Context context, String packageName, int sizePx) {
        try {
            Drawable drawable = context.getPackageManager().getApplicationIcon(packageName);
            return drawableToSquare(drawable, sizePx);
        } catch (Exception ignored) {
            return null;
        }
    }

    static Bitmap drawableToSquare(Drawable drawable, int sizePx) {
        if (drawable == null || sizePx <= 0) {
            return null;
        }
        try {
            Bitmap bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            int intrinsicWidth = drawable.getIntrinsicWidth();
            int intrinsicHeight = drawable.getIntrinsicHeight();
            if (intrinsicWidth > 0 && intrinsicHeight > 0) {
                float scale = Math.max(sizePx / (float) intrinsicWidth, sizePx / (float) intrinsicHeight);
                int drawWidth = Math.max(1, Math.round(intrinsicWidth * scale));
                int drawHeight = Math.max(1, Math.round(intrinsicHeight * scale));
                int left = (sizePx - drawWidth) / 2;
                int top = (sizePx - drawHeight) / 2;
                drawable.setBounds(left, top, left + drawWidth, top + drawHeight);
            } else {
                drawable.setBounds(0, 0, sizePx, sizePx);
            }
            drawable.draw(canvas);
            return bitmap;
        } catch (Exception ignored) {
            return null;
        }
    }

    static Bitmap centerCropSquare(Bitmap source, int sizePx) {
        if (source == null || source.isRecycled()) {
            return null;
        }
        try {
            int width = source.getWidth();
            int height = source.getHeight();
            int side = Math.min(width, height);
            int left = (width - side) / 2;
            int top = (height - side) / 2;
            // Do not recycle the source: it may be a bitmap owned by MediaMetadata.
            Bitmap cropped = Bitmap.createBitmap(source, left, top, side, side);
            if (cropped.getWidth() == sizePx && cropped.getHeight() == sizePx) {
                return cropped;
            }
            return Bitmap.createScaledBitmap(cropped, sizePx, sizePx, true);
        } catch (Exception ignored) {
            return source;
        }
    }
}
