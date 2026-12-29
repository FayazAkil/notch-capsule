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
 * Draws the notch pill, the expanding alert card and the neon music visualizer.
 * One tiny software layer is used so the neon glow can be blurred cheaply.
 */
final class CapsuleView extends View implements Choreographer.FrameCallback {

    interface VisibilityListener {
        void onVisibilityChanged(boolean visible);
    }

    private static final int MODE_HIDDEN = 0;
    private static final int MODE_NOTIFICATION = 1;
    private static final int MODE_MUSIC = 2;

    private static final int BARS = 10;
    private static final int MINI_BARS = 3;
    private static final long EXPAND_MS = 430L;
    private static final long COLLAPSE_MS = 560L;
    private static final long HIDE_MS = 380L;
    private static final float MIN_LEVEL = 0.03f;
    private static final float AUDIBLE_LEVEL = 0.06f;
    private static final long AUDIBLE_HOLD_MS = 4500L;

    private final float density;
    private final float scaledDensity;

    // Geometry, in pixels.
    private int screenW = 1;
    private int screenH = 1;
    private float centerX;
    private float compactW;
    private float compactH;
    private float compactTop;
    private float musicW;
    private float musicH;
    private float notifW;
    private float notifH;
    private float notifTop;
    private int cutoutW;
    private float curW;
    private float curH;
    private float curTop;
    private float curCx;

    // State.
    private boolean visible;
    private int targetMode = MODE_HIDDEN;
    private boolean collapsingToCompact;
    private float seedAlpha;
    private float notifAlpha;
    private float musicAlpha;
    private boolean compactShowsMusic;
    private CapsuleNotification card;
    private MusicState music;
    private boolean musicPlaying;
    private long musicStartMs;
    private float colorPhase;

    // Animated values.
    private ValueAnimator geoAnim;
    private ValueAnimator notifAlphaAnim;
    private ValueAnimator musicAlphaAnim;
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

    // Palette and bitmaps.
    private final int[] paletteCur = ArtworkPalette.DEFAULT.clone();
    private final int[] paletteTarget = ArtworkPalette.DEFAULT.clone();
    private Bitmap notifIconRounded;
    private Bitmap musicArtRounded;
    private Bitmap lastMusicArtSource;

    // Paints and shaders.
    private final Paint bodyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint artBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bitmapPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint placeholderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tileGlyphPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint appPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint titlePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint bodyTextPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint notePaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final RectF scratchRect = new RectF();
    private final Path clipPath = new Path();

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
        borderPaint.setStrokeWidth(dp(1.2f));
        glowPaint.setStyle(Paint.Style.FILL);
        glowPaint.setMaskFilter(new BlurMaskFilter(dp(11f), BlurMaskFilter.Blur.NORMAL));
        barGlowPaint.setStyle(Paint.Style.FILL);
        barGlowPaint.setMaskFilter(new BlurMaskFilter(dp(4.5f), BlurMaskFilter.Blur.NORMAL));
        barPaint.setStyle(Paint.Style.FILL);
        artBorderPaint.setStyle(Paint.Style.STROKE);
        artBorderPaint.setStrokeWidth(dp(1.0f));
        placeholderPaint.setStyle(Paint.Style.FILL);
        tileGlyphPaint.setStyle(Paint.Style.FILL);
        tileGlyphPaint.setColor(Color.WHITE);

        appPaint.setTextSize(scaledDensity * 9.0f);
        appPaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        titlePaint.setTextSize(scaledDensity * 13.5f);
        titlePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        bodyTextPaint.setTextSize(scaledDensity * 11.5f);
        bodyTextPaint.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        notePaint.setTextSize(scaledDensity * 17.0f);
        notePaint.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        notePaint.setTextAlign(Paint.Align.CENTER);

        resetValues();
    }

    // ---------------------------------------------------------------------------------------------
    // Public commands, always called on the main thread
    // ---------------------------------------------------------------------------------------------

    void setGeometry(int screenWidth, int screenHeight, int cutoutCenterX, int cutoutCenterY,
                     int cutoutHeight, int cutoutWidth, int belowTop) {
        this.screenW = Math.max(1, screenWidth);
        this.screenH = Math.max(1, screenHeight);
        this.centerX = cutoutCenterX;
        this.cutoutW = Math.max(1, cutoutWidth);

        compactH = Math.max(dp(36f), cutoutHeight + dp(10f));
        compactW = Math.max(Math.max(dp(96f), compactH * 2.65f), cutoutWidth + dp(64f));
        compactW = Math.min(compactW, screenW - dp(12f));
        compactTop = Math.max(0f, cutoutCenterY - compactH / 2f);

        musicW = Math.min(dp(238f), screenW - dp(24f));
        musicW = Math.max(compactW, musicW);
        musicH = Math.max(dp(56f), compactH);

        notifW = Math.max(compactW, Math.min(screenW - dp(24f), dp(344f)));
        notifH = dp(68f);
        notifTop = Math.max(belowTop, compactTop + compactH + dp(4f));

        if (!visible) {
            snapGeometryTo(compactW, compactH, compactTop);
        } else if (geoAnim != null) {
            Runnable endAction = collapsingToCompact ? collapseDone : null;
            if (collapsingToCompact) {
                startGeo(compactW, compactH, compactTop, 220L, collapseInterpolator, endAction);
            } else if (targetMode == MODE_NOTIFICATION) {
                startGeo(notifW, notifH, notifTop, 220L, expandInterpolator, null);
            } else if (targetMode == MODE_MUSIC) {
                startGeo(musicW, musicH, compactTop, 220L, expandInterpolator, null);
            }
        } else if (collapsingToCompact) {
            snapGeometryTo(compactW, compactH, compactTop);
        } else if (targetMode == MODE_NOTIFICATION) {
            snapGeometryTo(notifW, notifH, notifTop);
        } else if (targetMode == MODE_MUSIC) {
            snapGeometryTo(musicW, musicH, compactTop);
        } else {
            snapGeometryTo(compactW, compactH, compactTop);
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
        float zoneW = Math.max(dp(120f), Math.min(compactW + dp(24f), screenW - dp(8f)));
        float zoneH = dp(36f);
        int width = Math.max(1, Math.round(zoneW));
        int height = Math.max(1, Math.round(zoneH));
        int left = Math.round(centerX - zoneW / 2f);
        int top = Math.max(0, Math.round(compactTop + compactH - dp(6f)));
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
        cancelNotifAlpha();
        cancelMusicAlpha();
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
        final float endTrans = -dp(26f);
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
                    seedAlpha = 0f;
                    notifAlpha = 0f;
                    musicAlpha = 0f;
                    targetMode = MODE_HIDDEN;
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
        cancelDismissAnim();
        boolean wasHidden = !visible;
        boolean cameFromMusic = visible && !collapsingToCompact && targetMode == MODE_MUSIC
                && musicAlpha > 0.15f;

        cancelSeedAnim();
        boolean wasCompact = wasHidden || collapsingToCompact;
        prepareNotification(notification, wasHidden);

        targetMode = MODE_NOTIFICATION;
        collapsingToCompact = false;
        collapseDone = null;
        seedAlpha = 1f;

        if (wasHidden) {
            setVisible(true);
            snapGeometryTo(compactW, compactH, compactTop);
            startFrames();
        } else if (wasCompact) {
            snapGeometryTo(compactW, compactH, compactTop);
            startFrames();
        }

        startGeo(notifW, notifH, notifTop, EXPAND_MS, expandInterpolator, null);
        animateNotifAlpha(1f, 260L, 80L);
        animateMusicAlpha(0f, cameFromMusic ? 150L : 80L, 0L);
        invalidate();
    }

    void showMusic(MusicState state) {
        if (state == null) {
            return;
        }
        cancelDismissAnim();
        boolean firstShow = !visible || collapsingToCompact;
        cancelSeedAnim();
        prepareMusic(state, !visible);

        targetMode = MODE_MUSIC;
        collapsingToCompact = false;
        collapseDone = null;
        seedAlpha = 1f;

        if (!visible) {
            setVisible(true);
            snapGeometryTo(compactW, compactH, compactTop);
        }
        if (firstShow) {
            if (state.playing) {
                musicStartMs = SystemClock.uptimeMillis();
            }
            startGeo(musicW, musicH, compactTop, EXPAND_MS, expandInterpolator, null);
            animateMusicAlpha(1f, 260L, 80L);
            animateNotifAlpha(0f, 100L, 0L);
            startFrames();
        } else if (musicAlpha < 0.99f && notifAlpha < 0.05f && musicAlphaAnim == null) {
            animateMusicAlpha(1f, 180L, 0L);
        }
        invalidate();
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
        seedAlpha = 1f;
        collapsingToCompact = true;
        collapseDone = done;
        animateNotifAlpha(0f, 260L, 30L);
        animateMusicAlpha(0f, 300L, 30L);
        startGeo(compactW, compactH, compactTop, COLLAPSE_MS, collapseInterpolator, new Runnable() {
            @Override
            public void run() {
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
        cancelNotifAlpha();
        cancelMusicAlpha();
        snapGeometryTo(compactW, compactH, compactTop);
        notifAlpha = 0f;
        musicAlpha = 0f;
        seedAlpha = Math.max(seedAlpha, 0.001f);

        cancelSeedAnim();
        final float start = seedAlpha;
        final ValueAnimator animator = ValueAnimator.ofFloat(start, 0f);
        animator.setDuration(HIDE_MS);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                seedAlpha = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (seedAnim == animation) {
                    seedAnim = null;
                    seedAlpha = 0f;
                    setVisible(false);
                    targetMode = MODE_HIDDEN;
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
        cancelNotifAlpha();
        cancelMusicAlpha();
        cancelSeedAnim();
        cancelDismissAnim();
        collapseDone = null;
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
        collapsingToCompact = true;
        seedAlpha = 0f;
        notifAlpha = 0f;
        musicAlpha = 0f;
        compactShowsMusic = false;
        card = null;
        music = null;
        musicPlaying = false;
        musicStartMs = 0;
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
        curCx = centerX;
        borderValid = false;
        bodyKeyTop = Float.NaN;
    }

    // ---------------------------------------------------------------------------------------------
    // Payload preparation
    // ---------------------------------------------------------------------------------------------

    private void prepareNotification(CapsuleNotification notification, boolean snapPalette) {
        card = notification;
        compactShowsMusic = false;
        int iconSize = Math.max(1, Math.round(dp(32f)));
        notifIconRounded = buildRounded(notification.icon, iconSize, dp(10f));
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
        compactShowsMusic = true;
        if (state.albumArt != lastMusicArtSource || (state.albumArt == null && musicArtRounded != null)) {
            lastMusicArtSource = state.albumArt;
            int artSize = Math.max(1, Math.round(dp(30f)));
            musicArtRounded = buildRounded(state.albumArt, artSize, dp(10f));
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
            // The tile is opaque; the shared paint may still hold a fade alpha.
            bitmapPaint.setAlpha(255);
            canvas.drawBitmap(source, null, new RectF(0f, 0f, sizePx, sizePx), bitmapPaint);
            canvas.restore();
            return out;
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Animation helpers
    // ---------------------------------------------------------------------------------------------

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

    private void cancelNotifAlpha() {
        if (notifAlphaAnim != null) {
            ValueAnimator old = notifAlphaAnim;
            notifAlphaAnim = null;
            old.cancel();
        }
    }

    private void cancelMusicAlpha() {
        if (musicAlphaAnim != null) {
            ValueAnimator old = musicAlphaAnim;
            musicAlphaAnim = null;
            old.cancel();
        }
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
        if (geoAnim != null) {
            ValueAnimator old = geoAnim;
            geoAnim = null;
            old.cancel();
        }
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

    private void animateNotifAlpha(float target, long duration, long delay) {
        cancelNotifAlpha();
        if (Math.abs(target - notifAlpha) < 0.001f) {
            notifAlpha = target;
            invalidate();
            return;
        }
        final ValueAnimator animator = ValueAnimator.ofFloat(notifAlpha, target);
        animator.setDuration(duration);
        animator.setStartDelay(delay);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                notifAlpha = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (notifAlphaAnim == animation) {
                    notifAlphaAnim = null;
                    notifAlpha = target;
                    invalidate();
                }
            }
        });
        notifAlphaAnim = animator;
        animator.start();
    }

    private void animateMusicAlpha(float target, long duration, long delay) {
        cancelMusicAlpha();
        if (Math.abs(target - musicAlpha) < 0.001f) {
            musicAlpha = target;
            invalidate();
            return;
        }
        final ValueAnimator animator = ValueAnimator.ofFloat(musicAlpha, target);
        animator.setDuration(duration);
        animator.setStartDelay(delay);
        animator.setInterpolator(new DecelerateInterpolator());
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                musicAlpha = (Float) animation.getAnimatedValue();
                invalidate();
            }
        });
        animator.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (musicAlphaAnim == animation) {
                    musicAlphaAnim = null;
                    musicAlpha = target;
                    invalidate();
                }
            }
        });
        musicAlphaAnim = animator;
        animator.start();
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

        // Ease the palette toward the new artwork's colors.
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

        if (musicAlpha > 0.01f) {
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
            colorPhase += dt * 0.055f;
            if (colorPhase > 1000f) {
                colorPhase -= 1000f;
            }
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
        if (!visible || curW <= 0.5f || curH <= 0.5f) {
            return;
        }

        float w = curW;
        float h = curH;
        float left = curCx - w / 2f;
        float top = curTop;
        float right = left + w;
        float bottom = top + h;
        float radius = h / 2f;

        float maxAlpha = Math.max(notifAlpha, musicAlpha);
        float sizeFade = clamp((compactW * 1.58f - w) / Math.max(1f, compactW * 0.58f), 0f, 1f);
        float compactAlpha = seedAlpha * (1f - maxAlpha) * sizeFade;
        float musicWeight = Math.max(musicAlpha, compactShowsMusic ? compactAlpha * 0.7f : 0f);
        float average = averageBars();
        float pulse = 0.5f + 0.5f * (float) Math.sin(SystemClock.uptimeMillis() / 1000f * 2.6f);

        updateBodyPaint(top, h);

        // Soft neon aura behind the pill.
        int glowColor = ArtworkPalette.lerpColor(paletteCur[1], paletteCur[2], 0.35f);
        glowPaint.setColor(glowColor);
        float glowAlpha = 0.14f + 0.30f * musicWeight + 0.11f * musicWeight * average * (0.65f + 0.35f * pulse);
        glowPaint.setAlpha((int) (255f * clamp(glowAlpha, 0f, 0.9f)));
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, glowPaint);

        // Dark glass body.
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, bodyPaint);

        // Clip content to the pill.
        clipPath.reset();
        clipPath.addRoundRect(left, top, right, bottom, radius, radius, Path.Direction.CW);
        canvas.save();
        canvas.clipPath(clipPath);

        if (notifAlpha > 0.01f && card != null) {
            drawNotification(canvas, left, top, w, h, notifAlpha, sizeFade);
        }
        if (musicAlpha > 0.01f && music != null) {
            drawMusic(canvas, left, top, w, h, musicAlpha);
        }
        if (compactAlpha > 0.01f) {
            drawCompact(canvas, left, top, w, h, compactAlpha, pulse);
        }
        canvas.restore();

        // Neon rim.
        updateBorderPaint(left, top, w);
        float borderAlpha = 0.40f + 0.42f * musicWeight + 0.10f * musicWeight * pulse;
        borderPaint.setAlpha((int) (255f * clamp(borderAlpha, 0f, 1f)));
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, borderPaint);
    }

    private void updateBodyPaint(float top, float h) {
        if (bodyKeyTop != top || bodyKeyH != h) {
            bodyKeyTop = top;
            bodyKeyH = h;
            bodyPaint.setShader(new LinearGradient(0f, top, 0f, top + h,
                    new int[]{0xFF1B2134, 0xFF0D111E, 0xFF05060B},
                    new float[]{0f, 0.38f, 1f}, Shader.TileMode.CLAMP));
        }
    }

    private void updateBorderPaint(float left, float top, float w) {
        int c0 = paletteCur[0];
        int c1 = paletteCur[1];
        int c2 = paletteCur[2];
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

    private void drawNotification(Canvas canvas, float left, float top, float w, float h,
                                  float alpha, float sizeFade) {
        if (card == null) {
            return;
        }
        float centerY = top + h / 2f;
        float iconSize = dp(32f);
        scratchRect.set(left + dp(16f), centerY - iconSize / 2f,
                left + dp(16f) + iconSize, centerY + iconSize / 2f);
        drawTile(canvas, scratchRect, notifIconRounded, paletteCur, alpha, false);

        float textX = left + dp(60f);
        float available = w - dp(60f) - dp(16f);
        if (available < dp(24f) || textX > left + w) {
            return;
        }

        appPaint.setColor(paletteCur[0]);
        appPaint.setAlpha((int) (255f * alpha * 0.95f));
        String upperName = card.appName.toUpperCase(Locale.getDefault());
        CharSequence appText = TextUtils.ellipsize(upperName, appPaint, available, TextUtils.TruncateAt.END);
        drawCentered(canvas, appText, textX, centerY - dp(15f), appPaint);

        titlePaint.setColor(0xFFF5F7FF);
        titlePaint.setAlpha((int) (255f * alpha));
        CharSequence titleText = TextUtils.ellipsize(card.title, titlePaint, available, TextUtils.TruncateAt.END);
        drawCentered(canvas, titleText, textX, centerY, titlePaint);

        if (card.text != null && !card.text.isEmpty()) {
            bodyTextPaint.setColor(0xFFC7CEDF);
            bodyTextPaint.setAlpha((int) (255f * alpha));
            CharSequence body = TextUtils.ellipsize(card.text, bodyTextPaint, available, TextUtils.TruncateAt.END);
            drawCentered(canvas, body, textX, centerY + dp(15f), bodyTextPaint);
        }
    }

    private void drawMusic(Canvas canvas, float left, float top, float w, float h, float alpha) {
        float centerY = top + h / 2f;
        float artSize = dp(30f);
        scratchRect.set(left + dp(14f), centerY - artSize / 2f,
                left + dp(14f) + artSize, centerY + artSize / 2f);
        drawTile(canvas, scratchRect, musicArtRounded, paletteCur, alpha, true);

        artBorderPaint.setColor(paletteCur[0]);
        artBorderPaint.setAlpha((int) (255f * alpha * 0.72f));
        canvas.drawRoundRect(scratchRect, dp(10f), dp(10f), artBorderPaint);

        float xStart = Math.max(left + dp(136f), curCx + cutoutW / 2f + dp(10f));
        float xEnd = left + w - dp(14f);
        float region = xEnd - xStart;
        if (region < dp(26f)) {
            return;
        }

        float barWidth = region / (BARS + (BARS - 1) * 1.45f);
        barWidth = Math.min(barWidth, dp(4.0f));
        float gap = barWidth * 1.45f;
        float total = BARS * barWidth + (BARS - 1) * gap;
        if (total > region) {
            gap = (region - BARS * barWidth) / (BARS - 1);
            total = region;
        }
        float startX = xEnd - total;
        float maxBarHeight = Math.min(dp(30f), h - dp(22f));
        float minBarHeight = Math.max(dp(3.2f), barWidth);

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

    private void drawCompact(Canvas canvas, float left, float top, float w, float h,
                             float alpha, float pulse) {
        float centerY = top + h / 2f;
        float side = Math.max(dp(26f), (w - cutoutW) / 2f - dp(3f));
        float item = Math.min(dp(22f), Math.min(h - dp(12f), side - dp(2f)));
        item = Math.max(dp(12f), item);
        float itemLeft = left + (side - item) / 2f;

        scratchRect.set(itemLeft, centerY - item / 2f, itemLeft + item, centerY + item / 2f);
        drawTile(canvas, scratchRect, compactShowsMusic ? musicArtRounded : notifIconRounded,
                paletteCur, alpha, compactShowsMusic);

        float rightCenter = left + w - side / 2f;
        if (compactShowsMusic) {
            float miniHeight = Math.max(dp(9f), h - dp(16f));
            float miniBar = dp(2.2f);
            float miniGap = dp(3.0f);
            float total = MINI_BARS * miniBar + (MINI_BARS - 1) * miniGap;
            float startX = rightCenter - total / 2f;
            for (int i = 0; i < MINI_BARS; i++) {
                float level = clamp(barCur[Math.min(BARS - 1, 2 + i * 3)], MIN_LEVEL, 1f);
                float barHeight = dp(2.4f) + (miniHeight - dp(2.4f)) * level;
                float x = startX + i * (miniBar + miniGap);
                int color = ArtworkPalette.ramp(paletteCur, 0.12f + i * 0.16f + colorPhase);
                barPaint.setColor(color);
                barPaint.setAlpha((int) (255f * alpha));
                canvas.drawRoundRect(x, centerY - barHeight / 2f, x + miniBar,
                        centerY + barHeight / 2f, miniBar / 2f, miniBar / 2f, barPaint);
            }
        } else {
            int color = paletteCur[2];
            barGlowPaint.setColor(color);
            barGlowPaint.setAlpha((int) (170f * alpha * (0.6f + 0.4f * pulse)));
            canvas.drawCircle(rightCenter, centerY, dp(2.8f), barGlowPaint);
            barPaint.setColor(color);
            barPaint.setAlpha((int) (255f * alpha * (0.65f + 0.35f * pulse)));
            canvas.drawCircle(rightCenter, centerY, dp(2.8f), barPaint);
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
        float radius = rect.width() * 0.3f;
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
