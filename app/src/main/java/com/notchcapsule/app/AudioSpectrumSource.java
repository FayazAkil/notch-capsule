package com.notchcapsule.app;

import android.media.audiofx.Visualizer;
import android.os.SystemClock;

/**
 * Reads the system output mix's FFT (session 0) and turns it into a few bars.
 * It needs RECORD_AUDIO because Android classifies output-mix capture as a
 * recording operation, but this class never touches the microphone.
 */
final class AudioSpectrumSource {

    interface Listener {
        void onSpectrum(float[] bands, long timeMs);

        void onLost();
    }

    static final int BAND_COUNT = 10;

    private final Listener listener;
    private Visualizer visualizer;
    private volatile boolean released;
    private final int[][] bandRanges;

    AudioSpectrumSource(Listener listener) {
        this.listener = listener;
        this.bandRanges = new int[BAND_COUNT][2];
    }

    boolean start() {
        try {
            Visualizer candidate = new Visualizer(0);
            int[] sizeRange = Visualizer.getCaptureSizeRange();
            int captureSize = 256;
            if (captureSize < sizeRange[0] || captureSize > sizeRange[1]) {
                captureSize = sizeRange[0];
            }
            candidate.setCaptureSize(captureSize);
            int usable = captureSize / 2 - 1;
            for (int band = 0; band < BAND_COUNT; band++) {
                int start = 1 + Math.round((usable - 1) * (float) Math.pow(band / (float) BAND_COUNT, 1.7f));
                int end = 1 + Math.round((usable - 1) * (float) Math.pow((band + 1) / (float) BAND_COUNT, 1.7f));
                start = Math.max(1, Math.min(usable, start));
                end = Math.max(start + 1, Math.min(usable, end));
                bandRanges[band][0] = start;
                bandRanges[band][1] = end;
            }
            candidate.setDataCaptureListener(new Visualizer.OnDataCaptureListener() {
                @Override
                public void onWaveFormDataCapture(Visualizer visualizer, byte[] waveform, int samplingRate) {
                    // Not used; only the FFT drives the bars.
                }

                @Override
                public void onFftDataCapture(Visualizer visualizer, byte[] fft, int samplingRate) {
                    if (released || fft == null) {
                        return;
                    }
                    listener.onSpectrum(mapFft(fft), SystemClock.uptimeMillis());
                }
            }, Visualizer.getMaxCaptureRate(), false, true);
            candidate.setEnabled(true);
            visualizer = candidate;
            return true;
        } catch (Throwable error) {
            release();
            return false;
        }
    }

    private float[] mapFft(byte[] fft) {
        int half = fft.length / 2;
        float[] bands = new float[BAND_COUNT];
        for (int band = 0; band < BAND_COUNT; band++) {
            int start = Math.min(bandRanges[band][0], half - 1);
            int end = Math.min(bandRanges[band][1], half);
            float peak = 0f;
            for (int k = Math.max(1, start); k < end; k++) {
                int index = k * 2;
                if (index + 1 >= fft.length) {
                    break;
                }
                float real = fft[index];
                float imaginary = fft[index + 1];
                float magnitude = (float) Math.hypot(real, imaginary);
                if (magnitude > peak) {
                    peak = magnitude;
                }
            }
            float level = peak / 96f;
            if (level > 1f) {
                level = 1f;
            }
            bands[band] = Math.max(0.035f, (float) Math.pow(level, 0.8f));
        }
        return bands;
    }

    void release() {
        released = true;
        Visualizer current = visualizer;
        visualizer = null;
        if (current != null) {
            try {
                current.setEnabled(false);
            } catch (Throwable ignored) {
                // Already disabled or the native engine is gone.
            }
            try {
                current.release();
            } catch (Throwable ignored) {
                // Nothing else to clean up.
            }
        }
    }
}
