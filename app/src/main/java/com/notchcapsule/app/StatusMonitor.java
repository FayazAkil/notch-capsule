package com.notchcapsule.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.HashSet;
import java.util.Set;

/**
 * Watches the small live signals the island shows: phone calls (through the
 * audio mode, no phone permission), headset connections (through the audio
 * outputs, no Bluetooth permission) and power (through the sticky battery
 * broadcast). All callbacks run on the main thread.
 */
final class StatusMonitor {

    static final int CALL_IDLE = 0;
    static final int CALL_RINGING = 1;
    static final int CALL_ACTIVE = 2;

    interface Listener {
        void onCallState(int state, long startedAtElapsedMs);

        void onEarbudsConnected(String label);

        void onCharging(boolean plugged, boolean full, int percent);
    }

    private static final long CALL_POLL_MS = 350L;

    private final Context app;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AudioManager audioManager;
    private final Set<Integer> knownHeadsets = new HashSet<>();
    private final BroadcastReceiver batteryReceiver;
    private final AudioDeviceCallback deviceCallback;

    private boolean started;
    private int callState = CALL_IDLE;
    private long callStartedAt = 0L;
    private long lastEarbudsNoticeAt = 0L;

    private final Runnable callPoll = new Runnable() {
        @Override
        public void run() {
            if (!started) {
                return;
            }
            pollCall();
            main.postDelayed(this, CALL_POLL_MS);
        }
    };

    StatusMonitor(Context context, Listener listener) {
        this.app = context.getApplicationContext();
        this.listener = listener;
        this.audioManager = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);

        batteryReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int percent = -1;
                if (level >= 0 && scale > 0) {
                    percent = Math.max(0, Math.min(100, Math.round(level * 100f / scale)));
                }
                boolean full = status == BatteryManager.BATTERY_STATUS_FULL;
                listener.onCharging(plugged != 0, full, percent);
            }
        };

        deviceCallback = new AudioDeviceCallback() {
            @Override
            public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                if (!started || addedDevices == null) {
                    return;
                }
                boolean fresh = false;
                boolean wireless = false;
                for (AudioDeviceInfo device : addedDevices) {
                    if (device == null || !isHeadsetType(device.getType())) {
                        continue;
                    }
                    if (knownHeadsets.add(device.getId())) {
                        fresh = true;
                        wireless |= isBluetoothType(device.getType());
                    }
                }
                if (!fresh) {
                    return;
                }
                long now = SystemClock.uptimeMillis();
                if (now - lastEarbudsNoticeAt < 1200L) {
                    return;
                }
                lastEarbudsNoticeAt = now;
                listener.onEarbudsConnected(wireless ? "Earbuds connected" : "Headphones connected");
            }

            @Override
            public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                if (removedDevices == null) {
                    return;
                }
                for (AudioDeviceInfo device : removedDevices) {
                    if (device != null) {
                        knownHeadsets.remove(device.getId());
                    }
                }
            }
        };
    }

    void start() {
        if (started) {
            return;
        }
        started = true;

        // Remember headsets that are already connected, so only a new
        // connection raises a notice.
        if (audioManager != null) {
            try {
                for (AudioDeviceInfo device : audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                    if (device != null && isHeadsetType(device.getType())) {
                        knownHeadsets.add(device.getId());
                    }
                }
                audioManager.registerAudioDeviceCallback(deviceCallback, main);
            } catch (Exception ignored) {
                // Headset notices are optional; keep the rest running.
            }
        }

        try {
            IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                app.registerReceiver(batteryReceiver, filter);
            }
        } catch (Exception ignored) {
            // Charging notices are optional.
        }

        pollCall();
        main.removeCallbacks(callPoll);
        main.postDelayed(callPoll, CALL_POLL_MS);
    }

    void stop() {
        if (!started) {
            return;
        }
        started = false;
        main.removeCallbacks(callPoll);
        if (audioManager != null) {
            try {
                audioManager.unregisterAudioDeviceCallback(deviceCallback);
            } catch (Exception ignored) {
                // Already unregistered.
            }
        }
        try {
            app.unregisterReceiver(batteryReceiver);
        } catch (Exception ignored) {
            // Already unregistered.
        }
    }

    private void pollCall() {
        if (audioManager == null) {
            return;
        }
        int mode;
        try {
            mode = audioManager.getMode();
        } catch (Exception ignored) {
            return;
        }
        int next;
        if (mode == AudioManager.MODE_IN_CALL
                || mode == AudioManager.MODE_IN_COMMUNICATION
                || mode == 4) {
            next = CALL_ACTIVE;
        } else if (mode == AudioManager.MODE_RINGTONE) {
            next = CALL_RINGING;
        } else {
            next = CALL_IDLE;
        }
        if (next == callState) {
            return;
        }
        if (next == CALL_ACTIVE) {
            callStartedAt = SystemClock.elapsedRealtime();
        } else {
            callStartedAt = 0L;
        }
        callState = next;
        listener.onCallState(callState, callStartedAt);
    }

    private static boolean isBluetoothType(int type) {
        if (type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                || type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO) {
            return true;
        }
        return Build.VERSION.SDK_INT >= 31 && type == AudioDeviceInfo.TYPE_BLE_HEADSET;
    }

    private static boolean isHeadsetType(int type) {
        if (isBluetoothType(type)) {
            return true;
        }
        return type == AudioDeviceInfo.TYPE_WIRED_HEADSET
                || type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                || type == AudioDeviceInfo.TYPE_USB_HEADSET;
    }
}
