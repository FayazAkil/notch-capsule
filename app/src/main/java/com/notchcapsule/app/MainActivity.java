package com.notchcapsule.app;

import android.Manifest;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.app.KeyguardManager;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityManager;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** One-screen setup and live preview for Notch Capsule. */
public class MainActivity extends Activity {

    private static final int REQUEST_AUDIO = 41;

    private CapsuleController controller;
    private TextView btnNotifications;
    private TextView btnAccessibility;
    private TextView btnOverlay;
    private TextView btnAudio;
    private TextView btnTestAlert;
    private TextView btnTestMusic;
    private TextView btnTestCall;
    private TextView btnTestEarbuds;
    private TextView btnTestCharge;
    private TextView statusText;
    private View statusDot;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable uiRefresh = new Runnable() {
        @Override
        public void run() {
            refreshUi();
            ui.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        controller = CapsuleController.get(this);

        btnNotifications = findViewById(R.id.btnNotifications);
        btnAccessibility = findViewById(R.id.btnAccessibility);
        btnOverlay = findViewById(R.id.btnOverlay);
        btnAudio = findViewById(R.id.btnAudio);
        btnTestAlert = findViewById(R.id.btnTestAlert);
        btnTestMusic = findViewById(R.id.btnTestMusic);
        btnTestCall = findViewById(R.id.btnTestCall);
        btnTestEarbuds = findViewById(R.id.btnTestEarbuds);
        btnTestCharge = findViewById(R.id.btnTestCharge);
        statusText = findViewById(R.id.statusText);
        statusDot = findViewById(R.id.statusDot);

        setupWindowInsets();

        btnNotifications.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startSettings(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            }
        });
        btnAccessibility.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startAccessibilitySettings();
            }
        });
        btnOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startSettings(intent);
            }
        });
        btnAudio.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQUEST_AUDIO);
                }
            }
        });
        btnTestAlert.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!controller.previewAlert()) {
                    controller.retryHost();
                    if (!controller.previewAlert()) {
                        showTestNotReady();
                    }
                }
            }
        });
        btnTestMusic.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!controller.previewMusic()) {
                    controller.retryHost();
                    if (!controller.previewMusic()) {
                        showTestNotReady();
                    }
                }
            }
        });
        btnTestCall.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!controller.previewCall()) {
                    controller.retryHost();
                    if (!controller.previewCall()) {
                        showTestNotReady();
                    }
                }
            }
        });
        btnTestEarbuds.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!controller.previewEarbuds()) {
                    controller.retryHost();
                    if (!controller.previewEarbuds()) {
                        showTestNotReady();
                    }
                }
            }
        });
        btnTestCharge.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (!controller.previewCharging()) {
                    controller.retryHost();
                    if (!controller.previewCharging()) {
                        showTestNotReady();
                    }
                }
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        controller.setAppVisible(true);
        CapsuleForegroundService.ensureRunning(this);
        refreshUi();
        controller.onPermissionsMaybeChanged();
        ui.removeCallbacks(uiRefresh);
        ui.post(uiRefresh);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(uiRefresh);
        controller.setAppVisible(false);
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            refreshUi();
            controller.onPermissionsMaybeChanged();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_AUDIO) {
            refreshUi();
            controller.onPermissionsMaybeChanged();
        }
    }

    private void setupWindowInsets() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            final ScrollView root = findViewById(R.id.root);
            root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
                @Override
                public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                    Insets bars = insets.getInsets(
                            WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                    return insets;
                }
            });
        } else {
            getWindow().setStatusBarColor(Color.parseColor("#070913"));
            getWindow().setNavigationBarColor(Color.parseColor("#04050A"));
        }
        if (Build.VERSION.SDK_INT >= 29) {
            getWindow().setStatusBarContrastEnforced(false);
            getWindow().setNavigationBarContrastEnforced(false);
        }
    }

    private void refreshUi() {
        boolean notifications = isNotificationAccessEnabled();
        boolean listenerConnected = controller.isListenerConnected();
        boolean aboveBarSetting = isAccessibilityEnabled();
        boolean aboveBarConnected = controller.isAccessibilityConnected();
        boolean overlay = Settings.canDrawOverlays(this);
        boolean audio = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;

        if (notifications && listenerConnected) {
            setAction(btnNotifications, true, false, "On", "Allow");
        } else if (notifications) {
            setAction(btnNotifications, false, true, "On", "Fix");
        } else {
            setAction(btnNotifications, false, false, "On", "Allow");
        }

        if (aboveBarConnected) {
            setAction(btnAccessibility, true, false, "On", "Enable");
        } else if (aboveBarSetting) {
            setAction(btnAccessibility, false, true, "On", "Fix");
        } else {
            setAction(btnAccessibility, false, false, "On", "Enable");
        }

        setAction(btnOverlay, overlay, false, "On", "Allow");
        setAction(btnAudio, audio, false, "On", "Allow");

        boolean hostReady = aboveBarConnected || overlay;
        btnTestAlert.setAlpha(hostReady ? 1f : 0.5f);
        btnTestMusic.setAlpha(hostReady ? 1f : 0.5f);
        btnTestCall.setAlpha(hostReady ? 1f : 0.5f);
        btnTestEarbuds.setAlpha(hostReady ? 1f : 0.5f);
        btnTestCharge.setAlpha(hostReady ? 1f : 0.5f);

        int dotColor;
        if (!notifications) {
            statusText.setText("Step 1: allow Notifications");
            dotColor = Color.parseColor("#FFC66D");
        } else if (!listenerConnected) {
            statusText.setText("Notifications are on but not connected. Tap Fix.");
            dotColor = Color.parseColor("#FFC66D");
        } else if (aboveBarConnected) {
            statusText.setText("Ready · shows above the status bar");
            dotColor = Color.parseColor("#6EF7B0");
        } else if (overlay) {
            statusText.setText("Ready · fallback mode, under the status bar");
            dotColor = Color.parseColor("#65F3FF");
        } else if (aboveBarSetting) {
            statusText.setText("Capsule stopped by the system. Tap Fix.");
            dotColor = Color.parseColor("#FFC66D");
        } else {
            statusText.setText("Step 2: turn on Above the status bar");
            dotColor = Color.parseColor("#FFC66D");
        }

        Drawable background = statusDot.getBackground();
        if (background instanceof GradientDrawable) {
            ((GradientDrawable) background.mutate()).setColor(dotColor);
        }
    }

    private void setAction(TextView button, boolean done, boolean fix, String activeLabel, String todoLabel) {
        if (done) {
            button.setBackgroundResource(R.drawable.bg_btn_done);
            button.setText(activeLabel);
            button.setTextColor(getColor(R.color.done_text));
            button.setClickable(false);
            button.setFocusable(false);
        } else if (fix) {
            button.setBackgroundResource(R.drawable.bg_btn_secondary);
            button.setText(todoLabel);
            button.setTextColor(getColor(R.color.accent));
            button.setClickable(true);
            button.setFocusable(true);
        } else {
            button.setBackgroundResource(R.drawable.bg_btn_primary);
            button.setText(todoLabel);
            button.setTextColor(getColor(R.color.button_text));
            button.setClickable(true);
            button.setFocusable(true);
        }
    }

    private boolean isNotificationAccessEnabled() {
        ComponentName component = new ComponentName(this, CapsuleNotificationListener.class);
        if (Build.VERSION.SDK_INT >= 27) {
            NotificationManager manager =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return manager != null && manager.isNotificationListenerAccessGranted(component);
        }
        String flat = Settings.Secure.getString(getContentResolver(),
                "enabled_notification_listeners");
        if (flat == null) {
            return false;
        }
        for (String part : flat.split(":")) {
            ComponentName enabled = ComponentName.unflattenFromString(part);
            if (component.equals(enabled)) {
                return true;
            }
        }
        return false;
    }

    private boolean isAccessibilityEnabled() {
        ComponentName component = new ComponentName(this, CapsuleAccessibilityService.class);
        try {
            AccessibilityManager manager =
                    (AccessibilityManager) getSystemService(ACCESSIBILITY_SERVICE);
            if (manager != null) {
                List<AccessibilityServiceInfo> enabled =
                        manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                if (enabled != null) {
                    for (AccessibilityServiceInfo info : enabled) {
                        if (info.getResolveInfo() != null && info.getResolveInfo().serviceInfo != null) {
                            ComponentName name = new ComponentName(
                                    info.getResolveInfo().serviceInfo.packageName,
                                    info.getResolveInfo().serviceInfo.name);
                            if (component.equals(name)) {
                                return true;
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // The secure setting below is the fallback check.
        }
        String setting = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (setting != null) {
            for (String part : setting.split(":")) {
                ComponentName enabled = ComponentName.unflattenFromString(part);
                if (component.equals(enabled)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void startSettings(Intent intent) {
        try {
            startActivity(intent);
        } catch (Exception ignored) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception second) {
                Toast.makeText(this, "Open Settings to allow this access.", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void startAccessibilitySettings() {
        boolean reconnect = isAccessibilityEnabled();
        try {
            Intent details = new Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS");
            details.putExtra(Intent.EXTRA_COMPONENT_NAME,
                    new ComponentName(this, CapsuleAccessibilityService.class).flattenToString());
            startActivity(details);
            showAccessibilityHint(reconnect);
            return;
        } catch (Exception ignored) {
            // Some builds do not have this page. Use the full list instead.
        }
        startSettings(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        showAccessibilityHint(reconnect);
    }

    private void showAccessibilityHint(boolean reconnect) {
        String text = reconnect
                ? "Open Notch Capsule overlay, turn the switch off and on, then go back."
                : "Open Notch Capsule overlay, turn it on, then go back.";
        Toast.makeText(this, text, Toast.LENGTH_LONG).show();
    }

    private void showTestNotReady() {
        PowerManager powerManager = (PowerManager) getSystemService(POWER_SERVICE);
        KeyguardManager keyguardManager = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        boolean screenReady = (powerManager == null || powerManager.isInteractive())
                && (keyguardManager == null || !keyguardManager.isKeyguardLocked());
        boolean notifications = isNotificationAccessEnabled();
        boolean listenerConnected = controller.isListenerConnected();
        boolean aboveBarSetting = isAccessibilityEnabled();
        boolean aboveBarConnected = controller.isAccessibilityConnected();
        boolean overlay = Settings.canDrawOverlays(this);

        if (!screenReady) {
            Toast.makeText(this, "Unlock the phone and wait a moment, then try again.", Toast.LENGTH_SHORT).show();
        } else if (!notifications) {
            Toast.makeText(this, "Allow Notifications first.", Toast.LENGTH_SHORT).show();
        } else if (!listenerConnected) {
            Toast.makeText(this, "Notifications are on, but not connected. Tap Fix next to Notifications.", Toast.LENGTH_LONG).show();
        } else if (aboveBarSetting && !aboveBarConnected && !overlay) {
            Toast.makeText(this, "The system stopped the capsule. Tap Fix next to Above the status bar, then turn the switch off and on.", Toast.LENGTH_LONG).show();
        } else if (!aboveBarConnected && !overlay) {
            Toast.makeText(this, "Turn on Above the status bar first.", Toast.LENGTH_SHORT).show();
        } else if (!controller.isHostReady()) {
            Toast.makeText(this, "The capsule is starting. Wait a moment and try again.", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "Wait a moment and try again.", Toast.LENGTH_SHORT).show();
        }
    }
}
