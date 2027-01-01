package com.whiff.northstar.core;

import android.content.Context;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Port of core/config.lua.
 * Persists user settings and calibrated gyroscope bias in northstar_config.json.
 */
public final class Config {

    public static final String FILE_NAME = "northstar_config.json";

    public static final String KEY_IP = "ip";
    public static final String KEY_PORT = "port";
    public static final String KEY_SMOOTHING = "smoothing";
    public static final String KEY_STABILITY = "stability";
    public static final String KEY_OUTPUT_HZ = "outputHz";
    public static final String KEY_VOLUME_RECENTER = "volumeRecenter";
    public static final String KEY_ADAPTIVE_COLORS = "adaptiveColors";
    public static final String KEY_TILT_CORRECTION = "tiltCorrection";
    public static final String KEY_COMPASS_ASSIST = "compassAssist";
    public static final String KEY_PREDICTION_MS = "predictionMs";
    public static final String KEY_BIAS_X = "biasX";
    public static final String KEY_BIAS_Y = "biasY";
    public static final String KEY_BIAS_Z = "biasZ";

    public static final double DEFAULT_SMOOTHING = 80.0;
    public static final double DEFAULT_STABILITY = 50.0;
    public static final double DEFAULT_PREDICTION_MS = 15.0;
    public static final double MIN_PREDICTION_MS = 0.0;
    public static final double MAX_PREDICTION_MS = 30.0;
    public static final int DEFAULT_OUTPUT_HZ = 75;
    public static final int MIN_OUTPUT_HZ = 10;
    public static final int MAX_OUTPUT_HZ = 200;

    private final File file;

    private String ip = "";
    private int port = 0;
    private double smoothing = DEFAULT_SMOOTHING;
    private double stability = DEFAULT_STABILITY;
    private double predictionMs = DEFAULT_PREDICTION_MS;
    private int outputHz = DEFAULT_OUTPUT_HZ;
    private boolean volumeRecenter = true;
    private boolean adaptiveColors = true;
    private boolean tiltCorrection = true;
    private boolean compassAssist = false;
    private double biasX = 0.0;
    private double biasY = 0.0;
    private double biasZ = 0.0;

    public Config(Context context) {
        this.file = new File(context.getFilesDir(), FILE_NAME);
    }

    public synchronized void load() {
        if (!file.exists()) {
            save();
            return;
        }
        try (FileInputStream fis = new FileInputStream(file)) {
            byte[] buf = new byte[(int) file.length()];
            int read = 0;
            while (read < buf.length) {
                int r = fis.read(buf, read, buf.length - read);
                if (r < 0) break;
                read += r;
            }
            JSONObject obj = new JSONObject(new String(buf, 0, read, StandardCharsets.UTF_8));
            if (obj.has(KEY_IP) && obj.opt(KEY_IP) instanceof String) {
                ip = obj.getString(KEY_IP);
            }
            if (obj.has(KEY_PORT) && obj.opt(KEY_PORT) instanceof Number) {
                port = obj.getInt(KEY_PORT);
            }
            if (obj.has(KEY_SMOOTHING) && obj.opt(KEY_SMOOTHING) instanceof Number) {
                smoothing = obj.getDouble(KEY_SMOOTHING);
            }
            if (obj.has(KEY_STABILITY) && obj.opt(KEY_STABILITY) instanceof Number) {
                stability = obj.getDouble(KEY_STABILITY);
            }
            if (obj.has(KEY_PREDICTION_MS) && obj.opt(KEY_PREDICTION_MS) instanceof Number) {
                predictionMs = clampPredictionMs(obj.getDouble(KEY_PREDICTION_MS));
            }
            if (obj.has(KEY_OUTPUT_HZ) && obj.opt(KEY_OUTPUT_HZ) instanceof Number) {
                outputHz = clampOutputHz(obj.getInt(KEY_OUTPUT_HZ));
            }
            if (obj.has(KEY_VOLUME_RECENTER) && obj.opt(KEY_VOLUME_RECENTER) instanceof Boolean) {
                volumeRecenter = obj.getBoolean(KEY_VOLUME_RECENTER);
            }
            if (obj.has(KEY_ADAPTIVE_COLORS) && obj.opt(KEY_ADAPTIVE_COLORS) instanceof Boolean) {
                adaptiveColors = obj.getBoolean(KEY_ADAPTIVE_COLORS);
            }
            if (obj.has(KEY_TILT_CORRECTION) && obj.opt(KEY_TILT_CORRECTION) instanceof Boolean) {
                tiltCorrection = obj.getBoolean(KEY_TILT_CORRECTION);
            }
            if (obj.has(KEY_COMPASS_ASSIST) && obj.opt(KEY_COMPASS_ASSIST) instanceof Boolean) {
                compassAssist = obj.getBoolean(KEY_COMPASS_ASSIST);
            }
            if (obj.has(KEY_BIAS_X) && obj.opt(KEY_BIAS_X) instanceof Number) {
                biasX = obj.getDouble(KEY_BIAS_X);
            }
            if (obj.has(KEY_BIAS_Y) && obj.opt(KEY_BIAS_Y) instanceof Number) {
                biasY = obj.getDouble(KEY_BIAS_Y);
            }
            if (obj.has(KEY_BIAS_Z) && obj.opt(KEY_BIAS_Z) instanceof Number) {
                biasZ = obj.getDouble(KEY_BIAS_Z);
            }
        } catch (Exception ignored) {
            // Keep defaults on unreadable or corrupted config file.
        }
    }

    public synchronized boolean save() {
        try {
            JSONObject obj = new JSONObject();
            obj.put(KEY_IP, ip);
            obj.put(KEY_PORT, port);
            obj.put(KEY_SMOOTHING, smoothing);
            obj.put(KEY_STABILITY, stability);
            obj.put(KEY_PREDICTION_MS, predictionMs);
            obj.put(KEY_OUTPUT_HZ, outputHz);
            obj.put(KEY_VOLUME_RECENTER, volumeRecenter);
            obj.put(KEY_ADAPTIVE_COLORS, adaptiveColors);
            obj.put(KEY_TILT_CORRECTION, tiltCorrection);
            obj.put(KEY_COMPASS_ASSIST, compassAssist);
            obj.put(KEY_BIAS_X, biasX);
            obj.put(KEY_BIAS_Y, biasY);
            obj.put(KEY_BIAS_Z, biasZ);

            byte[] bytes = obj.toString().getBytes(StandardCharsets.UTF_8);
            File dir = file.getParentFile();
            File tmp = File.createTempFile("config", ".tmp", dir);
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(bytes);
                fos.flush();
                fos.getFD().sync();
            }
            if (!tmp.renameTo(file)) {
                try (FileOutputStream fos = new FileOutputStream(file)) {
                    fos.write(bytes);
                    fos.flush();
                }
                tmp.delete();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized String getIp() { return ip; }
    public synchronized void setIp(String ip) { this.ip = ip; }

    public synchronized int getPort() { return port; }
    public synchronized void setPort(int port) { this.port = port; }

    public synchronized double getSmoothing() { return smoothing; }
    public synchronized void setSmoothing(double smoothing) { this.smoothing = smoothing; }

    public synchronized double getStability() { return stability; }
    public synchronized void setStability(double stability) { this.stability = stability; }

    public synchronized double getPredictionMs() { return predictionMs; }
    public synchronized void setPredictionMs(double ms) { this.predictionMs = clampPredictionMs(ms); }

    public static double clampPredictionMs(double ms) {
        if (!Double.isFinite(ms) || ms < MIN_PREDICTION_MS) return MIN_PREDICTION_MS;
        return Math.min(ms, MAX_PREDICTION_MS);
    }

    public synchronized int getOutputHz() { return outputHz; }
    public synchronized void setOutputHz(int outputHz) { this.outputHz = clampOutputHz(outputHz); }

    public static int clampOutputHz(int hz) {
        if (hz < MIN_OUTPUT_HZ) return MIN_OUTPUT_HZ;
        return Math.min(hz, MAX_OUTPUT_HZ);
    }

    public synchronized boolean isVolumeRecenter() { return volumeRecenter; }
    public synchronized void setVolumeRecenter(boolean volumeRecenter) { this.volumeRecenter = volumeRecenter; }

    public synchronized boolean isAdaptiveColors() { return adaptiveColors; }
    public synchronized void setAdaptiveColors(boolean adaptiveColors) { this.adaptiveColors = adaptiveColors; }

    public synchronized boolean isTiltCorrection() { return tiltCorrection; }
    public synchronized void setTiltCorrection(boolean tiltCorrection) { this.tiltCorrection = tiltCorrection; }

    public synchronized boolean isCompassAssist() { return compassAssist; }
    public synchronized void setCompassAssist(boolean compassAssist) { this.compassAssist = compassAssist; }

    public synchronized double getBiasX() { return biasX; }
    public synchronized double getBiasY() { return biasY; }
    public synchronized double getBiasZ() { return biasZ; }

    public synchronized void setBias(double x, double y, double z) {
        this.biasX = x;
        this.biasY = y;
        this.biasZ = z;
    }
}
