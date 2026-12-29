package com.whiff.northstar.core;

import android.graphics.Color;

import java.util.ArrayList;
import java.util.List;

/**
 * Port of core/theme.lua.
 * Central color palette with adaptive HSV extraction from the active background.
 * Color arrays hold normalized float RGBA components in [0, 1].
 */
public final class Theme {

    // 0 = same hue as background, 180 = complementary hue
    private static final float HUE_SHIFT = 0f;

    public static final float[] WHITE = {0.91f, 0.96f, 1.00f, 1.0f};
    public static final float[] RED = {1.00f, 0.40f, 0.36f, 1.0f};

    private static final float[] DEF_ACCENT = {0.24f, 0.91f, 0.78f, 1.0f};
    private static final float[] DEF_MUTED = {0.52f, 0.66f, 0.76f, 1.0f};
    private static final float[] DEF_LINE = {0.52f, 0.75f, 0.79f, 1.0f};
    private static final float[] DEF_FILL_OFF = {0.015f, 0.045f, 0.06f, 0.34f};
    private static final float[] DEF_FILL_ON = {0.045f, 0.18f, 0.15f, 0.34f};

    public final float[] accent = DEF_ACCENT.clone();
    public final float[] muted = DEF_MUTED.clone();
    public final float[] line = DEF_LINE.clone();
    public final float[] fillOff = DEF_FILL_OFF.clone();
    public final float[] fillOn = DEF_FILL_ON.clone();

    private final List<Runnable> listeners = new ArrayList<>();
    private boolean adaptive = true;
    private float[] lastBg = null;
    private Anim.Tween tween = null;

    private static final class Palette {
        final float[] accent;
        final float[] muted;
        final float[] line;
        final float[] fillOff;
        final float[] fillOn;

        Palette(float[] accent, float[] muted, float[] line, float[] fillOff, float[] fillOn) {
            this.accent = accent;
            this.muted = muted;
            this.line = line;
            this.fillOff = fillOff;
            this.fillOn = fillOn;
        }
    }

    private static final Palette DEFAULTS = new Palette(
            DEF_ACCENT, DEF_MUTED, DEF_LINE, DEF_FILL_OFF, DEF_FILL_ON
    );

    public static int toColor(float[] rgba) {
        return Color.argb(
                clampByte(rgba[3]),
                clampByte(rgba[0]),
                clampByte(rgba[1]),
                clampByte(rgba[2])
        );
    }

    public static int toColor(float[] rgba, float alphaOverride) {
        return Color.argb(
                clampByte(alphaOverride),
                clampByte(rgba[0]),
                clampByte(rgba[1]),
                clampByte(rgba[2])
        );
    }

    private static int clampByte(float v) {
        int i = Math.round(v * 255f);
        if (i < 0) return 0;
        if (i > 255) return 255;
        return i;
    }

    public void bind(Runnable listener) {
        listeners.add(listener);
        listener.run();
    }

    public void unbind(Runnable listener) {
        listeners.remove(listener);
    }

    private void notifyListeners() {
        for (int i = 0; i < listeners.size(); i++) {
            listeners.get(i).run();
        }
    }

    private static float[] rgbToHsv(float r, float g, float b) {
        float mx = Math.max(r, Math.max(g, b));
        float mn = Math.min(r, Math.min(g, b));
        float d = mx - mn;
        float h = 0f;
        if (d > 0f) {
            if (mx == r) {
                h = ((g - b) / d) % 6f;
                if (h < 0f) h += 6f;
            } else if (mx == g) {
                h = (b - r) / d + 2f;
            } else {
                h = (r - g) / d + 4f;
            }
            h *= 60f;
        }
        float s = (mx == 0f) ? 0f : d / mx;
        return new float[]{h, s, mx};
    }

    private static float[] col(float h, float s, float v, float a) {
        float hh = h % 360f;
        if (hh < 0f) hh += 360f;
        hh /= 60f;
        float c = v * s;
        float x = c * (1f - Math.abs(hh % 2f - 1f));
        float m = v - c;
        float r, g, b;
        if (hh < 1f) { r = c; g = x; b = 0f; }
        else if (hh < 2f) { r = x; g = c; b = 0f; }
        else if (hh < 3f) { r = 0f; g = c; b = x; }
        else if (hh < 4f) { r = 0f; g = x; b = c; }
        else if (hh < 5f) { r = x; g = 0f; b = c; }
        else { r = c; g = 0f; b = x; }
        return new float[]{r + m, g + m, b + m, a};
    }

    private Palette computeTarget() {
        if (!adaptive || lastBg == null) {
            return DEFAULTS;
        }
        float[] hsv = rgbToHsv(lastBg[0], lastBg[1], lastBg[2]);
        if (hsv[1] < 0.10f || hsv[2] < 0.08f) {
            return DEFAULTS;
        }
        float h = hsv[0] + HUE_SHIFT;
        return new Palette(
                col(h, 0.70f, 0.95f, 1.0f),
                col(h, 0.28f, 0.80f, 1.0f),
                col(h, 0.30f, 0.82f, 1.0f),
                col(h, 0.75f, 0.06f, 0.34f),
                col(h, 0.75f, 0.18f, 0.34f)
        );
    }

    private static void copy(float[] dst, float[] src) {
        System.arraycopy(src, 0, dst, 0, 4);
    }

    private static void lerp(float[] dst, float[] from, float[] to, float e) {
        for (int i = 0; i < 4; i++) {
            dst[i] = from[i] + (to[i] - from[i]) * e;
        }
    }

    private void refresh(long durationMs) {
        Palette target = computeTarget();

        if (tween != null) {
            Anim.cancel(tween);
            tween = null;
        }

        if (durationMs <= 0L) {
            copy(accent, target.accent);
            copy(muted, target.muted);
            copy(line, target.line);
            copy(fillOff, target.fillOff);
            copy(fillOn, target.fillOn);
            notifyListeners();
            return;
        }

        final float[] fAccent = accent.clone();
        final float[] fMuted = muted.clone();
        final float[] fLine = line.clone();
        final float[] fFillOff = fillOff.clone();
        final float[] fFillOn = fillOn.clone();

        tween = Anim.run(durationMs, Anim.IN_OUT_QUAD, e -> {
            lerp(accent, fAccent, target.accent, e);
            lerp(muted, fMuted, target.muted, e);
            lerp(line, fLine, target.line, e);
            lerp(fillOff, fFillOff, target.fillOff, e);
            lerp(fillOn, fFillOn, target.fillOn, e);
            notifyListeners();
        }, () -> tween = null);
    }

    public void tintFromBackground(float r, float g, float b, long durationMs) {
        lastBg = new float[]{r, g, b};
        refresh(durationMs);
    }

    public void setAdaptive(boolean on, long durationMs) {
        adaptive = on;
        refresh(durationMs);
    }

    public boolean isAdaptive() {
        return adaptive;
    }
}
