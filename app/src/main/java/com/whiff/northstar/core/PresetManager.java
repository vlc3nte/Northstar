package com.whiff.northstar.core;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Manages loading, persisting, seeding, applying, and updating configuration presets.
 * Presets are persisted to northstar_presets.json atomically.
 */
public final class PresetManager {

    public static final String FILE_NAME = "northstar_presets.json";
    public static final int MAX_PRESET_NAME_LENGTH = 24;
    public static final int MAX_PRESETS_LIMIT = 20;

    public static final class SaveResult {
        public final boolean success;
        public final String message;

        public SaveResult(boolean success, String message) {
            this.success = success;
            this.message = message;
        }
    }

    private final File file;
    private final List<Preset> presets = new ArrayList<>();

    public PresetManager(Context context) {
        this.file = new File(context.getFilesDir(), FILE_NAME);
    }

    public static String sanitizeName(String raw) {
        if (raw == null) return "";
        String clean = raw.replaceAll("[\\r\\n\\t\\u0000-\\u001F]", "").trim();
        if (clean.length() > MAX_PRESET_NAME_LENGTH) {
            clean = clean.substring(0, MAX_PRESET_NAME_LENGTH);
        }
        return clean;
    }

    public synchronized void load() {
        presets.clear();
        if (!file.exists()) {
            seedDefaults();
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
            JSONArray arr = new JSONArray(new String(buf, 0, read, StandardCharsets.UTF_8));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                presets.add(Preset.fromJsonObject(obj));
            }
        } catch (Exception e) {
            seedDefaults();
            save();
        }

        if (presets.isEmpty()) {
            seedDefaults();
            save();
        }
    }

    private void seedDefaults() {
        presets.clear();
        // Ideal default preset values:
        // Smoothing 80%, Stability 60%, Prediction 15 ms, Output Rate 120 Hz
        presets.add(new Preset(
                "DEFAULT",
                80.0,  // smoothing
                60.0,  // stability
                15.0,  // predictionMs
                120,   // outputHz
                true,  // volumeRecenter
                true,  // adaptiveColors
                true,  // tiltCorrection
                false  // compassAssist
        ));
    }

    public synchronized boolean save() {
        try {
            JSONArray arr = new JSONArray();
            for (Preset p : presets) {
                arr.put(p.toJsonObject());
            }
            byte[] bytes = arr.toString().getBytes(StandardCharsets.UTF_8);
            File dir = file.getParentFile();
            File tmp = File.createTempFile("presets", ".tmp", dir);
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
                boolean ignored = tmp.delete();
            }
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public synchronized List<Preset> getPresets() {
        List<Preset> copy = new ArrayList<>();
        for (Preset p : presets) {
            copy.add(p.copy());
        }
        return copy;
    }

    public synchronized SaveResult addPreset(Preset preset) {
        if (preset == null || preset.name == null) {
            return new SaveResult(false, "INVALID PRESET");
        }
        String cleanName = sanitizeName(preset.name);
        if (cleanName.isEmpty()) {
            return new SaveResult(false, "PRESET NAME CANNOT BE BLANK");
        }
        preset.name = cleanName;

        // Overwrite if existing name matches case-insensitively
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).name.equalsIgnoreCase(cleanName)) {
                presets.set(i, preset.copy());
                save();
                return new SaveResult(true, "UPDATED PRESET: " + cleanName);
            }
        }

        if (presets.size() >= MAX_PRESETS_LIMIT) {
            return new SaveResult(false, "MAX PRESETS (" + MAX_PRESETS_LIMIT + ") REACHED");
        }

        presets.add(preset.copy());
        save();
        return new SaveResult(true, "SAVED PRESET: " + cleanName);
    }

    public synchronized boolean updatePreset(String name, Config liveConfig) {
        if (name == null || liveConfig == null) return false;
        String cleanName = sanitizeName(name);
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).name.equalsIgnoreCase(cleanName)) {
                Preset updated = Preset.fromConfig(presets.get(i).name, liveConfig);
                presets.set(i, updated);
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized boolean deletePreset(String name) {
        if (name == null) return false;
        String cleanName = sanitizeName(name);
        for (int i = 0; i < presets.size(); i++) {
            if (presets.get(i).name.equalsIgnoreCase(cleanName)) {
                presets.remove(i);
                save();
                return true;
            }
        }
        return false;
    }

    public synchronized void applyPresetToConfig(Preset preset, Config config) {
        if (preset == null || config == null) return;
        config.setSmoothing(preset.smoothing);
        config.setStability(preset.stability);
        config.setPredictionMs(preset.predictionMs);
        config.setOutputHz(preset.outputHz);
        config.setVolumeRecenter(preset.volumeRecenter);
        config.setAdaptiveColors(preset.adaptiveColors);
        config.setTiltCorrection(preset.tiltCorrection);
        config.setCompassAssist(preset.compassAssist);
        config.save();
    }
}
