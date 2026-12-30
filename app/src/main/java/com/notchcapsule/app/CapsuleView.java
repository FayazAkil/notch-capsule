package com.notchcapsule.app;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Choreographer;
import android.view.View;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import java.util.Locale;

/**
 * Draws the Dynamic Island style pill around the notch: alerts, the neon music
 * bars, the live call timer, earbud and charging notices. One tiny software
 * layer is used so the glow can be blurred cheaply.
 */
final class CapsuleView extends View implements Choreographer.FrameCallback {

    interface VisibilityListener {
        void onVisibilityChanged(boolean visible);
    }

    static final int NOTICE_CHARGING = 1;
    static final int NOTICE_EARBUDS = 2;

    private static final int MODE_HIDDEN = 0;
    private static final int MODE_NOTIFICATION = 1;
    private static final int MODE_MUSIC = 2;
    private static final int MODE_CALL = 3;
    private static final int MODE_NOTICE = 4;

    private static final int BARS = 10;
    private static final int CALL_BARS = 5;
    private static final long EXPAND_MS = 420L;
    private static final long COLLAPSE_MS = 300L;
    private static final long HIDE_MS = 280L;
    private static final float MIN_LEVEL = 0.03f;
    private static final float AUDIBLE_LEVEL = 0.06f;
    private static final long AUDIBLE_HOLD_MS = 4500L;

    private static final int CALL_GREEN = 0xFF35E27A;
    private static final int CALL_GREEN_SOFT = 0xFFA2FFC9;
    private static final int CHARGE_GREEN = 0xFF39E581;
    private static final int EARBUDS_BLUE = 0xFF9BB6FF;
    private static final int WARN_YELLOW = 0xFFFFD36E;
    private static final int[] CALL_PALETTE = {0xFF48F092, 0xFFFFD36E, 0xFFFF9A62};

    private final float density;
    private final float scaledDensity;

    // Geometry, in pixels. The island stays small and centered around the cutout.
    private int screenW = 1;
    private int screenH = 1;
    private float centerX;
    private int cutoutW;
    private float compactW;
    private float compactH;
    private float anchorTop;
    private float contentTop;
    private float notifW;
    private float notifH;
    private float musicW;
    private float musicH;
    private float callW;
    private float callH;
    private float noticeW;
    private float noticeH;
    private float curW;
    private float curH;
    private float curTop;
    private float curCx;

    // State.
    private boolean visible;
    private int targetMode = MODE_HIDDEN;
    private boolean collapsingToCompact;
    private float islandAlpha = 1f;
    private CapsuleNotification card;
    private MusicState music;
    private boolean musicPlaying;
    private long musicStartMs;
    private int callState = StatusMonitor.CALL_ACTIVE;
    private long callStartMs;
    private int noticeKind = NOTICE_CHARGING;
    private String noticeLabel = "";
    private int noticeLevel = -1;
    private float colorPhase;

    // Alpha channels for each content type.
    private final AlphaChannel notif = new AlphaChannel();
    private final AlphaChannel musicAlpha = new AlphaChannel();
    private final AlphaChannel callAlpha = new AlphaChannel();
    private final AlphaChannel noticeAlpha = new AlphaChannel();

    // Animated values.
    private ValueAnimator geoAnim;
    private ValueAnimator seedAnim;
    private ValueAnimator dismissAnim;
    private Runnable collapseDone;
    private boolean framePosted;
    private VisibilityListener visibilityListener;
    private long lastFrameNs;

    // Visualizer data.
    private final float[] barTarget = new float[BARS];
    private final float[] barCur = new float[BARS];
    private final float[] synthScratch = new float[BARS];
    private final float[] spectrum = new float[BARS];
    private long spectrumAt;
    private boolean hasSpectrum;
    private long lastAudibleAt;
    private final float[] callBarCur = new float[CALL_BARS];

    // Palette and bitmaps.
    private final int[] paletteCur = ArtworkPalette.DEFAULT.clone();
    private final int[] paletteTarget = ArtworkPalette.DEFAULT.clone();
    private Bitmap notifIconRounded;
    private Bitmap notifBadgeRounded;
    private Bitmap musicArtRounded;
    private Bitmap lastMusicArtSource;

    // Paints, shaders and icons.
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tileGlyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint iconCirclePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyphStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint appPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint bodyTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint notePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint callPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint noticePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF scratchRect = new RectF();
    private final Path clipPath = new Path();
    private final Path glyphPath = new Path();
    private Drawable callIcon;

    private long borderKeyLeft = Long.MIN_VALUE;
    private long borderKeyTop = Long.MIN_VALUE;
    private long borderKeyW = Long.MIN_VALUE;
    private int borderKeyC0;
    private int borderKeyC1;
    private int borderKeyC2;
    private boolean borderValid;
    private float bodyKeyTop = Float.NaN;
    private float bodyKeyH = Float.NaN;

    private final Interpolator expandInterpolator = new PathInterpolator(0.18f, 0.9f, 0.12f, 1f);
    private final Interpolator collapseInterpolator = new PathInterpolator(0.3f, 0f, 0.2f, 1f);

    CapsuleView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        scaledDensity = context.getResources().getDisplayMetrics().scaledDensity;

        setLayerType(LAYER_TYPE_SOFTWARE, null);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        setWillNotDraw(false);

        bodyPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1.0f));
        glowPaint.setStyle(Paint.Style.FILL);
        glowPaint.setMaskFilter(new BlurMaskFilter(dp(9f), BlurMaskFilter.Blur.NORMAL));
        barGlowPaint.setStyle(Paint.Style.FILL);
        barGlowPaint.setMaskFilter(new BlurMaskFilter(dp(4.0f), BlurMaskFilter.Blur.NORMAL));
        barPaint.setStyle(Paint.Style.FILL);
        artBorderPaint.setStyle(Paint.Style.STROKE);
        artBorderPaint.setStrokeWidth(dp(1.0f));
        placeholderPaint.setStyle(Paint.Style.FILL);
        tileGlyphPaint.setStyle(Paint.Style.FILL);
        tileGlyphPaint.setColor(Color.WHITE);
        iconCirclePaint.setStyle(Paint.Style.FILL);
        glyphFillPaint.setStyle(Paint.Style.FILL);
        glyphStrokePaint.setStyle(Paint.Style.STROKE);
        glyphStrokePaint.setStrokeCap(Paint.Cap.ROUND);
        glyphStrokePaint.setStrokeJoin(Paint.Join.ROUND);

        appPaint.setTextSize(scaledDensity * 10.4f);
        appPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        appPaint.setTextAlign(Paint.Align.RIGHT);
        titlePaint.setTextSize(scaledDensity * 15.2f);
        titlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        bodyTextPaint.setTextSize(scaledDensity * 12.8f);
        bodyTextPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        notePaint.setTextSize(scaledDensity * 15.0f);
        notePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        notePaint.setTextAlign(Paint.Align.CENTER);
        callPaint.setTextSize(scaledDensity * 14.0f);
        callPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        noticePaint.setTextSize(scaledDensity * 14.6f);
        noticePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));

        try {
            callIcon = context.getDrawable(R.drawable.ic_call);
            if (callIcon != null) {
                callIcon = callIcon.mutate();
            }
        } catch (Exception ignored) {
            callIcon = null;
        }

        resetValues();
    }

    // ---------------------------------------------------------------------------------------------
    // Public commands, always called on the main thread
    // ---------------------------------------------------------------------------------------------

    void setGeometry(int screenWidth, int screenHeight, int cutoutCenterX, int cutoutCenterY,
                     int cutoutHeight, int cutoutWidth, int belowTop, boolean belowStatusBar) {
        this.screenW = Math.max(1, screenWidth);
        this.screenH = Math.max(1, screenHeight);
        // Keep the island centered like the iOS original, even on phones with a
        // punch-hole camera in one corner.
        if (Math.abs(cutoutCenterX - screenW / 2) <= dp(22f)) {
            centerX = cutoutCenterX;
        } else {
            centerX = screenW / 2f;
        }
        cutoutW = Math.max(1, cutoutWidth);

        compactH = dp(37f);
        float maxW = Math.max(dp(96f), screenW - dp(12f));
        compactW = Math.min(maxW, Math.max(dp(126f), cutoutWidth + dp(28f)));
        anchorTop = belowStatusBar
                ? Math.max(0f, belowTop)
                : Math.max(0f, cutoutCenterY - compactH / 2f);
        // Alerts and notices sit below the cutout, never inside it.
        float clearTop = belowStatusBar
                ? Math.max(0f, belowTop)
                : Math.max(anchorTop + compactH + dp(4f), belowTop);
        if (clearTop + dp(58f) > screenH) {
            clearTop = anchorTop;
        }
        contentTop = clearTop;

        musicW = Math.min(Math.max(compactW, dp(190f)), maxW);
        musicH = dp(42f);
        callW = Math.min(Math.max(compactW, dp(186f)), maxW);
        callH = dp(40f);
        noticeW = Math.min(Math.max(compactW, dp(228f)), maxW);
        noticeH = dp(56f);
        notifW = Math.min(Math.max(compactW, dp(296f)), maxW);
        notifH = dp(60f);

        cancelGeo();
        if (!visible || collapsingToCompact || targetMode == MODE_HIDDEN) {
            snapGeometryTo(compactW, compactH, anchorTop);
        } else {
            snapGeometryTo(targetWidth(targetMode), targetHeight(targetMode), targetTop(targetMode));
        }

        borderValid = false;
        bodyKeyTop = Float.NaN;
        invalidate();
    }

    void setVisibilityListener(VisibilityListener listener) {
        visibilityListener = listener;
    }

    boolean isVisible() {
        return visible;
    }

    /** Screen-space strip just under the compact pill for the swipe-up gesture. */
    Rect getSwipeZone() {
        float zoneW = Math.max(dp(120f), Math.min(compactW + dp(28f), screenW - dp(8f)));
        float zoneH = dp(36f);
        int width = Math.max(1, Math.round(zoneW));
        int height = Math.max(1, Math.round(zoneH));
        int left = Math.round(centerX - zoneW / 2f);
        float baseTop = anchorTop;
        float baseH = compactH;
        if (visible && !collapsingToCompact
                && (targetMode == MODE_NOTIFICATION || targetMode == MODE_NOTICE)) {
            baseTop = targetTop(targetMode);
            baseH = targetHeight(targetMode);
        }
        int top = Math.max(0, Math.round(baseTop + baseH - dp(8f)));
        if (left + width > screenW) {
            left = Math.max(0, screenW - width);
        }
        if (left < 0) {
            left = 0;
        }
        return new Rect(left, top, left + width, top + height);
    }

    /** Slides the capsule up and fades it out fast after a swipe. */
    void dismissNow(final Runnable done) {
        cancelGeo();
        cancelAlphas();
        cancelSeedAnim();
        cancelDismissAnim();
        collapseDone = null;
        collapsingToCompact = true;
        if (!visible) {
            if (done != null) {
                done.run();
            }
            return;
        }
        stopFrames();
        final float startTrans = getTranslationY();
        final float endTrans = -dp(24f);
        final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(130L);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                setAlpha(1f - t);
                setTranslationY(startTrans + (endTrans - startTrans) * t);
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (dismissAnim == animation) {
                    dismissAnim = null;
                    setAlpha(1f);
                    setTranslationY(0f);
                    targetMode = MODE_HIDDEN;
                    collapsingToCompact = false;
                    islandAlpha = 1f;
                    stopFrames();
                    setVisible(false);
                    invalidate();
                    if (done != null) {
                        done.run();
                    }
                }
            }
        });
        dismissAnim = animator;
        animator.start();
    }

    private void setVisible(boolean nowVisible) {
        if (visible == nowVisible) {
            return;
        }
        visible = nowVisible;
        if (visibilityListener != null) {
            visibilityListener.onVisibilityChanged(nowVisible);
        }
    }

    private void cancelDismissAnim() {
        if (dismissAnim != null) {
            ValueAnimator old = dismissAnim;
            dismissAnim = null;
            old.cancel();
        }
        setAlpha(1f);
        setTranslationY(0f);
    }

    void showNotification(CapsuleNotification notification) {
        if (notification == null) {
            return;
        }
        boolean snap = !visible || collapsingToCompact;
        prepareNotification(notification, snap);
        beginShow(MODE_NOTIFICATION, snap ? 230L : 160L);
    }

    void showMusic(MusicState state) {
        if (state == null) {
            return;
        }
        boolean snap = !visible || collapsingToCompact;
        prepareMusic(state, snap);
        beginShow(MODE_MUSIC, snap ? 230L : 150L);
    }

    void showCall(int state, long startedAtElapsedMs) {
        if (state != StatusMonitor.CALL_RINGING && state != StatusMonitor.CALL_ACTIVE) {
            return;
        }
        boolean snap = !visible || collapsingToCompact;
        callState = state;
        callStartMs = startedAtElapsedMs;
        beginShow(MODE_CALL, snap ? 220L : 150L);
    }

    void showNotice(int kind, String label, int level) {
        noticeKind = kind == NOTICE_EARBUDS ? NOTICE_EARBUDS : NOTICE_CHARGING;
        noticeLabel = label == null ? "" : label;
        noticeLevel = level;
        boolean snap = !visible || collapsingToCompact;
        beginShow(MODE_NOTICE, snap ? 210L : 150L);
    }

    /** Brings a freshly created view to the compact pill before a show call. */
    private void beginShow(int mode, long fadeMs) {
        cancelDismissAnim();
        cancelSeedAnim();
        cancelGeo();
        collapseDone = null;
        collapsingToCompact = false;
        islandAlpha = 1f;
        boolean wasHidden = !visible;
        if (wasHidden) {
            snapGeometryTo(compactW, compactH, anchorTop);
            snapAlphas(0f);
            targetMode = mode;
            setVisible(true);
            startFrames();
        } else {
            targetMode = mode;
        }
        fadeTo(mode, wasHidden ? fadeMs : 160L);
        startGeo(targetWidth(mode), targetHeight(mode), targetTop(mode), EXPAND_MS, expandInterpolator, null);
        invalidate();
    }

    private void fadeTo(int mode, long duration) {
        notif.animateTo(mode == MODE_NOTIFICATION ? 1f : 0f, duration, 0L);
        musicAlpha.animateTo(mode == MODE_MUSIC ? 1f : 0f, duration, 0L);
        callAlpha.animateTo(mode == MODE_CALL ? 1f : 0f, duration, 0L);
        noticeAlpha.animateTo(mode == MODE_NOTICE ? 1f : 0f, duration, 0L);
    }

    void collapseToCompact(final Runnable done) {
        if (!visible) {
            if (done != null) {
                done.run();
            }
            return;
        }
        cancelDismissAnim();
        cancelSeedAnim();
        islandAlpha = 1f;
        collapsingToCompact = true;
        collapseDone = done;
        notif.animateTo(0f, 170L, 0L);
        musicAlpha.animateTo(0f, 170L, 0L);
        callAlpha.animateTo(0f, 170L, 0L);
        noticeAlpha.animateTo(0f, 170L, 0L);
        startGeo(compactW, compactH, anchorTop, COLLAPSE_MS, collapseInterpolator, new Runnable() {
            @Override
            public void run() {
                collapsingToCompact = false;
                Runnable callback = collapseDone;
                collapseDone = null;
                if (callback != null) {
                    callback.run();
                }
            }
        });
        invalidate();
    }

    void hideCompact() {
        if (!visible) {
            return;
        }
        cancelDismissAnim();
        collapsingToCompact = true;
        collapseDone = null;
        cancelGeo();
        cancelAlphas();
        snapAlphas(0f);
        snapGeometryTo(compactW, compactH, anchorTop);

        cancelSeedAnim();
        final float start = islandAlpha <= 0.01f ? 1f : islandAlpha;
        final ValueAnimator animator = ValueAnimator.ofFloat(start, 0f);
        animator.setDuration(HIDE_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                islandAlpha = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (seedAnim == animation) {
                    seedAnim = null;
                    islandAlpha = 1f;
                    setVisible(false);
                    targetMode = MODE_HIDDEN;
                    collapsingToCompact = false;
                    stopFrames();
                    invalidate();
                }
            }
        });
        seedAnim = animator;
        animator.start();
    }

    void reset() {
        cancelGeo();
        cancelAlphas();
        cancelSeedAnim();
        cancelDismissAnim();
        collapseDone = null;
        collapsingToCompact = false;
        resetValues();
        stopFrames();
        invalidate();
    }

    void setSpectrum(float[] bands, long timeMs) {
        if (bands == null || bands.length != BARS) {
            return;
        }
        System.arraycopy(bands, 0, spectrum, 0, BARS);
        spectrumAt = timeMs;
        hasSpectrum = true;
        float peak = 0f;
        for (int i = 0; i < BARS; i++) {
            if (bands[i] > peak) {
                peak = bands[i];
            }
        }
        if (peak > AUDIBLE_LEVEL) {
            lastAudibleAt = timeMs;
        }
    }

    private void resetValues() {
        setVisible(false);
        targetMode = MODE_HIDDEN;
        collapsingToCompact = false;
        islandAlpha = 1f;
        snapAlphas(0f);
        card = null;
        music = null;
        musicPlaying = false;
        musicStartMs = 0;
        callState = StatusMonitor.CALL_ACTIVE;
        callStartMs = 0;
        noticeKind = NOTICE_CHARGING;
        noticeLabel = "";
        noticeLevel = -1;
        lastFrameNs = 0;
        colorPhase = 0f;
        notifIconRounded = null;
        musicArtRounded = null;
        lastMusicArtSource = null;
        hasSpectrum = false;
        spectrumAt = 0;
        lastAudibleAt = 0;
        System.arraycopy(ArtworkPalette.DEFAULT, 0, paletteCur, 0, 3);
        System.arraycopy(ArtworkPalette.DEFAULT, 0, paletteTarget, 0, 3);
        for (int i = 0; i < BARS; i++) {
            barCur[i] = MIN_LEVEL;
            barTarget[i] = MIN_LEVEL;
            spectrum[i] = MIN_LEVEL;
        }
        for (int i = 0; i < CALL_BARS; i++) {
            callBarCur[i] = 0.35f;
        }
        curCx = centerX;
        borderValid = false;
        bodyKeyTop = Float.NaN;
    }

    // ---------------------------------------------------------------------------------------------
    // Payload preparation
    // ---------------------------------------------------------------------------------------------

    private void prepareNotification(CapsuleNotification notification, boolean snapPalette) {
        card = notification;
        int iconSize = Math.max(1, Math.round(dp(40f)));
        notifIconRounded = buildRounded(notification.icon, iconSize, iconSize / 2f);
        notifBadgeRounded = notification.badge == null ? null
                : buildRounded(notification.badge, Math.max(1, Math.round(dp(16f))), dp(8f));
        setPaletteTarget(notification.palette, snapPalette);
    }

    private void prepareMusic(MusicState state, boolean snapPalette) {
        boolean newTrack = music == null || !music.trackId.equals(state.trackId);
        boolean wasPlaying = musicPlaying;
        if (newTrack) {
            hasSpectrum = false;
            spectrumAt = 0;
            lastAudibleAt = 0;
        }
        music = state;
        if (state.albumArt != lastMusicArtSource || (state.albumArt == null && musicArtRounded != null)) {
            lastMusicArtSource = state.albumArt;
            int artSize = Math.max(1, Math.round(dp(26f)));
            musicArtRounded = buildRounded(state.albumArt, artSize, dp(8f));
            artBorderPaint.setStrokeWidth(dp(1.0f));
        }
        setPaletteTarget(state.palette, snapPalette);
        musicPlaying = state.playing;
        if (state.playing && (!wasPlaying || newTrack)) {
            musicStartMs = SystemClock.uptimeMillis();
        }
        if (!state.playing) {
            musicStartMs = 0;
        }
    }

    private void setPaletteTarget(int[] palette, boolean snap) {
        for (int i = 0; i < 3; i++) {
            paletteTarget[i] = palette[i];
            if (snap) {
                paletteCur[i] = palette[i];
            }
        }
    }

    private Bitmap buildRounded(Bitmap source, int sizePx, float radiusPx) {
        if (source == null || source.isRecycled() || sizePx <= 0) {
            return null;
        }
        try {
            Bitmap out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Path path = new Path();
            path.addRoundRect(0f, 0f, sizePx, sizePx, radiusPx, radiusPx, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(path);
            bitmapPaint.setAlpha(255);
            canvas.drawBitmap(source, null, new RectF(0f, 0f, sizePx, sizePx), bitmapPaint);
            canvas.restore();
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Geometry and animation helpers
    // ---------------------------------------------------------------------------------------------

    private float targetWidth(int mode) {
        switch (mode) {
            case MODE_NOTIFICATION:
                return notifW;
            case MODE_MUSIC:
                return musicW;
            case MODE_CALL:
                return callW;
            case MODE_NOTICE:
                return noticeW;
            default:
                return compactW;
        }
    }

    private float targetHeight(int mode) {
        switch (mode) {
            case MODE_NOTIFICATION:
                return notifH;
            case MODE_MUSIC:
                return musicH;
            case MODE_CALL:
                return callH;
            case MODE_NOTICE:
                return noticeH;
            default:
                return compactH;
        }
    }

    private float targetTop(int mode) {
        if (mode == MODE_NOTIFICATION || mode == MODE_NOTICE) {
            return contentTop;
        }
        return anchorTop;
    }

    private void snapGeometryTo(float w, float h, float top) {
        curW = w;
        curH = h;
        curTop = top;
        curCx = centerX;
    }

    private void cancelGeo() {
        if (geoAnim != null) {
            ValueAnimator old = geoAnim;
            geoAnim = null;
            old.cancel();
        }
    }

    private void cancelAlphas() {
        notif.cancel();
        musicAlpha.cancel();
        callAlpha.cancel();
        noticeAlpha.cancel();
    }

    private void snapAlphas(float value) {
        cancelAlphas();
        notif.value = value;
        musicAlpha.value = value;
        callAlpha.value = value;
        noticeAlpha.value = value;
    }

    private void cancelSeedAnim() {
        if (seedAnim != null) {
            ValueAnimator old = seedAnim;
            seedAnim = null;
            old.cancel();
        }
    }

    private void startGeo(float targetW, float targetH, float targetTop, long duration,
                          Interpolator interpolator, final Runnable endAction) {
        cancelGeo();
        final float startW = curW;
        final float startH = curH;
        final float startTop = curTop;
        final float startCx = curCx;
        final float endW = Math.max(dp(8f), Math.min(targetW, screenW - dp(2f)));
        final float endH = targetH;
        final float endTop = targetTop;
        final float endCx = centerX;

        if (Math.abs(endW - startW) < 0.5f && Math.abs(endH - startH) < 0.5f
                && Math.abs(endTop - startTop) < 0.5f && Math.abs(endCx - startCx) < 0.5f) {
            snapGeometryTo(endW, endH, endTop);
            invalidate();
            if (endAction != null) {
                post(endAction);
            }
            return;
        }

        final ValueAnimator animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(duration);
        animator.setInterpolator(interpolator);
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                float t = (Float) animation.getAnimatedValue();
                curW = startW + (endW - startW) * t;
                curH = startH + (endH - startH) * t;
                curTop = startTop + (endTop - startTop) * t;
                curCx = startCx + (endCx - startCx) * t;
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (geoAnim == animation) {
                    geoAnim = null;
                    snapGeometryTo(endW, endH, endTop);
                    invalidate();
                    if (endAction != null) {
                        endAction.run();
                    }
                }
            }
        });
        geoAnim = animator;
        animator.start();
    }

    /** One animated alpha value. Calls are main-thread only. */
    private final class AlphaChannel {
        float value;
        ValueAnimator anim;

        void animateTo(float target, long duration, long delay) {
            cancel();
            if (Math.abs(target - value) < 0.001f) {
                value = target;
                invalidate();
                return;
            }
            final ValueAnimator animator = ValueAnimator.ofFloat(value, target);
            animator.setDuration(duration);
            animator.setStartDelay(delay);
            animator.setInterpolator(new DecelerateInterpolator());
            animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator animation) {
                    value = (Float) animation.getAnimatedValue();
                    invalidate();
                }
            });
            animator.addListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (anim == animation) {
                        anim = null;
                        value = target;
                        invalidate();
                    }
                }
            });
            anim = animator;
            animator.start();
        }

        void cancel() {
            if (anim != null) {
                ValueAnimator old = anim;
                anim = null;
                old.cancel();
            }
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Frame loop and visualizer data
    // ---------------------------------------------------------------------------------------------

    private void startFrames() {
        if (!framePosted) {
            framePosted = true;
            lastFrameNs = 0L;
            Choreographer.getInstance().postFrameCallback(this);
        }
    }

    private void stopFrames() {
        if (framePosted) {
            Choreographer.getInstance().removeFrameCallback(this);
            framePosted = false;
        }
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        framePosted = false;
        if (!visible) {
            return;
        }
        float dt = 0.016f;
        if (lastFrameNs != 0L) {
            dt = Math.min(0.05f, Math.max(0.004f, (frameTimeNanos - lastFrameNs) / 1_000_000_000f));
        }
        lastFrameNs = frameTimeNanos;

        for (int i = 0; i < 3; i++) {
            int current = paletteCur[i];
            int target = paletteTarget[i];
            if (current != target) {
                int next = ArtworkPalette.lerpColor(current, target, 0.12f);
                if (next == current) {
                    next = target;
                }
                paletteCur[i] = next;
            }
        }

        if (musicAlpha.value > 0.01f) {
            long now = SystemClock.uptimeMillis();
            if (musicPlaying) {
                boolean fresh = hasSpectrum && now - spectrumAt < 900L;
                boolean audible = lastAudibleAt != 0L && now - lastAudibleAt < AUDIBLE_HOLD_MS;
                if (fresh && audible) {
                    System.arraycopy(spectrum, 0, barTarget, 0, BARS);
                } else {
                    computeSynthBars(now);
                    System.arraycopy(synthScratch, 0, barTarget, 0, BARS);
                }
                float frameScale = dt * 60f;
                for (int i = 0; i < BARS; i++) {
                    float rate = barTarget[i] > barCur[i] ? 0.42f : 0.11f;
                    float adjusted = 1f - (float) Math.pow(1f - rate, frameScale);
                    barCur[i] += (barTarget[i] - barCur[i]) * adjusted;
                    barCur[i] = clamp(barCur[i], MIN_LEVEL, 1f);
                }
            } else {
                float decay = (float) Math.pow(0.12f, dt);
                for (int i = 0; i < BARS; i++) {
                    barCur[i] = Math.max(MIN_LEVEL, barCur[i] * decay);
                }
            }
        }

        if (callAlpha.value > 0.01f) {
            float t = SystemClock.uptimeMillis() / 1000f;
            float frameScale = dt * 60f;
            for (int i = 0; i < CALL_BARS; i++) {
                float wave = 0.46f
                        + 0.34f * (float) Math.sin(t * (5.4f + 0.42f * i) + i * 1.71f)
                        + 0.20f * (float) Math.sin(t * (2.2f + 0.16f * i) + i * 0.63f);
                wave = clamp(wave, 0.14f, 1f);
                float rate = wave > callBarCur[i] ? 0.34f : 0.14f;
                float adjusted = 1f - (float) Math.pow(1f - rate, frameScale);
                callBarCur[i] += (wave - callBarCur[i]) * adjusted;
                callBarCur[i] = clamp(callBarCur[i], 0.14f, 1f);
            }
        }

        colorPhase += dt * 0.055f;
        if (colorPhase > 1000f) {
            colorPhase -= 1000f;
        }

        invalidate();
        framePosted = true;
        Choreographer.getInstance().postFrameCallback(this);
    }

    private void computeSynthBars(long now) {
        if (musicStartMs == 0L) {
            musicStartMs = now;
        }
        float t = (now - musicStartMs) / 1000f;
        float beatPhase = (t * 2.0f) % 1f;
        float kick = (float) Math.exp(-beatPhase * 5.5f);
        float offBeatPhase = (t * 2.0f + 0.5f) % 1f;
        float offBeat = (float) Math.exp(-offBeatPhase * 7.0f) * 0.45f;
        for (int i = 0; i < BARS; i++) {
            float x = i / (float) (BARS - 1);
            float arch = 0.5f + 0.5f * (float) Math.sin(Math.PI * x);
            float wobble = 0.5f + 0.5f * (float) Math.sin(t * (5.1f + 0.45f * i) + i * 1.37f);
            float wobble2 = 0.5f + 0.5f * (float) Math.sin(t * (8.3f - 0.30f * i) + i * 2.2f + 1.1f);
            float energy = 0.28f * arch + 0.52f * arch * (0.35f + 0.65f * wobble) + 0.18f * wobble2;
            float value = 0.16f + energy * (0.55f + 0.40f * kick + 0.18f * offBeat);
            synthScratch[i] = clamp(value, 0.08f, 0.98f);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Drawing
    // ---------------------------------------------------------------------------------------------

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!visible || curW <= 0.5f || curH <= 0.5f || islandAlpha <= 0.01f) {
            return;
        }

        float w = curW;
        float h = curH;
        float left = curCx - w / 2f;
        float top = curTop;
        float right = left + w;
        float bottom = top + h;
        float radius = h / 2f;

        float average = averageBars();
        float pulse = 0.5f + 0.5f * (float) Math.sin(SystemClock.uptimeMillis() / 1000f * 2.6f);
        float musicWeight = musicAlpha.value;
        float callWeight = callAlpha.value;
        float noticeWeight = noticeAlpha.value;

        updateBodyPaint(top, h);
        bodyPaint.setAlpha((int) (255f * islandAlpha));

        int paletteAura = ArtworkPalette.lerpColor(paletteCur[1], paletteCur[2], 0.35f);
        int glowColor = paletteAura;
        if (callWeight > 0.01f) {
            glowColor = mixColor(glowColor, CALL_GREEN, callWeight);
        }
        if (noticeWeight > 0.01f) {
            glowColor = mixColor(glowColor,
                    noticeKind == NOTICE_CHARGING ? CHARGE_GREEN : EARBUDS_BLUE, noticeWeight);
        }

        float glowAlpha = 0.06f
                + musicWeight * (0.13f + 0.28f * average * (0.65f + 0.35f * pulse))
                + callWeight * (0.20f + 0.07f * pulse)
                + noticeWeight * 0.14f
                + notif.value * 0.04f;
        glowAlpha = clamp(glowAlpha * islandAlpha, 0f, 0.9f);
        glowPaint.setColor(glowColor);
        glowPaint.setAlpha((int) (255f * glowAlpha));
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, glowPaint);

        // Near-black island body.
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, bodyPaint);

        clipPath.reset();
        clipPath.addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);

        if (notif.value > 0.01f && card != null) {
            drawNotification(canvas, left, top, w, h, notif.value);
        }
        if (musicAlpha.value > 0.01f && music != null) {
            drawMusic(canvas, left, top, w, h, musicAlpha.value);
        }
        if (callAlpha.value > 0.01f) {
            drawCall(canvas, left, top, w, h, callAlpha.value, pulse);
        }
        if (noticeAlpha.value > 0.01f) {
            drawNotice(canvas, left, top, w, h, noticeAlpha.value);
        }
        canvas.restore();

        int c0 = paletteCur[0];
        int c1 = paletteCur[1];
        int c2 = paletteCur[2];
        if (callWeight > 0.01f) {
            c0 = mixColor(c0, CALL_GREEN, callWeight);
            c1 = mixColor(c1, CALL_GREEN_SOFT, callWeight);
            c2 = mixColor(c2, CALL_GREEN, callWeight);
        }
        if (noticeWeight > 0.01f) {
            int accent = noticeKind == NOTICE_CHARGING ? CHARGE_GREEN : EARBUDS_BLUE;
            c0 = mixColor(c0, accent, noticeWeight);
            c1 = mixColor(c1, 0xFFE8F0FF, noticeWeight * 0.7f);
            c2 = mixColor(c2, accent, noticeWeight);
        }
        updateBorderPaint(left, top, w, c0, c1, c2);
        float borderAlpha = 0.07f
                + musicWeight * (0.46f + 0.10f * pulse)
                + callWeight * 0.26f
                + noticeWeight * 0.14f
                + notif.value * 0.05f;
        borderPaint.setAlpha((int) (255f * clamp(borderAlpha * islandAlpha, 0f, 1f)));
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, borderPaint);
    }

    private void updateBodyPaint(float top, float h) {
        if (bodyKeyTop != top || bodyKeyH != h) {
            bodyKeyTop = top;
            bodyKeyH = h;
            bodyPaint.setShader(new LinearGradient(0f, top, 0f, top + h,
                    new int[]{0xFF12141E, 0xFF07080E, 0xFF000000},
                    new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP));
        }
    }

    private void updateBorderPaint(float left, float top, float w, int c0, int c1, int c2) {
        long keyLeft = Math.round(left * 4f);
        long keyTop = Math.round(top * 4f);
        long keyW = Math.round(w * 4f);
        if (borderValid && keyLeft == borderKeyLeft && keyTop == borderKeyTop && keyW == borderKeyW
                && c0 == borderKeyC0 && c1 == borderKeyC1 && c2 == borderKeyC2) {
            return;
        }
        borderValid = true;
        borderKeyLeft = keyLeft;
        borderKeyTop = keyTop;
        borderKeyW = keyW;
        borderKeyC0 = c0;
        borderKeyC1 = c1;
        borderKeyC2 = c2;
        borderPaint.setShader(new LinearGradient(left, top, left + w, top,
                new int[]{c0, c1, c2, c0},
                new float[]{0f, 0.34f, 0.68f, 1f}, Shader.TileMode.CLAMP));
    }

    private void drawNotification(Canvas canvas, float left, float top, float w, float h, float alpha) {
        if (card == null) {
            return;
        }
        float centerY = top + h / 2f;
        float iconSize = dp(40f);
        float iconLeft = left + dp(12f);
        scratchRect.set(iconLeft, centerY - iconSize / 2f,
                iconLeft + iconSize, centerY + iconSize / 2f);
        drawTile(canvas, scratchRect, notifIconRounded, paletteCur, alpha, false);

        // Small app badge on the avatar, like an iOS notification island.
        if (notifBadgeRounded != null) {
            float badgeSize = dp(16f);
            float badgeRight = iconLeft + iconSize + dp(2f);
            float badgeBottom = centerY + iconSize / 2f + dp(2f);
            float badgeLeft = badgeRight - badgeSize;
            float badgeTop = badgeBottom - badgeSize;
            bodyPaint.setAlpha(255);
            canvas.drawCircle(badgeLeft + badgeSize / 2f, badgeTop + badgeSize / 2f,
                    dp(10f), bodyPaint);
            scratchRect.set(badgeLeft, badgeTop, badgeRight, badgeBottom);
            drawTile(canvas, scratchRect, notifBadgeRounded, paletteCur, alpha, false);
        }

        float textX = left + dp(62f);
        float available = left + w - dp(14f) - textX;
        if (available < dp(20f)) {
            return;
        }

        boolean hasBody = card.text != null && !card.text.isEmpty();
        float titleCenterY = centerY - (hasBody ? dp(10.4f) : 0f);
        float titleAvailable = Math.max(dp(20f), available - dp(26f));
        titlePaint.setColor(0xFFF7F8FC);
        titlePaint.setAlpha((int) (255f * alpha));
        CharSequence titleText = TextUtils.ellipsize(card.title, titlePaint, titleAvailable, TextUtils.TruncateAt.END);
        drawCentered(canvas, titleText, textX, titleCenterY, titlePaint);

        appPaint.setColor(0xFF9AA0B4);
        appPaint.setAlpha((int) (255f * alpha));
        drawCentered(canvas, "now", left + w - dp(14f), titleCenterY, appPaint);

        if (hasBody) {
            bodyTextPaint.setColor(0xFFC9CFDC);
            bodyTextPaint.setAlpha((int) (255f * alpha));
            CharSequence body = TextUtils.ellipsize(card.text, bodyTextPaint, available, TextUtils.TruncateAt.END);
            drawCentered(canvas, body, textX, centerY + dp(10.8f), bodyTextPaint);
        }
    }

    private void drawMusic(Canvas canvas, float left, float top, float w, float h, float alpha) {
        float centerY = top + h / 2f;
        float artSize = dp(26f);
        float artLeft = left + dp(9f);
        scratchRect.set(artLeft, centerY - artSize / 2f,
                artLeft + artSize, centerY + artSize / 2f);
        drawTile(canvas, scratchRect, musicArtRounded, paletteCur, alpha, true);

        artBorderPaint.setColor(paletteCur[0]);
        artBorderPaint.setAlpha((int) (255f * alpha * 0.72f));
        canvas.drawRoundRect(scratchRect, dp(8f), dp(8f), artBorderPaint);

        float xStart = artLeft + artSize + dp(8f);
        float xEnd = left + w - dp(11f);
        float region = xEnd - xStart;
        if (region < dp(24f)) {
            return;
        }

        float barWidth = region / (BARS + (BARS - 1) * 1.38f);
        barWidth = Math.min(barWidth, dp(4.2f));
        float gap = barWidth * 1.38f;
        float total = BARS * barWidth + (BARS - 1) * gap;
        if (total > region) {
            gap = (region - BARS * barWidth) / (BARS - 1);
            total = region;
        }
        float startX = xEnd - total;
        float maxBarHeight = Math.min(dp(24f), h - dp(14f));
        float minBarHeight = Math.max(dp(2.6f), barWidth);

        for (int i = 0; i < BARS; i++) {
            float level = clamp(barCur[i], MIN_LEVEL, 1f);
            float barHeight = minBarHeight + (maxBarHeight - minBarHeight) * level;
            float x = startX + i * (barWidth + gap);
            float barTop = centerY - barHeight / 2f;
            float barBottom = centerY + barHeight / 2f;
            float corner = barWidth / 2f;

            int color = ArtworkPalette.ramp(paletteCur,
                    (i / (float) (BARS - 1)) * 0.62f + colorPhase);
            barGlowPaint.setColor(color);
            barGlowPaint.setAlpha((int) (255f * alpha * (0.42f + 0.28f * level)));
            canvas.drawRoundRect(x, barTop, x + barWidth, barBottom, corner, corner, barGlowPaint);

            barPaint.setColor(color);
            barPaint.setAlpha((int) (255f * alpha));
            canvas.drawRoundRect(x, barTop, x + barWidth, barBottom, corner, corner, barPaint);
        }
    }

    private void drawCall(Canvas canvas, float left, float top, float w, float h, float alpha, float pulse) {
        float centerY = top + h / 2f;
        float iconCx = left + dp(22f);
        float circleRadius = dp(11.5f);

        iconCirclePaint.setColor(CALL_GREEN);
        iconCirclePaint.setAlpha((int) (255f * alpha * (0.16f + 0.05f * pulse)));
        canvas.drawCircle(iconCx, centerY, circleRadius, iconCirclePaint);

        if (callIcon != null) {
            float iconSize = dp(14f);
            int half = Math.max(1, Math.round(iconSize / 2f));
            int cx = Math.round(iconCx);
            int cy = Math.round(centerY);
            callIcon.setTint(CALL_GREEN_SOFT);
            callIcon.setAlpha((int) (255f * alpha));
            callIcon.setBounds(cx - half, cy - half, cx + half, cy + half);
            callIcon.draw(canvas);
        } else {
            glyphFillPaint.setColor(CALL_GREEN_SOFT);
            glyphFillPaint.setAlpha((int) (255f * alpha));
            canvas.drawCircle(iconCx, centerY, dp(4.5f), glyphFillPaint);
        }

        float barsTotal = CALL_BARS * dp(2.8f) + (CALL_BARS - 1) * dp(3.0f);
        float barsStart = left + w - dp(13f) - barsTotal;
        float textX = left + dp(40f);
        float available = barsStart - dp(7f) - textX;
        if (available < dp(24f)) {
            available = dp(24f);
        }

        callPaint.setColor(0xFFF4FFF8);
        callPaint.setAlpha((int) (255f * alpha));
        String label;
        if (callState == StatusMonitor.CALL_RINGING) {
            callPaint.setTextSize(scaledDensity * 12.2f);
            label = "Incoming call";
        } else {
            callPaint.setTextSize(scaledDensity * 14.0f);
            long elapsed = callStartMs > 0 ? SystemClock.elapsedRealtime() - callStartMs : 0L;
            label = formatDuration(elapsed);
        }
        CharSequence fitted = TextUtils.ellipsize(label, callPaint, available, TextUtils.TruncateAt.END);
        drawCentered(canvas, fitted, textX, centerY, callPaint);

        float maxBarHeight = Math.min(dp(18f), h - dp(16f));
        float minBarHeight = dp(2.8f);
        for (int i = 0; i < CALL_BARS; i++) {
            float level = clamp(callBarCur[i], 0.14f, 1f);
            float barHeight = minBarHeight + (maxBarHeight - minBarHeight) * level;
            float x = barsStart + i * (dp(2.8f) + dp(3.0f));
            float barTop = centerY - barHeight / 2f;
            float barBottom = centerY + barHeight / 2f;
            float corner = dp(1.4f);
            int color = ArtworkPalette.ramp(CALL_PALETTE,
                    (i / (float) (CALL_BARS - 1)) * 0.55f + colorPhase * 0.5f);
            barGlowPaint.setColor(color);
            barGlowPaint.setAlpha((int) (255f * alpha * (0.34f + 0.22f * level)));
            canvas.drawRoundRect(x, barTop, x + dp(2.8f), barBottom, corner, corner, barGlowPaint);
            barPaint.setColor(color);
            barPaint.setAlpha((int) (255f * alpha));
            canvas.drawRoundRect(x, barTop, x + dp(2.8f), barBottom, corner, corner, barPaint);
        }
    }

    private void drawNotice(Canvas canvas, float left, float top, float w, float h, float alpha) {
        float centerY = top + h / 2f;
        float iconCx = left + dp(29f);
        float ringRadius = dp(15f);
        float textX = left + dp(53f);
        float available = left + w - dp(14f) - textX;
        if (available < dp(20f)) {
            return;
        }

        float titleY = centerY - dp(10.5f);
        float valueY = centerY + dp(10.5f);
        String smallLabel;
        String bigLabel;

        if (noticeKind == NOTICE_CHARGING) {
            float level = noticeLevel >= 0 ? clamp(noticeLevel / 100f, 0f, 1f) : 0.62f;
            glyphStrokePaint.setStrokeWidth(dp(2.6f));
            glyphStrokePaint.setStrokeCap(Paint.Cap.ROUND);
            glyphStrokePaint.setColor(0x33FFFFFF);
            glyphStrokePaint.setAlpha((int) (255f * alpha * 0.20f));
            canvas.drawCircle(iconCx, centerY, ringRadius, glyphStrokePaint);

            glyphStrokePaint.setColor(CHARGE_GREEN);
            glyphStrokePaint.setAlpha((int) (255f * alpha));
            scratchRect.set(iconCx - ringRadius, centerY - ringRadius,
                    iconCx + ringRadius, centerY + ringRadius);
            canvas.drawArc(scratchRect, -90f, Math.max(8f, 360f * level), false, glyphStrokePaint);

            drawBolt(canvas, iconCx, centerY, dp(11f), 0xFFEAFFF1, alpha);

            String label = noticeLabel == null ? "" : noticeLabel.trim();
            int split = label.lastIndexOf(' ');
            if (split > 0) {
                smallLabel = label.substring(0, split);
                bigLabel = label.substring(split + 1);
            } else {
                smallLabel = "";
                bigLabel = label.isEmpty() ? "Charging" : label;
            }
        } else {
            iconCirclePaint.setColor(EARBUDS_BLUE);
            iconCirclePaint.setAlpha((int) (255f * alpha * 0.18f));
            canvas.drawCircle(iconCx, centerY, ringRadius, iconCirclePaint);
            glyphStrokePaint.setColor(0x40FFFFFF);
            glyphStrokePaint.setAlpha((int) (255f * alpha * 0.18f));
            glyphStrokePaint.setStrokeWidth(dp(1.2f));
            glyphStrokePaint.setStrokeCap(Paint.Cap.ROUND);
            canvas.drawCircle(iconCx, centerY, ringRadius, glyphStrokePaint);
            drawEarbuds(canvas, iconCx, centerY, dp(19f), alpha);

            String label = noticeLabel == null ? "" : noticeLabel.trim();
            int split = label.indexOf(' ');
            smallLabel = split > 0 ? label.substring(0, split) : "Audio";
            bigLabel = split > 0 ? label.substring(split + 1) : (label.isEmpty() ? "Connected" : label);
            if (!bigLabel.isEmpty()) {
                bigLabel = Character.toUpperCase(bigLabel.charAt(0)) + bigLabel.substring(1);
            }
        }

        if (smallLabel.isEmpty()) {
            noticePaint.setTextSize(scaledDensity * 16.0f);
            noticePaint.setColor(0xFFF4F7FF);
            noticePaint.setAlpha((int) (255f * alpha));
            CharSequence fitted = TextUtils.ellipsize(bigLabel, noticePaint, available, TextUtils.TruncateAt.END);
            drawCentered(canvas, fitted, textX, centerY, noticePaint);
            noticePaint.setTextSize(scaledDensity * 14.6f);
            return;
        }

        appPaint.setTextSize(scaledDensity * 11.4f);
        appPaint.setTextAlign(Paint.Align.LEFT);
        appPaint.setColor(0xFFA8B0C4);
        appPaint.setAlpha((int) (255f * alpha));
        CharSequence small = TextUtils.ellipsize(smallLabel, appPaint, available, TextUtils.TruncateAt.END);
        drawCentered(canvas, small, textX, titleY, appPaint);

        noticePaint.setTextSize(scaledDensity * 16.4f);
        noticePaint.setColor(0xFFF6F9FF);
        noticePaint.setAlpha((int) (255f * alpha));
        CharSequence big = TextUtils.ellipsize(bigLabel, noticePaint, available, TextUtils.TruncateAt.END);
        drawCentered(canvas, big, textX, valueY, noticePaint);

        appPaint.setTextAlign(Paint.Align.RIGHT);
        appPaint.setTextSize(scaledDensity * 10.4f);
        noticePaint.setTextSize(scaledDensity * 14.6f);
    }

    private void drawBolt(Canvas canvas, float cx, float cy, float size, int color, float alpha) {
        glyphPath.reset();
        float s = size / 2f;
        glyphPath.moveTo(cx + s * 0.24f, cy - s * 0.95f);
        glyphPath.lineTo(cx - s * 0.62f, cy + s * 0.12f);
        glyphPath.lineTo(cx - s * 0.08f, cy + s * 0.12f);
        glyphPath.lineTo(cx - s * 0.26f, cy + s * 0.95f);
        glyphPath.lineTo(cx + s * 0.64f, cy - s * 0.16f);
        glyphPath.lineTo(cx + s * 0.10f, cy - s * 0.16f);
        glyphPath.close();
        glyphFillPaint.setColor(color);
        glyphFillPaint.setAlpha((int) (255f * alpha));
        canvas.drawPath(glyphPath, glyphFillPaint);
    }

    private void drawChargingBattery(Canvas canvas, float cx, float cy, float size, float alpha) {
        float bw = size;
        float bh = size * 0.54f;
        float bx = cx - bw / 2f - dp(1f);
        float by = cy - bh / 2f;

        glyphStrokePaint.setColor(0xFFD8FFE5);
        glyphStrokePaint.setAlpha((int) (255f * alpha * 0.92f));
        glyphStrokePaint.setStrokeWidth(dp(1.5f));
        canvas.drawRoundRect(bx, by, bx + bw, by + bh, dp(3f), dp(3f), glyphStrokePaint);

        glyphFillPaint.setColor(0xFFD8FFE5);
        glyphFillPaint.setAlpha((int) (255f * alpha * 0.92f));
        canvas.drawRoundRect(bx + bw + dp(1.2f), cy - dp(2.6f),
                bx + bw + dp(3.4f), cy + dp(2.6f), dp(1.1f), dp(1.1f), glyphFillPaint);

        float level = noticeLevel >= 0 ? clamp(noticeLevel / 100f, 0.06f, 1f) : 0.62f;
        float inset = dp(2.2f);
        float fillW = Math.max(0f, (bw - 2f * inset) * level);
        glyphFillPaint.setColor(CHARGE_GREEN);
        glyphFillPaint.setAlpha((int) (255f * alpha));
        if (fillW > 0f) {
            canvas.drawRoundRect(bx + inset, by + inset, bx + inset + fillW, by + bh - inset,
                    dp(1.4f), dp(1.4f), glyphFillPaint);
        }

        glyphPath.reset();
        float boltCx = bx + bw / 2f + dp(0.5f);
        glyphPath.moveTo(boltCx + dp(1.4f), cy - dp(4.4f));
        glyphPath.lineTo(boltCx - dp(2.8f), cy + dp(0.4f));
        glyphPath.lineTo(boltCx - dp(0.4f), cy + dp(0.4f));
        glyphPath.lineTo(boltCx - dp(1.4f), cy + dp(4.4f));
        glyphPath.lineTo(boltCx + dp(2.8f), cy - dp(0.6f));
        glyphPath.lineTo(boltCx + dp(0.4f), cy - dp(0.6f));
        glyphPath.close();
        glyphFillPaint.setColor(0xFFFFE27A);
        glyphFillPaint.setAlpha((int) (255f * alpha));
        canvas.drawPath(glyphPath, glyphFillPaint);
    }

    private void drawEarbuds(Canvas canvas, float cx, float cy, float size, float alpha) {
        int color = 0xFFE3EBFF;
        float off = size * 0.24f;
        float budR = size * 0.21f;
        glyphStrokePaint.setColor(color);
        glyphStrokePaint.setAlpha((int) (255f * alpha));
        glyphStrokePaint.setStrokeWidth(size * 0.16f);
        glyphFillPaint.setColor(color);
        glyphFillPaint.setAlpha((int) (255f * alpha));
        for (int side = -1; side <= 1; side += 2) {
            float x = cx + side * off;
            float headX = x + side * budR * 0.35f;
            float headY = cy - size * 0.17f;
            canvas.drawLine(x, headY + size * 0.12f,
                    x - side * size * 0.025f, cy + size * 0.43f, glyphStrokePaint);
            canvas.drawCircle(headX, headY, budR, glyphFillPaint);
        }
    }

    /** Draws rounded art, or a neon placeholder tile when an app gives no artwork. */
    private void drawTile(Canvas canvas, RectF rect, Bitmap rounded, int[] palette, float alpha,
                          boolean musicTile) {
        if (rounded != null && !rounded.isRecycled()) {
            bitmapPaint.setAlpha((int) (255f * alpha));
            canvas.drawBitmap(rounded, null, rect, bitmapPaint);
            return;
        }
        float radius = musicTile ? rect.width() * 0.3f : rect.width() / 2f;
        placeholderPaint.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                palette[0], palette[2], Shader.TileMode.CLAMP));
        placeholderPaint.setAlpha((int) (255f * alpha));
        canvas.drawRoundRect(rect, radius, radius, placeholderPaint);
        placeholderPaint.setShader(null);
        if (musicTile) {
            notePaint.setColor(Color.WHITE);
            notePaint.setAlpha((int) (235f * alpha));
            float baseline = rect.centerY() - (notePaint.ascent() + notePaint.descent()) / 2f;
            canvas.drawText("♪", rect.centerX(), baseline, notePaint);
        } else {
            tileGlyphPaint.setColor(Color.WHITE);
            tileGlyphPaint.setAlpha((int) (220f * alpha));
            canvas.drawCircle(rect.centerX(), rect.centerY(), rect.width() * 0.13f, tileGlyphPaint);
        }
    }

    private void drawCentered(Canvas canvas, CharSequence text, float x, float centerY, TextPaint paint) {
        if (text == null || text.length() == 0) {
            return;
        }
        Paint.FontMetrics metrics = paint.getFontMetrics();
        float baseline = centerY - (metrics.ascent + metrics.descent) / 2f;
        canvas.drawText(text, 0, text.length(), x, baseline, paint);
    }

    private float averageBars() {
        float sum = 0f;
        for (int i = 0; i < BARS; i++) {
            sum += barCur[i];
        }
        return clamp(sum / BARS, 0f, 1f);
    }

    private static String formatDuration(long ms) {
        long total = Math.max(0L, ms / 1000L);
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.US, "%d:%02d", minutes, seconds);
    }

    private static int mixColor(int from, int to, float t) {
        float f = clamp(t, 0f, 1f);
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * f);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * f);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * f);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * f);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private float dp(float value) {
        return value * density;
    }

    private static float clamp(float value, float min, float max) {
        return value < min ? min : (value > max ? max : value);
    }

    // ---------------------------------------------------------------------------------------------
    // View lifecycle
    // ---------------------------------------------------------------------------------------------

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (visible) {
            startFrames();
            invalidate();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        stopFrames();
        super.onDetachedFromWindow();
    }
}
