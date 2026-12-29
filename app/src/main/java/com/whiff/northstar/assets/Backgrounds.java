package com.whiff.northstar.assets;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;

import java.io.InputStream;
import java.util.Random;

/**
 * Port of assets/backgrounds.lua.
 * Lists bundled pre-blurred background images in app/src/main/assets/backgrounds/
 * and computes their average RGB for adaptive UI theming.
 */
public final class Backgrounds {

    public static final String[] LIST = {
            "backgrounds/theyrecomingHELPUS.png",
            "backgrounds/andhesacrificesHISDICKKKKKK.png",
            "backgrounds/youlostsomanybabiesweshouldcallyoumisscarriage.png",
            "backgrounds/miragebaguette.png",
            "backgrounds/draken.png",
            "backgrounds/idk.png",
            "backgrounds/hind.png"
    };

    private static final float[] SAMPLE_X = {0.15f, 0.50f, 0.85f};
    private static final float[] SAMPLE_Y = {0.10f, 0.30f, 0.50f, 0.70f, 0.90f};

    private Backgrounds() {}

    public static Bitmap loadRandom(Context context) {
        if (LIST.length == 0) return null;
        String path = LIST[new Random().nextInt(LIST.length)];
        try (InputStream is = context.getAssets().open(path)) {
            return BitmapFactory.decodeStream(is);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Samples the same 3x5 grid used by ui/dashboard.lua and returns normalized {r, g, b}.
     */
    public static float[] sampleAverageRgb(Bitmap bitmap) {
        if (bitmap == null || bitmap.getWidth() <= 0 || bitmap.getHeight() <= 0) {
            return null;
        }
        int w = bitmap.getWidth();
        int h = bitmap.getHeight();
        float sr = 0f, sg = 0f, sb = 0f;
        int n = 0;

        for (float fx : SAMPLE_X) {
            int px = Math.min(w - 1, Math.max(0, Math.round(w * fx)));
            for (float fy : SAMPLE_Y) {
                int py = Math.min(h - 1, Math.max(0, Math.round(h * fy)));
                int color = bitmap.getPixel(px, py);
                sr += Color.red(color) / 255f;
                sg += Color.green(color) / 255f;
                sb += Color.blue(color) / 255f;
                n++;
            }
        }
        if (n == 0) return null;
        return new float[]{sr / n, sg / n, sb / n};
    }
}
