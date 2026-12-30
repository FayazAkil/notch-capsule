package com.notchcapsule.app;

import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowMetrics;

import java.util.ArrayDeque;

/**
 * The process-wide brain of the capsule. It connects the notification listener,
 * the optional accessibility host, the music monitor and the one CapsuleView.
 * Every method runs on the main thread.
 */
final class CapsuleController {

    private static final int HOST_NONE = 0;
    private static final int HOST_ACCESSIBILITY = 1;
    private static final int HOST_OVERLAY = 2;

    private static final long NOTIFICATION_HOLD_MS = 4200L;
    private static final long NOTICE_HOLD_MS = 4800L;
    private static final long DEMO_CALL_MS = 30000L;
    private static final long PAUSED_HIDE_MS = 3200L;
    private static final long MUSIC_GAP_HIDE_MS = 6000L;
    private static final long DEMO_DURATION_MS = 12000L;
    private static final long HOST_RETRY_MS = 2500L;
    private static final int MAX_QUEUE = 6;

    private static volatile CapsuleController instance;

    private final Context app;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ArrayDeque<CapsuleNotification> queue = new ArrayDeque<>();

    private CapsuleAccessibilityService accessibility;
    private CapsuleNotificationListener listener;
    private CapsuleView view;
    private WindowManager hostWindowManager;
    private int hostType = HOST_NONE;
    private boolean viewAttached;
    private CapsuleSwipeView swipeView;
    private WindowManager.LayoutParams swipeParams;
    private boolean swipeAttached;
    private boolean swipeTouchActive;
    private boolean swipeDetachPending;
    private String dismissedMusicTrackId;

    private CapsuleNotification activeNotification;
    private boolean notificationActive;
    private boolean collapsing;
    private boolean musicActiveOnView;

    private StatusMonitor statusMonitor;
    private int realCallState = StatusMonitor.CALL_IDLE;
    private long realCallStartMs = 0L;
    private boolean callDismissed;
    private long demoCallStartMs = 0L;
    private boolean noticeShowing;
    private int pendingNoticeKind = 0;
    private String pendingNoticeLabel = "";
    private int pendingNoticeLevel = -1;
    private boolean chargingKnown;
    private boolean chargingPlugged;
    private boolean chargingFull;
    private int chargingPercent = -1;
    private boolean chargeNoticeSeen;

    private MusicState realMusic;
    private MusicState demoMusic;
    private MusicMonitor musicMonitor;
    private AudioSpectrumSource spectrum;
    private boolean spectrumFailed;

    private boolean interactive;
    private boolean keyguardLocked;
    private boolean appVisible;

    private final Runnable notificationTimeout = new Runnable() {
        @Override
        public void run() {
            finishNotification();
        }
    };

    private final Runnable pauseHide = new Runnable() {
        @Override
        public void run() {
            onPauseTimeout();
        }
    };

    private final Runnable demoEnd = new Runnable() {
        @Override
        public void run() {
            stopDemoMusic();
        }
    };

    private final Runnable noticeTimeout = new Runnable() {
        @Override
        public void run() {
            if (!noticeShowing) {
                return;
            }
            noticeShowing = false;
            pendingNoticeKind = 0;
            pendingNoticeLabel = "";
            pendingNoticeLevel = -1;
            if (viewAttached && canDisplayNow() && !notificationActive && !collapsing) {
                pump();
            }
            updateSpectrumState();
        }
    };

    private final Runnable demoCallTimeout = new Runnable() {
        @Override
        public void run() {
            if (demoCallStartMs == 0L) {
                return;
            }
            demoCallStartMs = 0L;
            callDismissed = false;
            if (viewAttached && canDisplayNow() && !notificationActive && !collapsing && !noticeShowing) {
                pump();
            }
            updateSpectrumState();
        }
    };

    // Retries a capsule window that failed to attach. The system can refuse the
    // first try right after a start or during a screen transition.
    private final Runnable hostRetry = new Runnable() {
        @Override
        public void run() {
            ensureHost();
        }
    };

    // Keeps the capsule for a moment when the media session list goes empty or
    // the listener reconnects, so a short gap does not make it blink out.
    private final Runnable musicLostHide = new Runnable() {
        @Override
        public void run() {
            if (notificationActive || collapsing || demoMusic != null) {
                return;
            }
            if (realMusic == null || !realMusic.playing) {
                if (musicActiveOnView) {
                    endMusicDisplay();
                }
            }
        }
    };

    private final BroadcastReceiver screenReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent == null ? null : intent.getAction();
            if (Intent.ACTION_SCREEN_OFF.equals(action)) {
                interactive = false;
                keyguardLocked = true;
                handleScreenOff();
            } else if (Intent.ACTION_SCREEN_ON.equals(action)) {
                interactive = true;
                keyguardLocked = isKeyguardLocked();
                if (!keyguardLocked) {
                    handleUnlocked();
                }
            } else if (Intent.ACTION_USER_PRESENT.equals(action)) {
                interactive = true;
                keyguardLocked = false;
                handleUnlocked();
            }
        }
    };

    static CapsuleController get(Context context) {
        CapsuleController local = instance;
        if (local == null) {
            synchronized (CapsuleController.class) {
                local = instance;
                if (local == null) {
                    local = new CapsuleController(context.getApplicationContext());
                    instance = local;
                }
            }
        }
        return local;
    }

    private CapsuleController(Context applicationContext) {
        app = applicationContext;
        PowerManager powerManager = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        interactive = powerManager == null || powerManager.isInteractive();
        keyguardLocked = isKeyguardLocked();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        if (Build.VERSION.SDK_INT >= 33) {
            app.registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            app.registerReceiver(screenReceiver, filter);
        }

        statusMonitor = new StatusMonitor(app, new StatusMonitor.Listener() {
            @Override
            public void onCallState(int state, long startedAtElapsedMs) {
                onCallChanged(state, startedAtElapsedMs);
            }

            @Override
            public void onEarbudsConnected(String label) {
                onEarbudsConnectedNotice(label);
            }

            @Override
            public void onCharging(boolean plugged, boolean full, int percent) {
                onBatteryState(plugged, full, percent);
            }
        });
        statusMonitor.start();
    }

    // ---------------------------------------------------------------------------------------------
    // Service attachment
    // ---------------------------------------------------------------------------------------------

    void onAccessibilityConnected(CapsuleAccessibilityService service) {
        accessibility = service;
        CapsuleForegroundService.ensureRunning(app);
        ensureHost();
    }

    void onAccessibilityDisconnected(CapsuleAccessibilityService service) {
        if (accessibility == service) {
            accessibility = null;
            ensureHost();
        }
    }

    void onListenerConnected(CapsuleNotificationListener service) {
        listener = service;
        CapsuleForegroundService.ensureRunning(app);
        ensureHost();
        if (musicMonitor == null) {
            musicMonitor = new MusicMonitor(app, new MusicMonitor.Callback() {
                @Override
                public void onMusic(MusicState state) {
                    onRealMusic(state);
                }
            });
            musicMonitor.start();
        } else {
            musicMonitor.refresh();
        }
    }

    void onListenerDisconnected(CapsuleNotificationListener service) {
        if (listener != service) {
            return;
        }
        listener = null;
        if (musicMonitor != null) {
            musicMonitor.stop();
            musicMonitor = null;
        }
        realMusic = null;
        demoMusic = null;
        dismissedMusicTrackId = null;
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        main.removeCallbacks(demoEnd);
        main.removeCallbacks(demoCallTimeout);
        clearNoticeState();
        demoCallStartMs = 0L;
        queue.clear();
        notificationActive = false;
        collapsing = false;
        activeNotification = null;
        if (viewAttached && musicActiveOnView && canDisplayNow()) {
            // Keep a playing music capsule briefly until the listener is back.
            stopSpectrum();
            main.postDelayed(musicLostHide, MUSIC_GAP_HIDE_MS);
        } else {
            resetDisplayState();
        }
        ensureHost();
        if (viewAttached && canDisplayNow() && effectiveCallState() != StatusMonitor.CALL_IDLE
                && !notificationActive && !collapsing && !noticeShowing) {
            showCallOnView(effectiveCallState(), effectiveCallStartMs());
        }
    }

    void onConfigurationChanged() {
        refreshGeometry();
    }

    /** Called by MainActivity when the user comes back from a settings screen. */
    void onPermissionsMaybeChanged() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    onPermissionsMaybeChanged();
                }
            });
            return;
        }
        spectrumFailed = false;
        if (listener != null && musicMonitor == null) {
            musicMonitor = new MusicMonitor(app, new MusicMonitor.Callback() {
                @Override
                public void onMusic(MusicState state) {
                    onRealMusic(state);
                }
            });
            musicMonitor.start();
        } else if (musicMonitor != null) {
            musicMonitor.refresh();
        }
        ensureHost();
        if (viewAttached && canDisplayNow() && !notificationActive && !collapsing && !noticeShowing) {
            if (effectiveCallState() != StatusMonitor.CALL_IDLE) {
                showCallOnView(effectiveCallState(), effectiveCallStartMs());
            } else if (pendingNoticeKind != 0) {
                showNoticeOnView();
            } else {
                MusicState effective = effectiveMusic();
                if (effective != null && effective.playing) {
                    main.removeCallbacks(pauseHide);
                    main.removeCallbacks(musicLostHide);
                    showMusicOnView(effective);
                } else if (musicActiveOnView && effective == null) {
                    musicActiveOnView = false;
                    view.hideCompact();
                }
            }
        }
        updateSpectrumState();
    }

    boolean isHostReady() {
        return viewAttached;
    }

    boolean isAccessibilityConnected() {
        return accessibility != null;
    }

    boolean isListenerConnected() {
        return listener != null;
    }

    /** Tries again to attach the capsule window right away. */
    void retryHost() {
        ensureHost();
    }

    /** MainActivity calls this while its screen is visible. */
    void setAppVisible(boolean visible) {
        appVisible = visible;
        if (visible) {
            ensureHost();
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Notification input and previews
    // ---------------------------------------------------------------------------------------------

    void onNotificationPosted(CapsuleNotificationListener service, StatusBarNotification sbn) {
        if (service != listener || !canDisplayNow()) {
            return;
        }
        if (!dndAllowsAlerts()) {
            return;
        }
        CapsuleNotification card = CapsuleNotification.fromSbn(app, sbn, iconSizePx());
        if (card != null) {
            enqueue(card);
        }
    }

    /** Album art fallback taken from a media notification's large icon. */
    void onMediaNotificationArt(String packageName, Bitmap art) {
        if (musicMonitor != null) {
            musicMonitor.offerNotificationArt(packageName, art);
        }
    }

    private boolean dndAllowsAlerts() {
        NotificationManager notificationManager =
                (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
        if (notificationManager == null) {
            return true;
        }
        try {
            int filter = notificationManager.getCurrentInterruptionFilter();
            // ALL is normal. UNKNOWN (0) can be reported on some builds; do not block alerts for it.
            return filter == NotificationManager.INTERRUPTION_FILTER_ALL
                    || filter == NotificationManager.INTERRUPTION_FILTER_UNKNOWN;
        } catch (Exception ignored) {
            return true;
        }
    }

    boolean previewAlert() {
        if (!canDisplayNow()) {
            return false;
        }
        Bitmap icon = IconLoader.loadAppIcon(app, app.getPackageName(), iconSizePx());
        int[] palette = icon == null ? ArtworkPalette.DEFAULT.clone() : ArtworkPalette.fromArtwork(icon);
        CapsuleNotification card = new CapsuleNotification(
                "Notch Capsule",
                "New alert",
                "The capsule opens for alerts, then closes by itself.",
                icon,
                palette);
        enqueue(card);
        return true;
    }

    boolean previewMusic() {
        if (!canDisplayNow()) {
            return false;
        }
        dismissedMusicTrackId = null;
        if (realMusic != null && realMusic.playing) {
            main.removeCallbacks(pauseHide);
            main.removeCallbacks(musicLostHide);
            if (!notificationActive && !collapsing && !noticeShowing
                    && effectiveCallState() == StatusMonitor.CALL_IDLE) {
                showMusicOnView(realMusic);
            }
            updateSpectrumState();
            return true;
        }
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        main.removeCallbacks(demoEnd);
        Bitmap art = DemoArtwork.create(256);
        int[] palette = ArtworkPalette.fromArtwork(art);
        demoMusic = new MusicState("demo|neon-nights", "Neon Nights", "Notch Capsule",
                art, palette, true, true);
        main.postDelayed(demoEnd, DEMO_DURATION_MS);
        if (!notificationActive && !collapsing && !noticeShowing
                && effectiveCallState() == StatusMonitor.CALL_IDLE) {
            showMusicOnView(demoMusic);
        }
        updateSpectrumState();
        return true;
    }

    boolean previewCall() {
        if (!canDisplayNow()) {
            return false;
        }
        if (realCallState == StatusMonitor.CALL_IDLE) {
            demoCallStartMs = SystemClock.elapsedRealtime();
            callDismissed = false;
            main.removeCallbacks(demoCallTimeout);
            main.postDelayed(demoCallTimeout, DEMO_CALL_MS);
        } else {
            callDismissed = false;
        }
        clearNoticeState();
        main.removeCallbacks(notificationTimeout);
        notificationActive = false;
        activeNotification = null;
        collapsing = false;
        showCallOnView(effectiveCallState(), effectiveCallStartMs());
        updateSpectrumState();
        return true;
    }

    boolean previewEarbuds() {
        if (!canDisplayNow()) {
            return false;
        }
        queueNotice(CapsuleView.NOTICE_EARBUDS, "Earbuds connected", -1);
        return true;
    }

    boolean previewCharging() {
        if (!canDisplayNow()) {
            return false;
        }
        int percent = chargingPercent >= 0 ? chargingPercent : 78;
        boolean full = chargingKnown && chargingFull && chargingPercent >= 0;
        queueNotice(CapsuleView.NOTICE_CHARGING, chargeLabel(full, percent), percent);
        return true;
    }

    private void enqueue(CapsuleNotification card) {
        while (queue.size() >= MAX_QUEUE) {
            queue.pollFirst();
        }
        queue.addLast(card);
        pump();
    }

    // ---------------------------------------------------------------------------------------------
    // Live status: calls, earbuds and charging
    // ---------------------------------------------------------------------------------------------

    private int effectiveCallState() {
        if (callDismissed) {
            return StatusMonitor.CALL_IDLE;
        }
        if (realCallState != StatusMonitor.CALL_IDLE) {
            return realCallState;
        }
        if (demoCallStartMs > 0L) {
            return StatusMonitor.CALL_ACTIVE;
        }
        return StatusMonitor.CALL_IDLE;
    }

    private long effectiveCallStartMs() {
        if (realCallState != StatusMonitor.CALL_IDLE) {
            return realCallStartMs;
        }
        return demoCallStartMs;
    }

    private void onCallChanged(int state, long startMs) {
        boolean wasIdle = realCallState == StatusMonitor.CALL_IDLE;
        realCallState = state;
        realCallStartMs = startMs;
        if (state == StatusMonitor.CALL_IDLE) {
            callDismissed = false;
            if (viewAttached && canDisplayNow() && !notificationActive && !collapsing && !noticeShowing) {
                pump();
            }
            updateSpectrumState();
            return;
        }
        if (wasIdle) {
            callDismissed = false;
        }
        // A real call replaces the demo call.
        if (demoCallStartMs > 0L) {
            main.removeCallbacks(demoCallTimeout);
            demoCallStartMs = 0L;
        }
        if (callDismissed) {
            updateSpectrumState();
            return;
        }
        if (!viewAttached || !canDisplayNow()) {
            updateSpectrumState();
            return;
        }
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        clearNoticeState();
        notificationActive = false;
        activeNotification = null;
        collapsing = false;
        showCallOnView(effectiveCallState(), effectiveCallStartMs());
        updateSpectrumState();
    }

    private void onEarbudsConnectedNotice(String label) {
        if (!viewAttached || !canDisplayNow()) {
            return;
        }
        queueNotice(CapsuleView.NOTICE_EARBUDS,
                label == null || label.isEmpty() ? "Earbuds connected" : label, -1);
    }

    private void onBatteryState(boolean plugged, boolean full, int percent) {
        boolean wasPlugged = chargingKnown && chargingPlugged;
        chargingKnown = true;
        chargingPlugged = plugged;
        chargingFull = full;
        chargingPercent = percent;
        if (plugged) {
            if (!wasPlugged) {
                if (viewAttached && canDisplayNow()
                        && effectiveCallState() == StatusMonitor.CALL_IDLE) {
                    chargeNoticeSeen = true;
                    queueNotice(CapsuleView.NOTICE_CHARGING, chargeLabel(full, percent), percent);
                }
            } else if (pendingNoticeKind == CapsuleView.NOTICE_CHARGING) {
                pendingNoticeLabel = chargeLabel(full, percent);
                pendingNoticeLevel = percent;
                if (noticeShowing && viewAttached) {
                    view.showNotice(pendingNoticeKind, pendingNoticeLabel, pendingNoticeLevel);
                }
            }
        } else {
            chargeNoticeSeen = false;
            if (pendingNoticeKind == CapsuleView.NOTICE_CHARGING) {
                boolean wasShowing = noticeShowing;
                clearNoticeState();
                if (wasShowing && viewAttached && canDisplayNow()
                        && !notificationActive && !collapsing) {
                    pump();
                }
            }
        }
    }

    private String chargeLabel(boolean full, int percent) {
        if (percent >= 0) {
            return (full ? "Charged " : "Charging ") + percent + "%";
        }
        return full ? "Charged" : "Charging";
    }

    /** Shows the charging pill once when the island first becomes visible while plugged in. */
    private void maybeAnnounceCharging() {
        if (!viewAttached || !canDisplayNow() || !chargingKnown || !chargingPlugged
                || chargeNoticeSeen || effectiveCallState() != StatusMonitor.CALL_IDLE) {
            return;
        }
        chargeNoticeSeen = true;
        queueNotice(CapsuleView.NOTICE_CHARGING,
                chargeLabel(chargingFull, chargingPercent), chargingPercent);
    }

    private void queueNotice(int kind, String label, int level) {
        if (!viewAttached || !canDisplayNow()) {
            return;
        }
        if (effectiveCallState() != StatusMonitor.CALL_IDLE) {
            return;
        }
        pendingNoticeKind = kind;
        pendingNoticeLabel = label == null ? "" : label;
        pendingNoticeLevel = level;
        if (noticeShowing) {
            main.removeCallbacks(noticeTimeout);
            view.showNotice(pendingNoticeKind, pendingNoticeLabel, pendingNoticeLevel);
            main.postDelayed(noticeTimeout, NOTICE_HOLD_MS);
            return;
        }
        if (!notificationActive && !collapsing) {
            pump();
        }
    }

    private void showNoticeOnView() {
        if (!viewAttached || pendingNoticeKind == 0) {
            return;
        }
        if (effectiveCallState() != StatusMonitor.CALL_IDLE) {
            return;
        }
        main.removeCallbacks(noticeTimeout);
        noticeShowing = true;
        view.showNotice(pendingNoticeKind, pendingNoticeLabel, pendingNoticeLevel);
        main.postDelayed(noticeTimeout, NOTICE_HOLD_MS);
        updateSpectrumState();
    }

    private void clearNoticeState() {
        main.removeCallbacks(noticeTimeout);
        noticeShowing = false;
        pendingNoticeKind = 0;
        pendingNoticeLabel = "";
        pendingNoticeLevel = -1;
    }

    private void showCallOnView(int state, long startMs) {
        if (viewAttached && view != null) {
            view.showCall(state, startMs);
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Display state machine
    // ---------------------------------------------------------------------------------------------

    private void pump() {
        if (!viewAttached || !canDisplayNow() || notificationActive || collapsing || noticeShowing) {
            return;
        }
        int call = effectiveCallState();
        if (call != StatusMonitor.CALL_IDLE) {
            main.removeCallbacks(pauseHide);
            main.removeCallbacks(musicLostHide);
            showCallOnView(call, effectiveCallStartMs());
            updateSpectrumState();
            return;
        }
        if (!queue.isEmpty()) {
            startNotification(queue.pollFirst());
            return;
        }
        if (pendingNoticeKind != 0) {
            showNoticeOnView();
            return;
        }
        MusicState effective = effectiveMusic();
        if (effective != null && effective.playing) {
            main.removeCallbacks(pauseHide);
            main.removeCallbacks(musicLostHide);
            showMusicOnView(effective);
            updateSpectrumState();
            return;
        }
        musicActiveOnView = false;
        updateSpectrumState();
        view.hideCompact();
    }

    private void startNotification(CapsuleNotification card) {
        if (!viewAttached) {
            return;
        }
        notificationActive = true;
        collapsing = false;
        activeNotification = card;
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        view.showNotification(card);
        main.postDelayed(notificationTimeout, NOTIFICATION_HOLD_MS);
        updateSpectrumState();
    }

    private void finishNotification() {
        main.removeCallbacks(notificationTimeout);
        if (!notificationActive) {
            return;
        }
        notificationActive = false;
        if (!viewAttached) {
            collapsing = false;
            return;
        }
        collapsing = true;
        view.collapseToCompact(new Runnable() {
            @Override
            public void run() {
                collapsing = false;
                pump();
            }
        });
    }

    private void endMusicDisplay() {
        if (!viewAttached) {
            musicActiveOnView = false;
            return;
        }
        if (notificationActive || collapsing || noticeShowing
                || effectiveCallState() != StatusMonitor.CALL_IDLE) {
            return;
        }
        musicActiveOnView = false;
        collapsing = true;
        view.collapseToCompact(new Runnable() {
            @Override
            public void run() {
                collapsing = false;
                pump();
            }
        });
    }

    private void showMusicOnView(MusicState state) {
        musicActiveOnView = true;
        if (viewAttached) {
            view.showMusic(state);
        }
    }

    private MusicState effectiveMusic() {
        if (demoMusic != null) {
            return demoMusic;
        }
        if (isRealMusicDismissed()) {
            return null;
        }
        return realMusic;
    }

    private boolean isRealMusicDismissed() {
        return realMusic != null && dismissedMusicTrackId != null
                && dismissedMusicTrackId.equals(realMusic.trackId);
    }

    private void onRealMusic(MusicState state) {
        realMusic = state;
        if (state != null && (!state.playing || dismissedMusicTrackId == null
                || !dismissedMusicTrackId.equals(state.trackId))) {
            dismissedMusicTrackId = null;
        }
        if (!canDisplayNow()) {
            updateSpectrumState();
            return;
        }

        if (realMusic != null && realMusic.playing) {
            if (demoMusic != null) {
                main.removeCallbacks(demoEnd);
                demoMusic = null;
            }
            main.removeCallbacks(pauseHide);
            main.removeCallbacks(musicLostHide);
            MusicState visibleMusic = effectiveMusic();
            if (!notificationActive && !collapsing && !noticeShowing
                    && effectiveCallState() == StatusMonitor.CALL_IDLE
                    && visibleMusic != null && visibleMusic.playing) {
                showMusicOnView(visibleMusic);
            }
            updateSpectrumState();
            return;
        }

        if (demoMusic != null) {
            updateSpectrumState();
            return;
        }

        main.removeCallbacks(pauseHide);
        if (notificationActive || collapsing || noticeShowing
                || effectiveCallState() != StatusMonitor.CALL_IDLE) {
            updateSpectrumState();
            return;
        }

        if (realMusic == null) {
            // The session list can go empty for a moment. Keep the capsule
            // during that gap and hide it only if nothing returns.
            if (musicActiveOnView) {
                main.removeCallbacks(musicLostHide);
                main.postDelayed(musicLostHide, MUSIC_GAP_HIDE_MS);
            }
        } else if (musicActiveOnView) {
            // Paused: let the bars settle, then close the capsule slowly.
            main.removeCallbacks(musicLostHide);
            showMusicOnView(realMusic);
            main.postDelayed(pauseHide, PAUSED_HIDE_MS);
        }
        updateSpectrumState();
    }

    private void onPauseTimeout() {
        if (notificationActive || collapsing || noticeShowing || demoMusic != null
                || effectiveCallState() != StatusMonitor.CALL_IDLE) {
            return;
        }
        if (realMusic != null && !realMusic.playing) {
            main.removeCallbacks(musicLostHide);
            endMusicDisplay();
        }
    }

    private void stopDemoMusic() {
        main.removeCallbacks(demoEnd);
        main.removeCallbacks(musicLostHide);
        if (demoMusic == null) {
            return;
        }
        demoMusic = null;
        if (!viewAttached) {
            return;
        }
        if (notificationActive || collapsing || noticeShowing
                || effectiveCallState() != StatusMonitor.CALL_IDLE) {
            updateSpectrumState();
            return;
        }
        MusicState visibleMusic = effectiveMusic();
        if (visibleMusic != null && visibleMusic.playing) {
            showMusicOnView(visibleMusic);
            updateSpectrumState();
            return;
        }
        endMusicDisplay();
        updateSpectrumState();
    }

    // ---------------------------------------------------------------------------------------------
    // Screen state
    // ---------------------------------------------------------------------------------------------

    private void handleScreenOff() {
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        main.removeCallbacks(demoEnd);
        main.removeCallbacks(demoCallTimeout);
        clearNoticeState();
        demoCallStartMs = 0L;
        callDismissed = false;
        queue.clear();
        notificationActive = false;
        collapsing = false;
        activeNotification = null;
        musicActiveOnView = false;
        demoMusic = null;
        dismissedMusicTrackId = null;
        stopSpectrum();
        detachSwipeStripNow();
        if (view != null) {
            view.reset();
        }
    }

    private void handleUnlocked() {
        if (!viewAttached || !canDisplayNow()) {
            return;
        }
        maybeAnnounceCharging();
        pump();
        updateSpectrumState();
    }

    // ---------------------------------------------------------------------------------------------
    // Host window management
    // ---------------------------------------------------------------------------------------------

    private void ensureHost() {
        WindowManager desiredManager = null;
        int desiredType = HOST_NONE;

        if (accessibility != null) {
            desiredManager = (WindowManager) accessibility.getSystemService(Context.WINDOW_SERVICE);
            desiredType = HOST_ACCESSIBILITY;
        } else if (listener != null && Settings.canDrawOverlays(app)) {
            desiredManager = (WindowManager) listener.getSystemService(Context.WINDOW_SERVICE);
            desiredType = HOST_OVERLAY;
        }

        if (desiredManager == null || desiredType == HOST_NONE) {
            main.removeCallbacks(hostRetry);
            if (viewAttached) {
                detachHostInternal();
            }
            return;
        }

        if (viewAttached && hostWindowManager == desiredManager && hostType == desiredType) {
            main.removeCallbacks(hostRetry);
            refreshGeometry();
            return;
        }

        if (viewAttached) {
            detachHostInternal();
        }
        attachHost(desiredManager, desiredType);
        main.removeCallbacks(hostRetry);
        if (!viewAttached) {
            main.postDelayed(hostRetry, HOST_RETRY_MS);
        }
    }

    private void attachHost(WindowManager windowManager, int type) {
        if (view == null) {
            view = new CapsuleView(app);
            view.setVisibilityListener(new CapsuleView.VisibilityListener() {
                @Override
                public void onVisibilityChanged(boolean visible) {
                    if (visible) {
                        attachSwipeStrip();
                    } else {
                        detachSwipeStrip();
                    }
                }
            });
        }
        WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.width = WindowManager.LayoutParams.MATCH_PARENT;
        params.height = Math.max(1, Math.round(dp(176f)));
        params.type = type == HOST_ACCESSIBILITY
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        params.format = PixelFormat.TRANSLUCENT;
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = 0;
        params.y = 0;
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
        }
        params.setTitle("Notch Capsule");

        try {
            windowManager.addView(view, params);
            viewAttached = true;
            hostWindowManager = windowManager;
            hostType = type;
            refreshGeometry();
            maybeAnnounceCharging();
            pump();
            updateSpectrumState();
        } catch (Exception error) {
            viewAttached = false;
            hostWindowManager = null;
            hostType = HOST_NONE;
        }
    }

    private void detachHostInternal() {
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        main.removeCallbacks(demoEnd);
        main.removeCallbacks(demoCallTimeout);
        clearNoticeState();
        demoCallStartMs = 0L;
        callDismissed = false;
        queue.clear();
        notificationActive = false;
        collapsing = false;
        activeNotification = null;
        musicActiveOnView = false;
        demoMusic = null;
        dismissedMusicTrackId = null;
        stopSpectrum();
        detachSwipeStripNow();
        if (viewAttached && hostWindowManager != null && view != null) {
            try {
                hostWindowManager.removeViewImmediate(view);
            } catch (Exception ignored) {
                // The window may already be gone with its service.
            }
        }
        viewAttached = false;
        hostWindowManager = null;
        hostType = HOST_NONE;
        if (view != null) {
            view.reset();
        }
    }

    private void resetDisplayState() {
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        main.removeCallbacks(demoEnd);
        main.removeCallbacks(demoCallTimeout);
        clearNoticeState();
        demoCallStartMs = 0L;
        callDismissed = false;
        queue.clear();
        notificationActive = false;
        collapsing = false;
        activeNotification = null;
        musicActiveOnView = false;
        demoMusic = null;
        dismissedMusicTrackId = null;
        stopSpectrum();
        detachSwipeStripNow();
        if (view != null) {
            view.reset();
        }
    }

    private void refreshGeometry() {
        if (!viewAttached || view == null || hostWindowManager == null) {
            return;
        }
        int width = Math.max(1, app.getResources().getDisplayMetrics().widthPixels);
        int height = Math.max(1, app.getResources().getDisplayMetrics().heightPixels);
        DisplayCutout cutout = null;
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                WindowMetrics metrics = hostWindowManager.getMaximumWindowMetrics();
                Rect bounds = metrics.getBounds();
                if (bounds.width() > 0 && bounds.height() > 0) {
                    width = bounds.width();
                    height = bounds.height();
                }
                WindowInsets insets = metrics.getWindowInsets();
                cutout = insets.getDisplayCutout();
            } catch (Exception ignored) {
                // Use the display metrics fallback.
            }
        }

        int statusBar = statusBarHeightPx();
        int centerX = width / 2;
        int centerY = Math.max(Math.round(dp(22f)),
                statusBar > 0 ? Math.round(statusBar * 0.52f) : Math.round(dp(22f)));
        int cutoutH = Math.max(1, Math.round(dp(10f)));
        int cutoutW = Math.max(1, Math.round(dp(10f)));

        if (cutout != null) {
            Rect top = cutout.getBoundingRectTop();
            if (top != null && top.width() > 0 && top.height() > 0) {
                centerX = top.centerX();
                centerY = top.centerY();
                cutoutW = top.width();
                cutoutH = top.height();
            } else {
                int safeTop = cutout.getSafeInsetTop();
                if (safeTop > 0) {
                    centerY = Math.max(Math.round(dp(16f)), safeTop / 2);
                    cutoutH = Math.max(cutoutH, Math.round(safeTop * 0.42f));
                    cutoutW = cutoutH;
                }
            }
        }

        int belowTop = Math.max(Math.round(centerY + cutoutH / 2f),
                Math.max(statusBar, Math.round(dp(32f)))) + Math.round(dp(4f));

        view.setGeometry(width, height, centerX, centerY, cutoutH, cutoutW, belowTop,
                hostType == HOST_OVERLAY);
        updateSwipeStrip();
    }

    // ---------------------------------------------------------------------------------------------
    // Swipe up to dismiss
    // ---------------------------------------------------------------------------------------------

    private void dismissCapsuleByGesture() {
        if (!viewAttached || view == null || !view.isVisible() || collapsing) {
            return;
        }
        main.removeCallbacks(notificationTimeout);
        main.removeCallbacks(pauseHide);
        main.removeCallbacks(musicLostHide);
        main.removeCallbacks(demoEnd);
        if (effectiveCallState() != StatusMonitor.CALL_IDLE) {
            callDismissed = true;
        }
        clearNoticeState();
        queue.clear();
        notificationActive = false;
        activeNotification = null;
        demoMusic = null;
        if (realMusic != null && realMusic.playing) {
            // Hide music for the rest of this continuous play session. A new
            // track, a pause followed by play, or Test music brings it back.
            dismissedMusicTrackId = realMusic.trackId;
        }
        musicActiveOnView = false;
        collapsing = true;
        stopSpectrum();
        // Keep the touch window until the finger lifts, so the rest of the
        // swipe cannot leak through and scroll the app underneath.
        view.dismissNow(new Runnable() {
            @Override
            public void run() {
                collapsing = false;
                pump();
            }
        });
    }

    private void attachSwipeStrip() {
        if (!viewAttached || view == null || hostWindowManager == null || hostType == HOST_NONE) {
            return;
        }
        if (swipeAttached) {
            swipeDetachPending = false;
            updateSwipeStrip();
            return;
        }
        if (swipeView == null) {
            swipeView = new CapsuleSwipeView(app, new CapsuleSwipeView.Listener() {
                @Override
                public void onTouchStart() {
                    swipeTouchActive = true;
                    swipeDetachPending = false;
                }

                @Override
                public void onSwipeUp() {
                    dismissCapsuleByGesture();
                }

                @Override
                public void onTouchEnd() {
                    swipeTouchActive = false;
                    if (swipeDetachPending) {
                        detachSwipeStripNow();
                    }
                }
            });
        }
        swipeDetachPending = false;
        Rect zone = view.getSwipeZone();
        WindowManager.LayoutParams params = buildSwipeParams(zone);
        try {
            hostWindowManager.addView(swipeView, params);
            swipeAttached = true;
            swipeParams = params;
        } catch (Exception error) {
            swipeAttached = false;
            swipeParams = null;
        }
    }

    private void updateSwipeStrip() {
        if (!swipeAttached || swipeView == null || swipeParams == null
                || hostWindowManager == null || view == null) {
            return;
        }
        Rect zone = view.getSwipeZone();
        swipeParams.width = Math.max(1, zone.width());
        swipeParams.height = Math.max(1, zone.height());
        swipeParams.x = zone.left;
        swipeParams.y = zone.top;
        try {
            hostWindowManager.updateViewLayout(swipeView, swipeParams);
        } catch (Exception ignored) {
            // The window may already be gone with its host.
        }
    }

    private WindowManager.LayoutParams buildSwipeParams(Rect zone) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams();
        params.width = Math.max(1, zone.width());
        params.height = Math.max(1, zone.height());
        params.type = hostType == HOST_ACCESSIBILITY
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
                : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED;
        params.format = PixelFormat.TRANSLUCENT;
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = zone.left;
        params.y = zone.top;
        // Keeps the invisible strip inside Android 12+ touch pass-through limits
        // when the app uses the application-overlay fallback.
        params.alpha = 0.8f;
        if (Build.VERSION.SDK_INT >= 28) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        }
        if (Build.VERSION.SDK_INT >= 30) {
            params.setFitInsetsTypes(0);
        }
        params.setTitle("Notch Capsule swipe");
        return params;
    }

    private void detachSwipeStrip() {
        if (swipeTouchActive) {
            swipeDetachPending = true;
            return;
        }
        detachSwipeStripNow();
    }

    private void detachSwipeStripNow() {
        if (swipeAttached && swipeView != null && hostWindowManager != null) {
            try {
                hostWindowManager.removeViewImmediate(swipeView);
            } catch (Exception ignored) {
                // The window may already be gone with its service.
            }
        }
        swipeAttached = false;
        swipeParams = null;
        swipeTouchActive = false;
        swipeDetachPending = false;
    }

    private int statusBarHeightPx() {
        try {
            int id = app.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (id > 0) {
                int value = app.getResources().getDimensionPixelSize(id);
                if (value > 0) {
                    return value;
                }
            }
        } catch (Exception ignored) {
            // Fall through to the expected size.
        }
        return Math.round(dp(32f));
    }

    // ---------------------------------------------------------------------------------------------
    // Audio spectrum
    // ---------------------------------------------------------------------------------------------

    private void updateSpectrumState() {
        boolean want = viewAttached && canDisplayNow() && demoMusic == null
                && realMusic != null && realMusic.playing && hasRecordAudio()
                && !isRealMusicDismissed();
        if (want && spectrum == null && !spectrumFailed) {
            AudioSpectrumSource source = new AudioSpectrumSource(new AudioSpectrumSource.Listener() {
                @Override
                public void onSpectrum(final float[] bands, final long timeMs) {
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            if (spectrum != null && viewAttached && view != null) {
                                view.setSpectrum(bands, timeMs);
                            }
                        }
                    });
                }

                @Override
                public void onLost() {
                    // The synthetic bars take over when data stops arriving.
                }
            });
            if (source.start()) {
                spectrum = source;
            } else {
                source.release();
                spectrumFailed = true;
            }
        } else if (!want) {
            stopSpectrum();
        }
    }

    private void stopSpectrum() {
        if (spectrum != null) {
            spectrum.release();
            spectrum = null;
        }
    }

    private boolean hasRecordAudio() {
        return app.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
    }

    // ---------------------------------------------------------------------------------------------
    // Small helpers
    // ---------------------------------------------------------------------------------------------

    private boolean canDisplayNow() {
        if (!viewAttached) {
            return false;
        }
        // Read the live screen state so a missed lock/unlock broadcast cannot
        // leave the capsule hidden while music is still playing.
        PowerManager powerManager = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
        if (powerManager != null) {
            interactive = powerManager.isInteractive();
        }
        keyguardLocked = isKeyguardLocked();
        // Our own setup screen cannot be visible on the lock screen. Trust it
        // when the system reports a stale lock state.
        return interactive && (!keyguardLocked || appVisible);
    }

    private boolean isKeyguardLocked() {
        KeyguardManager keyguardManager =
                (KeyguardManager) app.getSystemService(Context.KEYGUARD_SERVICE);
        return keyguardManager != null && keyguardManager.isKeyguardLocked();
    }

    private int iconSizePx() {
        return Math.max(1, Math.round(dp(40f)));
    }

    private float dp(float value) {
        return value * app.getResources().getDisplayMetrics().density;
    }
}
