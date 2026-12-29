package com.whiff.northstar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.KeyEvent;
import android.widget.FrameLayout;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.whiff.northstar.core.Anim;
import com.whiff.northstar.core.Config;
import com.whiff.northstar.core.Theme;
import com.whiff.northstar.core.Tracking;
import com.whiff.northstar.service.TrackingService;
import com.whiff.northstar.ui.DashboardView;
import com.whiff.northstar.ui.SettingsOverlay;

/**
 * UI host for Northstar.
 * Sensors, quaternion fusion, and UDP streaming run inside {@link TrackingService}
 * so tracking continues seamlessly even when the screen is turned off.
 */
public class MainActivity extends AppCompatActivity {

    private static final long UI_INTERVAL_MS = 1000L / 30L; // 30 Hz UI update
    private static final long VOLUME_HOLD_CALIBRATE_MS = 1500L;

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final Tracking.Pose uiPose = new Tracking.Pose();

    private FrameLayout root;
    private DashboardView dashboard;
    private SettingsOverlay settings;

    private TrackingService trackingService;
    private boolean serviceBound = false;
    private boolean resumed = false;
    private boolean uiBuilt = false;
    private boolean gyroAlertShown = false;

    private boolean volumeDownActive = false;
    private boolean volumeHoldTriggered = false;

    private final Runnable volumeHoldRunnable = () -> {
        if (!volumeDownActive || trackingService == null) return;
        volumeHoldTriggered = true;
        trackingService.startCalibrationWithHaptics(null);
    };

    private final ActivityResultLauncher<String> notificationPermissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestPermission(), granted -> {
                // Tracking works regardless of whether the user grants notification permission.
            });

    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            if (!resumed || trackingService == null || dashboard == null) return;

            if (trackingService.consumeCompassResetAlert()) {
                trackingService.vibrateShort();
            }

            trackingService.copyLatestPose(uiPose);
            double hz = trackingService.sampleGyroHz();
            dashboard.update(uiPose, trackingService.isSensorSeen(), hz);

            uiHandler.postDelayed(this, UI_INTERVAL_MS);
        }
    };

    private final ServiceConnection serviceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName name, IBinder binder) {
            TrackingService.LocalBinder local = (TrackingService.LocalBinder) binder;
            trackingService = local.getService();
            serviceBound = true;

            trackingService.setErrorListener((title, message) ->
                    runOnUiThread(() -> showAlert(title, message)));

            if (!uiBuilt) {
                buildUi(trackingService);
                uiBuilt = true;
            }

            if (!trackingService.hasGyroscope() && !gyroAlertShown) {
                gyroAlertShown = true;
                showAlert("Northstar", "This device does not provide a gyroscope.");
            }

            if (resumed) {
                trackingService.onActivityResumed();
                uiHandler.removeCallbacks(uiTick);
                uiHandler.post(uiTick);
            }
        }

        @Override
        public void onServiceDisconnected(ComponentName name) {
            if (trackingService != null) {
                trackingService.setErrorListener(null);
            }
            trackingService = null;
            serviceBound = false;
            uiHandler.removeCallbacks(uiTick);
        }
    };

    @SuppressLint("RestrictedApi")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        WindowCompat.enableEdgeToEdge(getWindow());
        WindowInsetsControllerCompat insetsController =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        insetsController.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        insetsController.hide(WindowInsetsCompat.Type.statusBars());
        insetsController.setAppearanceLightNavigationBars(false);

        root = new FrameLayout(this);
        setContentView(root);

        ViewCompat.setOnApplyWindowInsetsListener(root, (v, insets) -> {
            applyInsets(insets);
            return insets;
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (settings != null && settings.isOpen()) {
                    settings.hide();
                } else {
                    setEnabled(false);
                    getOnBackPressedDispatcher().onBackPressed();
                }
            }
        });

        requestNotificationPermissionIfNeeded();

        Intent serviceIntent = new Intent(this, TrackingService.class);
        serviceIntent.setAction(TrackingService.ACTION_START);
        ContextCompat.startForegroundService(this, serviceIntent);
    }

    private void buildUi(TrackingService service) {
        Config config = service.getConfig();
        Theme theme = new Theme();
        theme.setAdaptive(config.isAdaptiveColors(), 0L);

        dashboard = new DashboardView(
                this, theme, service.getFusion(),
                service::setSensorLocked,
                () -> {
                    if (settings != null) settings.show();
                }
        );
        settings = new SettingsOverlay(
                this, config, theme, service.getFusion(),
                service::applyNetwork,
                service::applyCompass
        );

        root.addView(dashboard, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
        root.addView(settings, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));

        WindowInsetsCompat currentInsets = ViewCompat.getRootWindowInsets(root);
        if (currentInsets != null) {
            applyInsets(currentInsets);
        }
    }

    private void applyInsets(WindowInsetsCompat insets) {
        Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout());
        Insets ime = insets.getInsets(WindowInsetsCompat.Type.ime());
        int bottom = Math.max(bars.bottom, ime.bottom);
        if (dashboard != null) {
            dashboard.applyContentInsets(bars.left, bars.top, bars.right, bars.bottom);
        }
        if (settings != null) {
            settings.applyContentInsets(bars.left, bars.top, bars.right, bottom);
        }
    }

    private void requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
    }

    private void showAlert(String title, String message) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
                && trackingService != null && trackingService.getConfig().isVolumeRecenter()) {
            if (event.getRepeatCount() == 0) {
                volumeDownActive = true;
                volumeHoldTriggered = false;
                uiHandler.removeCallbacks(volumeHoldRunnable);
                uiHandler.postDelayed(volumeHoldRunnable, VOLUME_HOLD_CALIBRATE_MS);
            }
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        if ((keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN)
                && trackingService != null && trackingService.getConfig().isVolumeRecenter()) {
            uiHandler.removeCallbacks(volumeHoldRunnable);
            if (volumeDownActive && !volumeHoldTriggered) {
                trackingService.recenter();
            }
            volumeDownActive = false;
            volumeHoldTriggered = false;
            return true;
        }
        return super.onKeyUp(keyCode, event);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;

        Intent serviceIntent = new Intent(this, TrackingService.class);
        bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE);

        if (trackingService != null && dashboard != null) {
            trackingService.onActivityResumed();
            uiHandler.removeCallbacks(uiTick);
            uiHandler.post(uiTick);
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        uiHandler.removeCallbacks(uiTick);
        uiHandler.removeCallbacks(volumeHoldRunnable);
        volumeDownActive = false;
        volumeHoldTriggered = false;

        if (trackingService != null) {
            trackingService.onActivityPaused();
        }
        if (serviceBound) {
            if (trackingService != null) {
                trackingService.setErrorListener(null);
            }
            unbindService(serviceConnection);
            serviceBound = false;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        Anim.clear();
        super.onDestroy();
    }
}
