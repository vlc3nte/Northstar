package com.whiff.northstar.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import com.whiff.northstar.core.Theme;

/**
 * Port of the custom slider helper in ui/settings.lua.
 */
@SuppressLint("ViewConstructor")
public final class NorthstarSlider extends View {

    public interface ValueListener {
        void onValue(double value);
    }

    private final Theme theme;
    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint knobStrokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF trackRect = new RectF();
    private final RectF fillRect = new RectF();

    private final float trackHeightPx;
    private final float trackRadiusPx;
    private final float knobRadiusPx;
    private final float knobStrokePx;
    private final float horizontalPadPx;

    private final double minValue;
    private final double maxValue;
    private double value;
    private ValueListener onChange;
    private ValueListener onRelease;
    private final Runnable themeListener;

    public NorthstarSlider(Context context, Theme theme, double initial,
                           ValueListener onChange, ValueListener onRelease) {
        this(context, theme, 0.0, 100.0, initial, onChange, onRelease);
    }

    public NorthstarSlider(Context context, Theme theme, double min, double max, double initial,
                           ValueListener onChange, ValueListener onRelease) {
        super(context);
        this.theme = theme;
        this.minValue = min;
        this.maxValue = max > min ? max : min + 1.0;
        this.value = clamp(initial);
        this.onChange = onChange;
        this.onRelease = onRelease;

        float w = context.getResources().getDisplayMetrics().widthPixels;
        float h = context.getResources().getDisplayMetrics().heightPixels;
        float unit = Math.min(w / 390f, h / 844f);
        this.trackHeightPx = 6f * unit;
        this.trackRadiusPx = 3f * unit;
        this.knobRadiusPx = 12f * unit;
        this.knobStrokePx = 2f * unit;
        this.horizontalPadPx = knobRadiusPx + knobStrokePx;

        trackPaint.setStyle(Paint.Style.FILL);
        fillPaint.setStyle(Paint.Style.FILL);
        knobFillPaint.setStyle(Paint.Style.FILL);
        knobFillPaint.setColor(Color.WHITE);
        knobStrokePaint.setStyle(Paint.Style.STROKE);
        knobStrokePaint.setStrokeWidth(knobStrokePx);

        themeListener = this::recolor;
        theme.bind(themeListener);
    }

    private double clamp(double v) {
        if (!Double.isFinite(v)) return minValue;
        if (v < minValue) return minValue;
        return Math.min(v, maxValue);
    }

    public void recolor() {
        trackPaint.setColor(Theme.toColor(theme.line, 0.35f));
        fillPaint.setColor(Theme.toColor(theme.accent, 1.0f));
        knobStrokePaint.setColor(Theme.toColor(theme.accent, 1.0f));
        invalidate();
    }

    public void setValue(double v) {
        this.value = clamp(v);
        invalidate();
    }

    public double getValue() {
        return value;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float cy = getHeight() * 0.5f;
        float left = horizontalPadPx;
        float right = w - horizontalPadPx;
        float span = Math.max(1f, right - left);
        double fraction = (value - minValue) / (maxValue - minValue);
        float knobX = left + (float) (span * fraction);

        trackRect.set(left, cy - trackHeightPx * 0.5f, right, cy + trackHeightPx * 0.5f);
        canvas.drawRoundRect(trackRect, trackRadiusPx, trackRadiusPx, trackPaint);

        fillRect.set(left, cy - trackHeightPx * 0.5f, Math.max(left + 1f, knobX), cy + trackHeightPx * 0.5f);
        canvas.drawRoundRect(fillRect, trackRadiusPx, trackRadiusPx, fillPaint);

        canvas.drawCircle(knobX, cy, knobRadiusPx, knobFillPaint);
        canvas.drawCircle(knobX, cy, knobRadiusPx, knobStrokePaint);
    }

    private double valueFromX(float x) {
        float left = horizontalPadPx;
        float span = Math.max(1f, getWidth() - 2f * horizontalPadPx);
        return clamp(minValue + (x - left) / span * (maxValue - minValue));
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                value = valueFromX(event.getX());
                invalidate();
                if (onChange != null) onChange.onValue(value);
                return true;
            case MotionEvent.ACTION_MOVE:
                value = valueFromX(event.getX());
                invalidate();
                if (onChange != null) onChange.onValue(value);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                value = valueFromX(event.getX());
                invalidate();
                if (onChange != null) onChange.onValue(value);
                if (onRelease != null) onRelease.onValue(value);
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
        theme.unbind(themeListener);
        theme.bind(themeListener);
    }
}
