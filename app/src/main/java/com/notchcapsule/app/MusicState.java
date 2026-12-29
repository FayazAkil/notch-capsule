package com.notchcapsule.app;

import android.graphics.Bitmap;

/** A snapshot of the track that is playing (or paused). */
final class MusicState {

    final String trackId;
    final String title;
    final String artist;
    final Bitmap albumArt;
    final int[] palette;
    final boolean playing;
    final boolean demo;

    MusicState(String trackId, String title, String artist, Bitmap albumArt, int[] palette,
               boolean playing, boolean demo) {
        this.trackId = trackId == null ? "" : trackId;
        this.title = title == null ? "" : title;
        this.artist = artist == null ? "" : artist;
        this.albumArt = albumArt;
        this.palette = palette == null || palette.length < 3 ? ArtworkPalette.DEFAULT.clone() : palette;
        this.playing = playing;
        this.demo = demo;
    }

    String signature() {
        return trackId + "|" + playing + "|" + demo;
    }
}
