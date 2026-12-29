package com.notchcapsule.app;

import android.graphics.Bitmap;
import android.graphics.Color;

/**
 * Makes a small neon palette from album art or an app icon.
 * No third-party palette library is used, to keep the APK small.
 */
final class ArtworkPalette {

    static final int[] DEFAULT = {0xFF35F2FF, 0xFF7C5CFF, 0xFFFF3DBE};

    private static final int BUCKETS = 24;

    private ArtworkPalette() {
    }

    static int[] fromArtwork(Bitmap source) {
        if (source == null || source.isRecycled()) {
            return DEFAULT.clone();
        }
        Bitmap small = Bitmap.createScaledBitmap(source, 32, 32, true);
        int width = small.getWidth();
        int height = small.getHeight();
        int[] pixels = new int[width * height];
        small.getPixels(pixels, 0, width, 0, 0, width, height);
        if (small != source) {
            small.recycle();
        }

        float[] weights = new float[BUCKETS];
        float[] hueSums = new float[BUCKETS];
        float total = 0f;
        float[] hsv = new float[3];

        for (int pixel : pixels) {
            if (((pixel >>> 24) & 0xFF) < 128) {
                continue;
            }
            Color.colorToHSV(pixel, hsv);
            float h = hsv[0];
            float s = hsv[1];
            float v = hsv[2];
            if (v < 0.14f || s < 0.15f) {
                continue;
            }
            int bucket = Math.min(BUCKETS - 1, (int) (h / 360f * BUCKETS));
            float weight = (0.25f + s) * (0.35f + v) * (0.4f + s * v);
            weights[bucket] += weight;
            hueSums[bucket] += weight * h;
            total += weight;
        }

        if (total < 0.9f) {
            return DEFAULT.clone();
        }

        int best = 0;
        for (int i = 1; i < BUCKETS; i++) {
            if (weights[i] > weights[best]) {
                best = i;
            }
        }
        float hue1 = hueSums[best] / weights[best];

        int second = -1;
        float secondWeight = 0f;
        for (int i = 0; i < BUCKETS; i++) {
            int distance = Math.abs(i - best);
            distance = Math.min(distance, BUCKETS - distance);
            if (distance >= 5 && weights[i] > secondWeight) {
                secondWeight = weights[i];
                second = i;
            }
        }

        float hue2;
        float hue3;
        if (second != -1 && secondWeight >= Math.max(weights[best] * 0.2f, total * 0.07f)) {
            hue2 = hueSums[second] / secondWeight;
            float delta = shortestDelta(hue1, hue2);
            hue3 = norm(hue1 - delta * 0.45f);
        } else {
            hue2 = norm(hue1 + 42f);
            hue3 = norm(hue1 - 46f);
        }

        int first = Color.HSVToColor(new float[]{hue1, 0.92f, 1.0f});
        int middle = Color.HSVToColor(new float[]{hue2, 0.86f, 1.0f});
        int last = Color.HSVToColor(new float[]{hue3, 0.88f, 1.0f});
        return new int[]{first, middle, last};
    }

    /** Returns a color from the three-color neon ramp, with position wrapping at 1. */
    static int ramp(int[] colors, float position) {
        float p = position - (float) Math.floor(position);
        if (p < 0f) {
            p += 1f;
        }
        float scaled = p * 3f;
        if (scaled < 1f) {
            return lerpColor(colors[0], colors[1], scaled);
        }
        if (scaled < 2f) {
            return lerpColor(colors[1], colors[2], scaled - 1f);
        }
        return lerpColor(colors[2], colors[0], scaled - 2f);
    }

    static int lerpColor(int from, int to, float t) {
        float f = Math.max(0f, Math.min(1f, t));
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * f);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * f);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * f);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static float norm(float hue) {
        float h = hue % 360f;
        return h < 0f ? h + 360f : h;
    }

    private static float shortestDelta(float from, float to) {
        float d = to - from;
        if (d > 180f) {
            d -= 360f;
        } else if (d < -180f) {
            d += 360f;
        }
        return d;
    }
}
