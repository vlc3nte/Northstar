package com.whiff.northstar.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import com.whiff.northstar.core.Anim;
import com.whiff.northstar.core.Theme;

/**
 * Port of ui/button.lua.
 * Rounded translucent glass button with stroke, press scaling/tint feedback,
 * smooth style transitions, and live Theme binding.
 */
@SuppressLint("ViewConstructor")
public final class NorthstarButton extends View {

    private final Theme theme;
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private final float radiusPx;
    private final float strokeWidthPx;
    private final float touchMarginPx;

    private String label;
    private float[] targetFill;
    private float[] targetText;
    private final float[] rest = new float[4];
    private final float[] txt = new float[4];
    private float pressProgress = 0f;
    private boolean pressed = false;
    private Runnable onTap;

    private Anim.Tween pressTween;
    private Anim.Tween restTween;
    private final Runnable themeListener;

    public NorthstarButton(Context context, Theme theme, String label,
                           float radiusDp, float fontSizeSp,
                           float[] fill, float[] textColor, Runnable onTap) {
        super(context);
        this.theme = theme;
        this.label = label != null ? label : "";
        this.targetFill = fill != null ? fill : theme.fillOff;
        this.targetText = textColor != null ? textColor : theme.accent;
        this.onTap = onTap;

        float w = context.getResources().getDisplayMetrics().widthPixels;
        float h = context.getResources().getDisplayMetrics().heightPixels;
        float unit = Math.min(w / 390f, h / 844f);
        this.radiusPx = radiusDp * unit;
        this.strokeWidthPx = Math.max(1f, unit);
        this.touchMarginPx = 10f * unit;

        System.arraycopy(this.targetFill, 0, rest, 0, 4);
        System.arraycopy(this.targetText, 0, txt, 0, 4);

        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(strokeWidthPx);

        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(fontSizeSp * unit);

        setClickable(true);
        themeListener = this::onThemeChanged;
        theme.bind(themeListener);
    }

    private void onThemeChanged() {
        if (restTween == null) {
            System.arraycopy(targetFill, 0, rest, 0, 4);
            System.arraycopy(targetText, 0, txt, 0, 4);
        }
        applyVisuals();
    }

    private void applyVisuals() {
        float[] a = theme.accent;
        float k = 0.22f * pressProgress;
        int fillR = clampByte(rest[0] + (a[0] - rest[0]) * k);
        int fillG = clampByte(rest[1] + (a[1] - rest[1]) * k);
        int fillB = clampByte(rest[2] + (a[2] - rest[2]) * k);
        int fillA = clampByte(rest[3] + 0.22f * pressProgress);

        fillPaint.setColor(Color.argb(fillA, fillR, fillG, fillB));
        strokePaint.setColor(Theme.toColor(a, 0.72f));
        textPaint.setColor(Theme.toColor(txt, 1.0f));

        float s = 1f - 0.04f * pressProgress;
        setScaleX(s);
        setScaleY(s);
        invalidate();
    }

    private static int clampByte(float v) {
        int i = Math.round(v * 255f);
        if (i < 0) return 0;
        return Math.min(i, 255);
    }

    private void pressTo(float target) {
        if (pressTween != null) Anim.cancel(pressTween);
        final float from = pressProgress;
        long duration = target == 1f ? 90L : 220L;
        pressTween = Anim.run(duration, Anim.OUT_QUAD, e -> {
            pressProgress = from + (target - from) * e;
            applyVisuals();
        }, () -> pressTween = null);
    }

    public void setLabel(String text) {
        this.label = text != null ? text : "";
        invalidate();
    }

    public void setOnTap(Runnable onTap) {
        this.onTap = onTap;
    }

    public void setStyle(float[] fill, float[] textColor, long durationMs) {
        if (fill != null) targetFill = fill;
        if (textColor != null) targetText = textColor;

        if (restTween != null) {
            Anim.cancel(restTween);
            restTween = null;
        }

        final float[] f0 = rest.clone();
        final float[] t0 = txt.clone();

        Anim.UpdateListener blend = e -> {
            for (int i = 0; i < 4; i++) {
                rest[i] = f0[i] + (targetFill[i] - f0[i]) * e;
                txt[i] = t0[i] + (targetText[i] - t0[i]) * e;
            }
            applyVisuals();
        };

        if (durationMs <= 0L) {
            blend.onUpdate(1f);
        } else {
            restTween = Anim.run(durationMs, Anim.OUT_QUAD, blend, () -> restTween = null);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float half = strokeWidthPx * 0.5f;
        rect.set(half, half, getWidth() - half, getHeight() - half);
        canvas.drawRoundRect(rect, radiusPx, radiusPx, fillPaint);
        canvas.drawRoundRect(rect, radiusPx, radiusPx, strokePaint);

        Paint.FontMetrics fm = textPaint.getFontMetrics();
        float textY = getHeight() * 0.5f - (fm.ascent + fm.descent) * 0.5f;
        canvas.drawText(label, getWidth() * 0.5f, textY, textPaint);
    }

    private boolean isInside(float x, float y) {
        return x >= -touchMarginPx && x <= getWidth() + touchMarginPx
                && y >= -touchMarginPx && y <= getHeight() + touchMarginPx;
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                pressed = true;
                pressTo(1f);
                return true;
            case MotionEvent.ACTION_MOVE:
                boolean inside = isInside(event.getX(), event.getY());
                if (inside && !pressed) {
                    pressed = true;
                    pressTo(1f);
                } else if (!inside && pressed) {
                    pressed = false;
                    pressTo(0f);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean fire = (event.getActionMasked() == MotionEvent.ACTION_UP) && pressed;
                pressed = false;
                pressTo(0f);
                if (fire && onTap != null) {
                    onTap.run();
                }
                return true;
            default:
                return super.onTouchEvent(event);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        theme.unbind(themeListener);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        // Safe idempotent re-bind if view is re-attached.
        theme.unbind(themeListener);
        theme.bind(themeListener);
    }
}
