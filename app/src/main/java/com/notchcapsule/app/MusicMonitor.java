package com.notchcapsule.app;

import android.content.ComponentName;
import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaDescription;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Finds the active media session through the enabled notification listener,
 * reads the current track and loads its album art away from the UI thread.
 */
final class MusicMonitor {

    interface Callback {
        void onMusic(MusicState state);
    }

    private static final String[] INLINE_ART_KEYS = {
            MediaMetadata.METADATA_KEY_ALBUM_ART,
            MediaMetadata.METADATA_KEY_ART,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON
    };

    private static final String[] URI_ART_KEYS = {
            MediaMetadata.METADATA_KEY_ALBUM_ART_URI,
            MediaMetadata.METADATA_KEY_ART_URI,
            MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI
    };

    // Poll as a safety net: media callbacks can be missed in the background.
    private static final long POLL_MS = 2500L;

    private final Context context;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MediaSessionManager sessionManager;
    private final ComponentName listenerComponent;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final ArrayList<MediaController> controllers = new ArrayList<>();

    private boolean started;
    private long generation;
    private boolean nullPublished;
    private String lastPublishedSignature;
    private MusicState lastPublished;
    private String cachedTrackId;
    private Bitmap cachedArt;
    private int[] cachedPalette;
    private String lastImageError = "";
    private String notificationArtPackage;
    private Bitmap notificationArt;

    private final Runnable pollRunnable = new Runnable() {
        @Override
        public void run() {
            if (!started) {
                return;
            }
            refreshInternal(true);
            main.postDelayed(this, POLL_MS);
        }
    };

    private final MediaController.Callback controllerCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            publishBest(false);
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            publishBest(false);
        }

        @Override
        public void onSessionDestroyed() {
            refresh();
        }
    };

    private final MediaSessionManager.OnActiveSessionsChangedListener sessionsListener =
            new MediaSessionManager.OnActiveSessionsChangedListener() {
                @Override
                public void onActiveSessionsChanged(List<MediaController> list) {
                    setControllers(list, false);
                }
            };

    MusicMonitor(Context context, Callback callback) {
        this.context = context.getApplicationContext();
        this.callback = callback;
        this.sessionManager = (MediaSessionManager) this.context.getSystemService(Context.MEDIA_SESSION_SERVICE);
        this.listenerComponent = new ComponentName(this.context, CapsuleNotificationListener.class);
    }

    void start() {
        if (started) {
            return;
        }
        started = true;
        try {
            if (sessionManager != null) {
                sessionManager.addOnActiveSessionsChangedListener(sessionsListener, listenerComponent, main);
            }
        } catch (Exception ignored) {
            // getActiveSessions below reports the real state.
        }
        refresh();
        main.removeCallbacks(pollRunnable);
        main.postDelayed(pollRunnable, POLL_MS);
    }

    void stop() {
        if (!started) {
            return;
        }
        started = false;
        generation++;
        main.removeCallbacks(pollRunnable);
        try {
            if (sessionManager != null) {
                sessionManager.removeOnActiveSessionsChangedListener(sessionsListener);
            }
        } catch (Exception ignored) {
            // Nothing to unregister.
        }
        clearControllers();
        io.shutdownNow();
        clearCache();
        notificationArtPackage = null;
        notificationArt = null;
        lastPublished = null;
        lastPublishedSignature = null;
    }

    /** Called when the listener reconnects or a permission changes. */
    void refresh() {
        refreshInternal(false);
    }

    private void refreshInternal(boolean force) {
        if (!started) {
            return;
        }
        if (sessionManager == null) {
            setControllers(Collections.<MediaController>emptyList(), force);
            return;
        }
        try {
            List<MediaController> active = sessionManager.getActiveSessions(listenerComponent);
            setControllers(active, force);
        } catch (Exception ignored) {
            // Keep the known controllers when the query fails for a moment.
            publishBest(force);
        }
    }

    /** Uses a media notification's large icon when the session has no art of its own. */
    void offerNotificationArt(String packageName, Bitmap art) {
        if (!started || packageName == null || art == null || art.isRecycled()) {
            return;
        }
        try {
            Bitmap square = IconLoader.centerCropSquare(art, 256);
            if (square == null || square.isRecycled()) {
                return;
            }
            Bitmap previousNotificationArt = notificationArt;
            notificationArtPackage = packageName;
            notificationArt = square;
            if (lastPublished != null && packageName.equals(packageOf(lastPublished.trackId))) {
                // Refresh the capsule when it had no art, or when its art came
                // from an older notification of the same player (new track).
                boolean usedFallbackArt = lastPublished.albumArt == null
                        || lastPublished.albumArt == previousNotificationArt;
                if (usedFallbackArt && square != previousNotificationArt) {
                    int[] palette = ArtworkPalette.fromArtwork(square);
                    MusicState updated = new MusicState(lastPublished.trackId, lastPublished.title,
                            lastPublished.artist, square, palette, lastPublished.playing, false);
                    cachedTrackId = updated.trackId;
                    cachedArt = square;
                    cachedPalette = palette;
                    lastPublished = updated;
                    callback.onMusic(updated);
                }
            }
        } catch (Throwable ignored) {
            // Artwork is optional; keep the placeholder tile when this fails.
        }
    }

    private void clearControllers() {
        for (MediaController controller : controllers) {
            try {
                controller.unregisterCallback(controllerCallback);
            } catch (Exception ignored) {
                // Controller already released.
            }
        }
        controllers.clear();
    }

    private void setControllers(List<MediaController> list, boolean force) {
        if (!started) {
            return;
        }
        clearControllers();
        if (list != null) {
            controllers.addAll(list);
        }
        for (MediaController controller : controllers) {
            try {
                controller.registerCallback(controllerCallback, main);
            } catch (Exception ignored) {
                // A controller can disappear while the list is being read.
            }
        }
        publishBest(force);
    }

    private void publishBest(boolean force) {
        if (!started) {
            return;
        }
        MediaController playing = null;
        MediaController paused = null;
        for (MediaController controller : controllers) {
            PlaybackState state = controller.getPlaybackState();
            int playbackState = state == null ? PlaybackState.STATE_NONE : state.getState();
            boolean active = playbackState == PlaybackState.STATE_PLAYING
                    || playbackState == PlaybackState.STATE_BUFFERING;
            MediaMetadata metadata = controller.getMetadata();
            if (active) {
                playing = controller;
                break;
            }
            if (paused == null && metadata != null
                    && (playbackState == PlaybackState.STATE_PAUSED
                    || playbackState == PlaybackState.STATE_STOPPED
                    || playbackState == PlaybackState.STATE_NONE)) {
                paused = controller;
            }
        }

        MediaController best = playing != null ? playing : paused;
        if (best == null) {
            publishNull();
            return;
        }

        PlaybackState playbackState = best.getPlaybackState();
        int state = playbackState == null ? PlaybackState.STATE_NONE : playbackState.getState();
        boolean isPlaying = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING;
        MediaMetadata metadata = best.getMetadata();
        if (metadata == null) {
            if (!isPlaying) {
                publishNull();
            }
            return;
        }

        MediaDescription description = metadata.getDescription();
        String title = firstNonEmpty(
                metadata.getString(MediaMetadata.METADATA_KEY_TITLE),
                metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE),
                description == null || description.getTitle() == null ? null : description.getTitle().toString());
        String artist = firstNonEmpty(
                metadata.getString(MediaMetadata.METADATA_KEY_ARTIST),
                metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST),
                metadata.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE),
                description == null || description.getSubtitle() == null ? null : description.getSubtitle().toString());
        if (title.isEmpty()) {
            title = CapsuleNotification.appLabel(context, best.getPackageName());
        }
        if (title.isEmpty()) {
            publishNull();
            return;
        }

        String mediaId = metadata.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
        String uriString = firstUri(metadata);
        String trackId = best.getPackageName() + "|" + (mediaId == null ? "" : mediaId)
                + "|" + title + "|" + artist + "|" + uriString;
        String signature = trackId + "|" + isPlaying;
        if (lastPublished != null && signature.equals(lastPublishedSignature) && !(force && isPlaying)) {
            return;
        }

        generation++;
        final long requestGeneration = generation;

        if (trackId.equals(cachedTrackId) && cachedPalette != null) {
            publishReady(new MusicState(trackId, title, artist, cachedArt, cachedPalette, isPlaying, false),
                    signature, requestGeneration);
            return;
        }

        Bitmap inline = inlineArt(metadata);
        if (inline != null) {
            Bitmap art = IconLoader.centerCropSquare(inline, 256);
            int[] palette = ArtworkPalette.fromArtwork(art);
            cachedTrackId = trackId;
            cachedArt = art;
            cachedPalette = palette;
            publishReady(new MusicState(trackId, title, artist, art, palette, isPlaying, false),
                    signature, requestGeneration);
            return;
        }

        if (uriString.isEmpty()) {
            Bitmap fallback = fallbackArtFor(best.getPackageName());
            int[] palette = fallback == null ? ArtworkPalette.DEFAULT.clone() : ArtworkPalette.fromArtwork(fallback);
            cachedTrackId = trackId;
            cachedArt = fallback;
            cachedPalette = palette;
            publishReady(new MusicState(trackId, title, artist, fallback, palette, isPlaying, false),
                    signature, requestGeneration);
            return;
        }

        final String capturedTitle = title;
        final String capturedArtist = artist;
        final String capturedTrackId = trackId;
        final String capturedSignature = signature;
        final String capturedPackage = best.getPackageName();
        final boolean capturedPlaying = isPlaying;
        io.execute(new Runnable() {
            @Override
            public void run() {
                final Bitmap decoded = decodeArtUri(Uri.parse(uriString));
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        if (!started || requestGeneration != generation) {
                            return;
                        }
                        Bitmap art = decoded;
                        if (art == null) {
                            art = fallbackArtFor(capturedPackage);
                        }
                        int[] palette = ArtworkPalette.fromArtwork(art);
                        MusicState state = new MusicState(capturedTrackId, capturedTitle, capturedArtist,
                                art, palette, capturedPlaying, false);
                        cachedTrackId = capturedTrackId;
                        cachedArt = art;
                        cachedPalette = palette;
                        publishReady(state, capturedSignature, requestGeneration);
                    }
                });
            }
        });
    }

    private void publishReady(MusicState state, String signature, long requestGeneration) {
        if (!started || requestGeneration != generation) {
            return;
        }
        nullPublished = false;
        lastPublished = state;
        lastPublishedSignature = signature;
        callback.onMusic(state);
    }

    private void publishNull() {
        generation++;
        if (lastPublished == null && nullPublished) {
            return;
        }
        nullPublished = true;
        lastPublished = null;
        lastPublishedSignature = null;
        clearCache();
        callback.onMusic(null);
    }

    private void clearCache() {
        cachedTrackId = null;
        cachedArt = null;
        cachedPalette = null;
        lastImageError = "";
    }

    private Bitmap inlineArt(MediaMetadata metadata) {
        for (String key : INLINE_ART_KEYS) {
            try {
                Bitmap bitmap = metadata.getBitmap(key);
                if (bitmap != null && !bitmap.isRecycled() && bitmap.getWidth() > 0 && bitmap.getHeight() > 0) {
                    return bitmap;
                }
            } catch (Exception ignored) {
                // Some players put a non-bitmap value under these keys.
            }
        }
        try {
            MediaDescription description = metadata.getDescription();
            Bitmap icon = description == null ? null : description.getIconBitmap();
            if (icon != null && !icon.isRecycled() && icon.getWidth() > 0 && icon.getHeight() > 0) {
                return icon;
            }
        } catch (Exception ignored) {
            // Older players may not fill the description icon.
        }
        return null;
    }

    private String firstUri(MediaMetadata metadata) {
        for (String key : URI_ART_KEYS) {
            try {
                String value = metadata.getString(key);
                if (value != null && !value.trim().isEmpty()) {
                    return value.trim();
                }
            } catch (Exception ignored) {
                // Wrong value type under this key.
            }
        }
        try {
            MediaDescription description = metadata.getDescription();
            Uri iconUri = description == null ? null : description.getIconUri();
            if (iconUri != null && iconUri.toString().trim().length() > 0) {
                return iconUri.toString().trim();
            }
        } catch (Exception ignored) {
            // No description icon URI.
        }
        return "";
    }

    private Bitmap fallbackArtFor(String packageName) {
        if (packageName != null && packageName.equals(notificationArtPackage)
                && notificationArt != null && !notificationArt.isRecycled()) {
            return notificationArt;
        }
        return null;
    }

    private static String packageOf(String trackId) {
        if (trackId == null) {
            return "";
        }
        int bar = trackId.indexOf('|');
        return bar > 0 ? trackId.substring(0, bar) : trackId;
    }

    private Bitmap decodeArtUri(Uri uri) {
        try {
            String scheme = uri.getScheme();
            if (scheme == null) {
                return null;
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            if (!scheme.equals("content") && !scheme.equals("file") && !scheme.equals("android.resource")) {
                return null;
            }
            ContentResolver resolver = context.getContentResolver();
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            InputStream firstStream = resolver.openInputStream(uri);
            if (firstStream == null) {
                return null;
            }
            try {
                BitmapFactory.decodeStream(firstStream, null, bounds);
            } finally {
                firstStream.close();
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                return null;
            }
            int sample = 1;
            int longest = Math.max(bounds.outWidth, bounds.outHeight);
            while (longest / (sample * 2) >= 256) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            InputStream secondStream = resolver.openInputStream(uri);
            if (secondStream == null) {
                return null;
            }
            Bitmap decoded;
            try {
                decoded = BitmapFactory.decodeStream(secondStream, null, options);
            } finally {
                secondStream.close();
            }
            if (decoded == null) {
                return null;
            }
            return IconLoader.centerCropSquare(decoded, 256);
        } catch (Throwable error) {
            lastImageError = error.getClass().getSimpleName();
            return null;
        }
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.trim().isEmpty()) {
                return value.trim();
            }
        }
        return "";
    }
}
