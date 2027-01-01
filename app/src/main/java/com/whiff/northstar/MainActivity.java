package com.whiff.northstar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.animation.TimeInterpolator;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.PathInterpolator;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;
import android.util.DisplayMetrics;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;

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
import com.whiff.northstar.core.Fusion;
import com.whiff.northstar.core.Preset;
import com.whiff.northstar.core.PresetManager;
import com.whiff.northstar.core.Theme;
import com.whiff.northstar.core.Tracking;
import com.whiff.northstar.service.TrackingService;
import com.whiff.northstar.ui.DashboardView;
import com.whiff.northstar.ui.PresetsOverlay;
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
    private PresetsOverlay presets;
    private PresetManager presetManager;
    private Theme currentTheme;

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
                showAlert("Northstar", "I'm sorry, but this device does not provide a gyroscope :(");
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

        presetManager = new PresetManager(this);
        presetManager.load();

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
                if (presets != null && presets.isOpen()) {
                    hidePresets();
                } else if (settings != null && settings.isOpen()) {
                    hideSettings();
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

    private void showSettings() {
        if (settings == null || dashboard == null || settings.isOpen()) return;
        int w = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        TimeInterpolator interpolator = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

        settings.show();

        dashboard.animate().translationX(-w).setDuration(320).setInterpolator(interpolator).start();

        settings.setTranslationX(w);
        settings.setVisibility(View.VISIBLE);
        settings.setAlpha(1f);
        settings.animate().translationX(0f).setDuration(320).setInterpolator(interpolator).start();
    }

    private void hideSettings() {
        if (settings == null || dashboard == null || !settings.isOpen()) return;
        int w = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        TimeInterpolator interpolator = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

        dashboard.animate().translationX(0f).setDuration(320).setInterpolator(interpolator).start();

        settings.animate().translationX(w).setDuration(320).setInterpolator(interpolator)
                .withEndAction(() -> {
                    settings.hide();
                })
                .start();
    }

    private void showPresets() {
        if (presets == null || settings == null || presets.isOpen()) return;
        int w = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        TimeInterpolator interpolator = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

        presets.show();

        settings.animate().translationX(-w).setDuration(320).setInterpolator(interpolator).start();

        presets.setTranslationX(w);
        presets.setVisibility(View.VISIBLE);
        presets.setAlpha(1f);
        presets.animate().translationX(0f).setDuration(320).setInterpolator(interpolator).start();
    }

    private void hidePresets() {
        if (presets == null || settings == null || !presets.isOpen()) return;
        int w = root.getWidth() > 0 ? root.getWidth() : getResources().getDisplayMetrics().widthPixels;
        TimeInterpolator interpolator = new PathInterpolator(0.05f, 0.7f, 0.1f, 1.0f);

        settings.animate().translationX(0f).setDuration(320).setInterpolator(interpolator).start();

        presets.animate().translationX(w).setDuration(320).setInterpolator(interpolator)
                .withEndAction(() -> {
                    presets.hide();
                })
                .start();
    }

    private void applyPreset(TrackingService service, Theme theme, Preset p) {
        if (service == null || p == null) return;
        Fusion fusion = service.getFusion();
        fusion.setSmoothing(p.smoothing);
        fusion.setStability(p.stability);
        fusion.setPredictionMs(p.predictionMs);
        fusion.setTiltCorrection(p.tiltCorrection);
        fusion.setCompassAssist(p.compassAssist);
        service.applyOutputHz(p.outputHz);
        service.applyCompass(p.compassAssist);
        theme.setAdaptive(p.adaptiveColors, 500L);
        if (settings != null) {
            settings.updateUIFromConfig();
        }
    }

    private void buildUi(TrackingService service) {
        Config config = service.getConfig();
        Theme theme = new Theme();
        currentTheme = theme;
        theme.setAdaptive(config.isAdaptiveColors(), 0L);

        // 1. Stationary root background image & shade veil
        android.graphics.Bitmap bgBitmap = com.whiff.northstar.assets.Backgrounds.loadRandom(this);
        if (bgBitmap != null) {
            ImageView bg = new ImageView(this);
            bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
            bg.setImageBitmap(bgBitmap);
            root.addView(bg, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            float[] avg = com.whiff.northstar.assets.Backgrounds.sampleAverageRgb(bgBitmap);
            if (avg != null) {
                theme.tintFromBackground(avg[0], avg[1], avg[2], 0L);
            }
        } else {
            root.setBackgroundColor(Color.rgb(6, 14, 19));
        }

        View shade = new View(this);
        shade.setBackgroundColor(Color.argb(
                Math.round(0.30f * 255f),
                Math.round(0.005f * 255f),
                Math.round(0.018f * 255f),
                Math.round(0.028f * 255f)
        ));
        root.addView(shade, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        dashboard = new DashboardView(
                this, theme, service.getFusion(),
                service::setSensorLocked,
                this::showSettings
        );
        settings = new SettingsOverlay(
                this, config, theme, service.getFusion(),
                service::applyNetwork,
                service::applyCompass,
                service::applyOutputHz,
                service::applyPrediction,
                this::showPresets,
                this::hideSettings
        );
        presets = new PresetsOverlay(
                this, config, theme, service.getFusion(),
                presetManager,
                p -> applyPreset(service, theme, p),
                this::hidePresets
        );

        root.addView(dashboard, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
        root.addView(settings, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
        ));
        root.addView(presets, new FrameLayout.LayoutParams(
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
        if (presets != null) {
            presets.applyContentInsets(bars.left, bars.top, bars.right, bottom);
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
        AlertDialog dialog = new AlertDialog.Builder(this, R.style.NorthstarDialogTheme)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .create();
        dialog.show();
        styleDialog(this, dialog, currentTheme);
    }

    public static void styleDialog(Context context, AlertDialog dialog, Theme theme) {
        int accentColor = theme != null ? Theme.toColor(theme.accent, 1.0f) : Color.parseColor("#3DE8C7");
        int mutedColor = theme != null ? Theme.toColor(theme.muted, 1.0f) : Color.parseColor("#8CA0B3");
        int fillColor = theme != null ? Theme.toColor(theme.fillOff, 0.78f) : Color.parseColor("#C8121A21");
        int lineColor = theme != null ? Theme.toColor(theme.line, 0.45f) : Color.parseColor("#52C2CC7F");

        Window window = dialog.getWindow();
        if (window != null) {
            DisplayMetrics metrics = context.getResources().getDisplayMetrics();
            int width = (int) (metrics.widthPixels * 0.80f);
            window.setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT);

            GradientDrawable gd = new GradientDrawable();
            gd.setShape(GradientDrawable.RECTANGLE);
            gd.setCornerRadius(14f * metrics.density);
            gd.setColor(fillColor);
            gd.setStroke(Math.max(1, Math.round(metrics.density)), lineColor);

            int inset = Math.round(16f * metrics.density);
            window.setBackgroundDrawable(new InsetDrawable(gd, inset));
        }

        android.widget.Button posBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
        if (posBtn != null) {
            posBtn.setTextColor(accentColor);
            posBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
        }
        android.widget.Button negBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (negBtn != null) {
            negBtn.setTextColor(mutedColor);
            negBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
        }
        android.widget.Button neuBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (neuBtn != null) {
            neuBtn.setTextColor(mutedColor);
            neuBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12f);
        }

        TextView titleView = dialog.findViewById(android.R.id.title);
        if (titleView != null) {
            titleView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 15f);
            titleView.setTextColor(Color.WHITE);
        }
        TextView messageView = dialog.findViewById(android.R.id.message);
        if (messageView != null) {
            messageView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
            messageView.setTextColor(mutedColor);
        }

        if (dialog.getWindow() != null) {
            styleEditTexts(dialog.getWindow().getDecorView(), accentColor, mutedColor);
        }
    }

    private static void styleEditTexts(View view, int accentColor, int mutedColor) {
        if (view instanceof EditText) {
            EditText et = (EditText) view;
            et.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f);
            et.setTextColor(Color.WHITE);
            et.setHintTextColor(mutedColor);
            et.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accentColor));
        } else if (view instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                styleEditTexts(vg.getChildAt(i), accentColor, mutedColor);
            }
        }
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
