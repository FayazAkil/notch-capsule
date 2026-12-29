package com.notchcapsule.app;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;

/** Generated artwork for the "Test music" preview. It keeps the APK free of image assets. */
final class DemoArtwork {

    private DemoArtwork() {
    }

    static Bitmap create(int size) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        paint.setShader(new LinearGradient(0, 0, size, size,
                new int[]{0xFF0A0E2C, 0xFF25104F, 0xFF061326}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(0, 0, size, size, paint);

        // A neon sun going down behind a striped horizon.
        paint.setShader(new LinearGradient(0, size * 0.18f, 0, size * 0.62f,
                new int[]{0xFFFF4FC3, 0xFFFF7E5F, 0xFFFFD36E}, null, Shader.TileMode.CLAMP));
        canvas.drawCircle(size * 0.5f, size * 0.44f, size * 0.23f, paint);
        paint.setShader(null);

        paint.setColor(0xF2140B36);
        RectF horizon = new RectF(0, size * 0.59f, size, size);
        canvas.drawRect(horizon, paint);

        paint.setShader(new LinearGradient(0, size * 0.59f, 0, size,
                new int[]{0xFF32145E, 0xFF071326}, null, Shader.TileMode.CLAMP));
        canvas.drawRect(horizon, paint);
        paint.setShader(null);

        // Sun reflection stripes.
        float[] widths = {0.50f, 0.40f, 0.31f, 0.22f, 0.14f};
        int[] colors = {0xB3FF7E5F, 0xA6FF59C6, 0x8C8A7CFF, 0x735BD8FF, 0x5935F2FF};
        paint.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < widths.length; i++) {
            float y = size * (0.65f + i * 0.072f);
            float half = size * widths[i] * 0.5f;
            paint.setColor(colors[i]);
            paint.setStrokeWidth(size * 0.022f);
            canvas.drawLine(size * 0.5f - half, y, size * 0.5f + half, y, paint);
        }

        // A few small stars.
        paint.setColor(0xCCBFEFFF);
        float[] starX = {0.16f, 0.80f, 0.70f, 0.26f, 0.88f};
        float[] starY = {0.16f, 0.21f, 0.11f, 0.08f, 0.40f};
        float[] starR = {0.009f, 0.007f, 0.005f, 0.005f, 0.004f};
        for (int i = 0; i < starX.length; i++) {
            canvas.drawCircle(size * starX[i], size * starY[i], size * starR[i], paint);
        }
        return bitmap;
    }
}
