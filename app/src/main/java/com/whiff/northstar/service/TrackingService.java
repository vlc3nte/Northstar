package com.whiff.northstar.service;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.net.wifi.WifiManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.os.VibratorManager;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.whiff.northstar.MainActivity;
import com.whiff.northstar.R;
import com.whiff.northstar.core.Config;
import com.whiff.northstar.core.Fusion;
import com.whiff.northstar.core.Network;
import com.whiff.northstar.core.Tracking;

import java.io.File;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Foreground service that keeps high-frequency gyroscope tracking (~400 Hz)
 * and OpenTrack UDP streaming alive even when the screen is turned off.
 */
public class TrackingService extends Service implements SensorEventListener {

    public static final String ACTION_START = "com.whiff.northstar.action.START";
    public static final String ACTION_STOP = "com.whiff.northstar.action.STOP";
    public static final String ACTION_RECENTER = "com.whiff.northstar.action.RECENTER";

    private static final String CHANNEL_ID = "northstar_tracking";
    private static final int NOTIFICATION_ID = 1001;

    private static final long[] VOTE_1_PATTERN = {0L, 1000L, 150L, 200L};
    private static final long[] VOTE_2_PATTERN = {0L, 1000L, 150L, 200L, 150L, 200L};

    private volatile long sendIntervalNs = 1_000_000_000L / Config.DEFAULT_OUTPUT_HZ;

    public interface ErrorListener {
        void onError(String title, String message);
    }

    public final class LocalBinder extends Binder {
        public TrackingService getService() {
            return TrackingService.this;
        }
    }

    private final IBinder binder = new LocalBinder();

    private Config config;
    private Fusion fusion;
    private Network network;

    private SensorManager sensorManager;
    private Sensor gyroSensor;
    private Sensor accelSensor;
    private Sensor magSensor;
    private Vibrator vibrator;

    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;

    private HandlerThread sensorThread;
    private Handler sensorHandler;

    private String destinationIp = "";
    private int destinationPort = 0;
    private boolean compassListening = false;
    private boolean sensorsRunning = false;
    private boolean foregroundStarted = false;
    private volatile boolean sensorLocked = false;

    private volatile ErrorListener errorListener;

    // Sensor thread state
    private long lastGyroNs = 0L;
    private long nextSendNs = 0L;
    private final Fusion.Orientation sensorOri = new Fusion.Orientation();
    private final float[] lastAccel = new float[3];
    private final float[] lastMag = new float[3];
    private boolean hasAccelSample = false;
    private final float[] rotMatrix = new float[9];
    private final float[] magOri = new float[3];

    // Snapshot for UI
    private final Object poseLock = new Object();
    private final Tracking.Pose latestPose = new Tracking.Pose();
    private volatile boolean sensorSeen = false;
    private final AtomicInteger gyroCount = new AtomicInteger(0);
    private volatile double gyroHz = 0.0;
    private long hzStampMs = 0L;

    @Override
    public void onCreate() {
        super.onCreate();

        config = new Config(this);
        File configFile = new File(getFilesDir(), Config.FILE_NAME);
        boolean isFirstRun = !configFile.exists();
        config.load();
        if (isFirstRun) {
            config.setSmoothing(80.0);
            config.setStability(60.0);
            config.setPredictionMs(15.0);
            config.setOutputHz(120);
            config.setVolumeRecenter(true);
            config.setAdaptiveColors(true);
            config.setTiltCorrection(true);
            config.setCompassAssist(false);
            config.save();
        }
        destinationIp = config.getIp();
        destinationPort = config.getPort();
        setSendIntervalFromHz(config.getOutputHz());

        fusion = new Fusion();
        fusion.setSmoothing(config.getSmoothing());
        fusion.setStability(config.getStability());
        fusion.setPredictionMs(config.getPredictionMs());
        fusion.setBias(config.getBiasX(), config.getBiasY(), config.getBiasZ());
        fusion.setTiltCorrection(config.isTiltCorrection());
        fusion.setCompassAssist(config.isCompassAssist());

        network = new Network();

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
        if (sensorManager != null) {
            gyroSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);
            accelSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
            magSensor = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD);
        }
        vibrator = resolveVibrator();

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Northstar:TrackingWakeLock");
            wakeLock.setReferenceCounted(false);
        }

        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm != null) {
            int mode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                    ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            wifiLock = wm.createWifiLock(mode, "Northstar:WifiLock");
            wifiLock.setReferenceCounted(false);
        }

        sensorThread = new HandlerThread("NorthstarSensorThread",
                Process.THREAD_PRIORITY_MORE_FAVORABLE);
        sensorThread.start();
        sensorHandler = new Handler(sensorThread.getLooper());

        createNotificationChannel();
        hzStampMs = SystemClock.uptimeMillis();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent != null ? intent.getAction() : ACTION_START;
        if (ACTION_STOP.equals(action)) {
            stopTrackingAndSelf();
            return START_NOT_STICKY;
        }
        if (ACTION_RECENTER.equals(action)) {
            recenter();
            return START_STICKY;
        }

        startForegroundIfNeeded();
        ensureTrackingActive();
        return START_STICKY;
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        startForegroundIfNeeded();
        ensureTrackingActive();
        return binder;
    }

    private void startForegroundIfNeeded() {
        Notification notification = buildNotification();
        if (!foregroundStarted) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIFICATION_ID, notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION_ID, notification);
            }
            foregroundStarted = true;
        } else {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.notify(NOTIFICATION_ID, notification);
            }
        }
    }

    private void ensureTrackingActive() {
        acquireLocks();

        if (!network.isRunning() && hasNetworkDestination()) {
            Network.StartResult res = network.start(destinationIp, destinationPort);
            ErrorListener listener = errorListener;
            if (!res.ok && listener != null) {
                listener.onError("Northstar / UDP", res.error);
            }
        }

        if (!sensorsRunning && sensorManager != null) {
            lastGyroNs = 0L;
            nextSendNs = 0L;
            gyroCount.set(0);
            hzStampMs = SystemClock.uptimeMillis();

            if (gyroSensor != null) {
                sensorManager.registerListener(this, gyroSensor,
                        SensorManager.SENSOR_DELAY_FASTEST, sensorHandler);
            } else if (errorListener != null) {
                errorListener.onError("Northstar", "I'm sorry, but this device does not provide a gyroscope :(");
            }
            if (accelSensor != null) {
                sensorManager.registerListener(this, accelSensor,
                        SensorManager.SENSOR_DELAY_GAME, sensorHandler);
            }
            if (config.isCompassAssist() && magSensor != null && !compassListening) {
                sensorManager.registerListener(this, magSensor,
                        SensorManager.SENSOR_DELAY_GAME, sensorHandler);
                compassListening = true;
            }
            sensorsRunning = true;
        }
    }

    private void acquireLocks() {
        if (wakeLock != null && !wakeLock.isHeld()) {
            wakeLock.acquire();
        }
        if (wifiLock != null && !wifiLock.isHeld()) {
            wifiLock.acquire();
        }
    }

    private void releaseLocks() {
        if (wakeLock != null && wakeLock.isHeld()) {
            wakeLock.release();
        }
        if (wifiLock != null && wifiLock.isHeld()) {
            wifiLock.release();
        }
    }

    private void stopTrackingAndSelf() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        sensorsRunning = false;
        compassListening = false;
        hasAccelSample = false;
        network.stop();
        releaseLocks();
        stopForeground(STOP_FOREGROUND_REMOVE);
        foregroundStarted = false;
        stopSelf();
    }

    public Config getConfig() {
        return config;
    }

    public Fusion getFusion() {
        return fusion;
    }

    public boolean hasGyroscope() {
        return gyroSensor != null;
    }

    public void setErrorListener(@Nullable ErrorListener listener) {
        this.errorListener = listener;
    }

    private boolean hasNetworkDestination() {
        return destinationIp != null && !destinationIp.isEmpty() && destinationPort > 0;
    }

    private void setSendIntervalFromHz(int hz) {
        int clamped = Config.clampOutputHz(hz);
        sendIntervalNs = 1_000_000_000L / clamped;
        nextSendNs = 0L;
    }

    public void applyOutputHz(int hz) {
        setSendIntervalFromHz(hz);
    }

    public void applyPrediction(double ms) {
        fusion.setPredictionMs(ms);
    }

    public void applyNetwork(String ip, int port) {
        destinationIp = ip != null ? ip : "";
        destinationPort = port;
        if (!hasNetworkDestination()) {
            network.stop();
        } else {
            Network.StartResult res = network.start(destinationIp, destinationPort);
            ErrorListener listener = errorListener;
            if (!res.ok && listener != null) {
                listener.onError("Northstar / UDP", res.error);
            }
        }
        updateNotification();
    }

    public void applyCompass(boolean on) {
        if (sensorManager == null || magSensor == null) return;
        if (on && sensorsRunning && !compassListening) {
            sensorManager.registerListener(this, magSensor,
                    SensorManager.SENSOR_DELAY_GAME, sensorHandler);
            compassListening = true;
        } else if (!on && compassListening) {
            sensorManager.unregisterListener(this, magSensor);
            compassListening = false;
        }
    }

    public void recenter() {
        fusion.recenter();
        synchronized (poseLock) {
            latestPose.yaw = 0.0;
            latestPose.pitch = 0.0;
            latestPose.roll = 0.0;
        }
        vibrateShort();
    }

    public void copyLatestPose(Tracking.Pose out) {
        synchronized (poseLock) {
            out.copyFrom(latestPose);
        }
    }

    public boolean isSensorSeen() {
        return sensorSeen;
    }

    public double sampleGyroHz() {
        long now = SystemClock.uptimeMillis();
        long elapsed = now - hzStampMs;
        if (elapsed >= 1000L) {
            int count = gyroCount.getAndSet(0);
            gyroHz = count * 1000.0 / elapsed;
            hzStampMs = now;
        }
        return gyroHz;
    }

    public void setSensorLocked(boolean locked) {
        this.sensorLocked = locked;
        if (locked) {
            startForegroundIfNeeded();
            ensureTrackingActive();
        }
    }

    public boolean isSensorLocked() {
        return sensorLocked;
    }

    public void onActivityResumed() {
        ensureTrackingActive();
        if (sensorLocked) {
            startForegroundIfNeeded();
        }
    }

    public void onActivityPaused() {
        if (!sensorLocked) {
            if (sensorManager != null) {
                sensorManager.unregisterListener(this);
            }
            sensorsRunning = false;
            compassListening = false;
            hasAccelSample = false;
            network.stop();
            releaseLocks();
            if (foregroundStarted) {
                stopForeground(STOP_FOREGROUND_REMOVE);
                foregroundStarted = false;
            }
        }
    }

    public void startCalibrationWithHaptics(@Nullable Fusion.CalibrationCallback uiCallback) {
        if (fusion.isCalibrating()) return;
        vibrateCalibrateStart();
        fusion.startCalibration(2.0, (ok, bx, by, bz) -> {
            if (ok) {
                config.setBias(bx, by, bz);
                config.save();
                vibrateCalibrateSuccess();
            } else {
                vibrateCalibrateFail();
            }
            if (uiCallback != null) {
                uiCallback.onDone(ok, bx, by, bz);
            }
        });
    }

    public boolean consumeCompassResetAlert() {
        return fusion.consumeResetAlert();
    }

    public void vibrateCompassVote(int voteNumber) {
        if (voteNumber == 1) {
            vibrateWaveform(VOTE_1_PATTERN);
        } else if (voteNumber == 2) {
            vibrateWaveform(VOTE_2_PATTERN);
        }
    }

    public void vibrateShort() {
        vibrateOneShot(45L);
    }

    public void vibrateCalibrateStart() {
        vibrateOneShot(140L);
    }

    public void vibrateCalibrateSuccess() {
        vibrateWaveform(new long[]{0L, 65L, 90L, 65L});
    }

    public void vibrateCalibrateFail() {
        vibrateWaveform(new long[]{0L, 40L, 60L, 40L, 60L, 40L});
    }

    private void vibrateOneShot(long durationMs) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            vibrator.vibrate(VibrationEffect.createOneShot(durationMs, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Exception ignored) {
        }
    }

    private void vibrateWaveform(long[] timings) {
        if (vibrator == null || !vibrator.hasVibrator()) return;
        try {
            vibrator.vibrate(VibrationEffect.createWaveform(timings, -1));
        } catch (Exception ignored) {
        }
    }

    @SuppressWarnings("deprecation")
    private Vibrator resolveVibrator() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            VibratorManager vm = (VibratorManager) getSystemService(Context.VIBRATOR_MANAGER_SERVICE);
            return vm != null ? vm.getDefaultVibrator() : null;
        }
        return (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        int type = event.sensor.getType();
        if (type == Sensor.TYPE_GYROSCOPE) {
            sensorSeen = true;
            gyroCount.incrementAndGet();

            long ts = event.timestamp;
            if (lastGyroNs != 0L && ts <= lastGyroNs) return;
            double dt;
            if (lastGyroNs == 0L) {
                lastGyroNs = ts;
                dt = 0.0;
            } else {
                dt = (ts - lastGyroNs) * 1e-9;
                lastGyroNs = ts;
            }

            fusion.update(event.values[0], event.values[1], event.values[2], dt, sensorOri);

            synchronized (poseLock) {
                latestPose.yaw = sensorOri.yaw;
                latestPose.pitch = sensorOri.pitch;
                latestPose.roll = sensorOri.roll;
            }

            if (network.isRunning()) {
                long intervalNs = sendIntervalNs;
                if (intervalNs <= 0L) {
                    network.send(0.0, 0.0, 0.0, sensorOri.yaw, sensorOri.pitch, sensorOri.roll);
                } else if (ts >= nextSendNs) {
                    if (nextSendNs == 0L || ts - nextSendNs > intervalNs * 3L) {
                        nextSendNs = ts;
                    }
                    nextSendNs += intervalNs;
                    network.send(0.0, 0.0, 0.0, sensorOri.yaw, sensorOri.pitch, sensorOri.roll);
                }
            }
        } else if (type == Sensor.TYPE_ACCELEROMETER) {
            float ax = event.values[0];
            float ay = event.values[1];
            float az = event.values[2];
            lastAccel[0] = ax;
            lastAccel[1] = ay;
            lastAccel[2] = az;
            hasAccelSample = true;
            fusion.setGravity(ax, ay, az);
            sensorSeen = true;
        } else if (type == Sensor.TYPE_MAGNETIC_FIELD) {
            lastMag[0] = event.values[0];
            lastMag[1] = event.values[1];
            lastMag[2] = event.values[2];

            if (hasAccelSample && SensorManager.getRotationMatrix(rotMatrix, null, lastAccel, lastMag)) {
                SensorManager.getOrientation(rotMatrix, magOri);
                double headingDeg = Math.toDegrees(magOri[0]);
                if (headingDeg < 0.0) headingDeg += 360.0;

                double p, r;
                synchronized (poseLock) {
                    p = latestPose.pitch;
                    r = latestPose.roll;
                }
                if (Math.abs(p) < 15.0 && Math.abs(r) < 15.0) {
                    fusion.setCompass(headingDeg, lastMag[0], lastMag[1], lastMag[2]);
                }

                int vote = fusion.consumeVoteAlert();
                if (vote != 0) {
                    vibrateCompassVote(vote);
                } else if (fusion.consumeResetAlert()) {
                    vibrateShort();
                }
            }
        }
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
        // Unused; Fusion handles stillness and sensor-fault gating internally.
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID,
                    "Head Tracking",
                    NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("Keeps gyroscope tracking active with the screen off");
            channel.setShowBadge(false);
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.createNotificationChannel(channel);
            }
        }
    }

    private void updateNotification() {
        if (!foregroundStarted) return;
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(NOTIFICATION_ID, buildNotification());
        }
    }

    private Notification buildNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        openIntent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openPending = PendingIntent.getActivity(
                this, 0, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent recenterIntent = new Intent(this, TrackingService.class);
        recenterIntent.setAction(ACTION_RECENTER);
        PendingIntent recenterPending = PendingIntent.getService(
                this, 1, recenterIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        Intent stopIntent = new Intent(this, TrackingService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPending = PendingIntent.getService(
                this, 2, stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );

        String statusLine = hasNetworkDestination()
                ? "Tracking to " + destinationIp + ":" + destinationPort
                : "Waiting for IP & port";

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ns_notify)
                .setContentTitle("Northstar")
                .setContentText(statusLine)
                .setContentIntent(openPending)
                .setOngoing(true)
                .setSilent(true)
                .setCategory(NotificationCompat.CATEGORY_SERVICE)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .addAction(0, "Recenter", recenterPending)
                .addAction(0, "Stop", stopPending)
                .build();
    }

    @Override
    public void onDestroy() {
        if (sensorManager != null) {
            sensorManager.unregisterListener(this);
        }
        sensorsRunning = false;
        compassListening = false;
        network.shutdown();
        releaseLocks();
        if (sensorThread != null) {
            sensorThread.quitSafely();
            sensorThread = null;
        }
        super.onDestroy();
    }
}
