package com.whiff.northstar.core;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/**
 * Data model for a Northstar tracking configuration preset.
 */
public final class Preset {

    public static final String KEY_NAME = "name";
    public static final String KEY_SMOOTHING = "smoothing";
    public static final String KEY_STABILITY = "stability";
    public static final String KEY_PREDICTION_MS = "predictionMs";
    public static final String KEY_OUTPUT_HZ = "outputHz";
    public static final String KEY_VOLUME_RECENTER = "volumeRecenter";
    public static final String KEY_ADAPTIVE_COLORS = "adaptiveColors";
    public static final String KEY_TILT_CORRECTION = "tiltCorrection";
    public static final String KEY_COMPASS_ASSIST = "compassAssist";

    public String name;
    public double smoothing;
    public double stability;
    public double predictionMs;
    public int outputHz;
    public boolean volumeRecenter;
    public boolean adaptiveColors;
    public boolean tiltCorrection;
    public boolean compassAssist;

    public Preset() {
        this.name = "";
        this.smoothing = Config.DEFAULT_SMOOTHING;
        this.stability = Config.DEFAULT_STABILITY;
        this.predictionMs = Config.DEFAULT_PREDICTION_MS;
        this.outputHz = Config.DEFAULT_OUTPUT_HZ;
        this.volumeRecenter = true;
        this.adaptiveColors = true;
        this.tiltCorrection = true;
        this.compassAssist = false;
    }

    public Preset(String name, double smoothing, double stability, double predictionMs,
                  int outputHz, boolean volumeRecenter, boolean adaptiveColors,
                  boolean tiltCorrection, boolean compassAssist) {
        this.name = name;
        this.smoothing = smoothing;
        this.stability = stability;
        this.predictionMs = predictionMs;
        this.outputHz = outputHz;
        this.volumeRecenter = volumeRecenter;
        this.adaptiveColors = adaptiveColors;
        this.tiltCorrection = tiltCorrection;
        this.compassAssist = compassAssist;
    }

    public static Preset fromConfig(String name, Config config) {
        return new Preset(
                name,
                config.getSmoothing(),
                config.getStability(),
                config.getPredictionMs(),
                config.getOutputHz(),
                config.isVolumeRecenter(),
                config.isAdaptiveColors(),
                config.isTiltCorrection(),
                config.isCompassAssist()
        );
    }

    public JSONObject toJsonObject() throws JSONException {
        JSONObject obj = new JSONObject();
        obj.put(KEY_NAME, name);
        obj.put(KEY_SMOOTHING, smoothing);
        obj.put(KEY_STABILITY, stability);
        obj.put(KEY_PREDICTION_MS, predictionMs);
        obj.put(KEY_OUTPUT_HZ, outputHz);
        obj.put(KEY_VOLUME_RECENTER, volumeRecenter);
        obj.put(KEY_ADAPTIVE_COLORS, adaptiveColors);
        obj.put(KEY_TILT_CORRECTION, tiltCorrection);
        obj.put(KEY_COMPASS_ASSIST, compassAssist);
        return obj;
    }

    public static Preset fromJsonObject(JSONObject obj) throws JSONException {
        Preset p = new Preset();
        if (obj.has(KEY_NAME)) p.name = obj.getString(KEY_NAME);
        if (obj.has(KEY_SMOOTHING)) p.smoothing = obj.getDouble(KEY_SMOOTHING);
        if (obj.has(KEY_STABILITY)) p.stability = obj.getDouble(KEY_STABILITY);
        if (obj.has(KEY_PREDICTION_MS)) p.predictionMs = obj.getDouble(KEY_PREDICTION_MS);
        if (obj.has(KEY_OUTPUT_HZ)) p.outputHz = obj.getInt(KEY_OUTPUT_HZ);
        if (obj.has(KEY_VOLUME_RECENTER)) p.volumeRecenter = obj.getBoolean(KEY_VOLUME_RECENTER);
        if (obj.has(KEY_ADAPTIVE_COLORS)) p.adaptiveColors = obj.getBoolean(KEY_ADAPTIVE_COLORS);
        if (obj.has(KEY_TILT_CORRECTION)) p.tiltCorrection = obj.getBoolean(KEY_TILT_CORRECTION);
        if (obj.has(KEY_COMPASS_ASSIST)) p.compassAssist = obj.getBoolean(KEY_COMPASS_ASSIST);
        return p;
    }

    public String getSummary() {
        return String.format(Locale.US, "SMOOTH %d%%  •  STAB %d%%  •  PRED %dms  •  %dHz",
                Math.round(smoothing),
                Math.round(stability),
                Math.round(predictionMs),
                outputHz);
    }

    public Preset copy() {
        return new Preset(name, smoothing, stability, predictionMs, outputHz,
                volumeRecenter, adaptiveColors, tiltCorrection, compassAssist);
    }
}
