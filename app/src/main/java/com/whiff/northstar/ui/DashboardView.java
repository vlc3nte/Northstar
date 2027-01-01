package com.whiff.northstar.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.whiff.northstar.assets.Backgrounds;
import com.whiff.northstar.core.Anim;
import com.whiff.northstar.core.Fusion;
import com.whiff.northstar.core.Theme;
import com.whiff.northstar.core.Tracking;

import java.util.Locale;

/**
 * Port of ui/dashboard.lua.
 * Full-bleed pre-blurred background with dark veil, adaptive HUD palette,
 * interactive circular scope (tap to open Settings), live yaw/pitch/roll readouts,
 * gyroscope/compass/Hz status lines, and Lock Screen toggle button.
 */
@SuppressLint("ViewConstructor")
public final class DashboardView extends FrameLayout {

    public interface LockListener {
        void onLockChanged(boolean locked);
    }

    private static final long TEXT_INTERVAL_MS = 100L;

    private final Theme theme;
    private final Fusion fusion;
    private final FrameLayout uiContainer;
    private final ScopeView scopeView;

    private final TextView subText;
    private final TextView yawLabel;
    private final TextView pitchLabel;
    private final TextView rollLabel;
    private final TextView yawValue;
    private final TextView pitchValue;
    private final TextView rollValue;
    private final TextView sensorStatus;
    private final TextView calibratingText;
    private final TextView compassDebugText;
    private final TextView compassInstructionText;
    private final LinearLayout compassTelemetryContainer;
    private final TextView compassTelemetryLeft;
    private final FrameLayout vContainer;
    private final TextView vTextViewOld;
    private final TextView vTextViewNew;
    private final TextView compassTelemetryRight;
    private int lastSeenVote = -999;
    private final NorthstarButton lockBtn;
    private final float unitScale;

    private boolean locked = false;
    private Boolean sensorState = null;
    private double lastGyroHz = -1.0;
    private boolean wasCalibrating = false;
    private float calProgress = 0f;
    private Anim.Tween calTween;
    private long lastCalDotMs = 0L;
    private int calDotStep = 0;
    private long lastTextMs = 0L;
    private String shownYaw = "+0.0°";
    private String shownPitch = "+0.0°";
    private String shownRoll = "+0.0°";
    private String shownCompass = "";
    private boolean revealed = false;

    private final Runnable themeListener;

    public DashboardView(Context context, Theme theme, Fusion fusion,
                         LockListener onLock, Runnable onSettings) {
        super(context);
        this.theme = theme;
        this.fusion = fusion;

        float wPx = context.getResources().getDisplayMetrics().widthPixels;
        float hPx = context.getResources().getDisplayMetrics().heightPixels;
        float d = Math.min(wPx / 390f, hPx / 844f);
        this.unitScale = d;

        // 3. UI container (fades in once background color is sampled)
        uiContainer = new FrameLayout(context);
        uiContainer.setAlpha(0f);
        addView(uiContainer, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        // Header brand
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.VERTICAL);
        header.setGravity(Gravity.CENTER_HORIZONTAL);
        LayoutParams headerLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL
        );
        headerLp.topMargin = Math.round(62f * d);
        uiContainer.addView(header, headerLp);

        TextView brand = makeText(context, "NORTHSTAR", 17f * d, Theme.toColor(Theme.WHITE));
        brand.setLetterSpacing(0.28f);
        brand.setSingleLine(true);
        brand.setAlpha(0.94f);
        header.addView(brand, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        subText = makeText(context, "HEAD TRACKER", 9f * d, Theme.toColor(theme.muted));
        subText.setSingleLine(true);
        subText.setAlpha(0.9f);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        subLp.topMargin = Math.round(6f * d);
        header.addView(subText, subLp);

        // Center column: scope + readouts + status
        LinearLayout centerCol = new LinearLayout(context);
        centerCol.setOrientation(LinearLayout.VERTICAL);
        centerCol.setGravity(Gravity.CENTER_HORIZONTAL);
        LayoutParams centerLp = new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
        );
        centerLp.bottomMargin = Math.round(10f * d);
        uiContainer.addView(centerCol, centerLp);

        float wVirtual = wPx / d;
        float radiusDp = Math.min(wVirtual * 0.34f, 138f);
        int scopeSizePx = Math.round((radiusDp + 10f) * 2f * d);

        scopeView = new ScopeView(context, theme, radiusDp, d, onSettings);
        centerCol.addView(scopeView, new LinearLayout.LayoutParams(scopeSizePx, scopeSizePx));

        // Readout row
        LinearLayout readoutRow = new LinearLayout(context);
        readoutRow.setOrientation(LinearLayout.HORIZONTAL);
        readoutRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                Math.round(290f * d),
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        rowLp.topMargin = Math.round(48f * d);
        centerCol.addView(readoutRow, rowLp);

        yawLabel = makeText(context, "YAW", 10f * d, Theme.toColor(theme.muted));
        pitchLabel = makeText(context, "PITCH", 10f * d, Theme.toColor(theme.muted));
        rollLabel = makeText(context, "ROLL", 10f * d, Theme.toColor(theme.muted));

        yawValue = makeText(context, "+0.0°", 20f * d, Theme.toColor(Theme.WHITE));
        pitchValue = makeText(context, "+0.0°", 20f * d, Theme.toColor(Theme.WHITE));
        rollValue = makeText(context, "+0.0°", 20f * d, Theme.toColor(Theme.WHITE));

        readoutRow.addView(makeReadoutCol(context, yawLabel, yawValue, d),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        readoutRow.addView(makeReadoutCol(context, pitchLabel, pitchValue, d),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        readoutRow.addView(makeReadoutCol(context, rollLabel, rollValue, d),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        sensorStatus = makeText(context, "GYROSCOPE  /  WAITING", 9f * d, Theme.toColor(theme.muted));
        LinearLayout.LayoutParams sensorLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        sensorLp.topMargin = Math.round(32f * d);
        centerCol.addView(sensorStatus, sensorLp);

        LinearLayout statusStack = new LinearLayout(context);
        statusStack.setOrientation(LinearLayout.VERTICAL);
        statusStack.setGravity(Gravity.CENTER_HORIZONTAL);
        LinearLayout.LayoutParams stackLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        stackLp.topMargin = Math.round(4f * d);
        centerCol.addView(statusStack, stackLp);

        calibratingText = makeText(context, "CALIBRATING.", 8.5f * d, Theme.toColor(theme.accent));
        calibratingText.setSingleLine(true);
        calibratingText.setAlpha(0f);
        calibratingText.setVisibility(GONE);
        LinearLayout.LayoutParams calLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        calLp.topMargin = Math.round(4f * d);
        statusStack.addView(calibratingText, calLp);

        compassDebugText = makeText(context, "COMPASS  /  OFF", 8f * d, Theme.toColor(theme.muted));
        compassDebugText.setSingleLine(true);
        compassDebugText.setTranslationX(-4.5f * d);
        LinearLayout.LayoutParams compassLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        compassLp.topMargin = Math.round(4f * d);
        statusStack.addView(compassDebugText, compassLp);

        compassInstructionText = makeText(context, "LOOK STRAIGHT AT MONITOR, THEN LEFT & RIGHT (PAUSE 1.5S EACH)", 7.5f * d, Theme.toColor(theme.muted));
        compassInstructionText.setSingleLine(true);
        compassInstructionText.setAlpha(0.85f);
        compassInstructionText.setVisibility(GONE);
        LinearLayout.LayoutParams instructLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        instructLp.topMargin = Math.round(5f * d);
        statusStack.addView(compassInstructionText, instructLp);

        compassTelemetryContainer = new LinearLayout(context);
        compassTelemetryContainer.setOrientation(LinearLayout.HORIZONTAL);
        compassTelemetryContainer.setGravity(Gravity.CENTER);
        compassTelemetryContainer.setVisibility(GONE);

        float telemSize = 7.5f * d;
        int muColor = Theme.toColor(theme.muted);

        compassTelemetryLeft = makeText(context, "S: 0.0s   V: ", telemSize, muColor);
        compassTelemetryLeft.setTypeface(Typeface.MONOSPACE);
        compassTelemetryLeft.setSingleLine(true);
        compassTelemetryLeft.setAlpha(0.8f);

        vContainer = new FrameLayout(context);
        vContainer.setClipChildren(true);
        int digitWidth = Math.round(14f * d);

        vTextViewOld = makeText(context, "0", telemSize, muColor);
        vTextViewOld.setTypeface(Typeface.MONOSPACE);
        vTextViewOld.setSingleLine(true);
        vTextViewOld.setAlpha(0f);
        vTextViewOld.setVisibility(GONE);

        vTextViewNew = makeText(context, "0", telemSize, muColor);
        vTextViewNew.setTypeface(Typeface.MONOSPACE);
        vTextViewNew.setSingleLine(true);
        vTextViewNew.setAlpha(0.8f);

        vContainer.addView(vTextViewOld, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        vContainer.addView(vTextViewNew, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));

        compassTelemetryRight = makeText(context, "   dY: +0°   dX: +0°", telemSize, muColor);
        compassTelemetryRight.setTypeface(Typeface.MONOSPACE);
        compassTelemetryRight.setSingleLine(true);
        compassTelemetryRight.setAlpha(0.8f);

        compassTelemetryContainer.addView(compassTelemetryLeft);
        compassTelemetryContainer.addView(vContainer, new LinearLayout.LayoutParams(digitWidth, ViewGroup.LayoutParams.WRAP_CONTENT));
        compassTelemetryContainer.addView(compassTelemetryRight);

        LinearLayout.LayoutParams telemLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        telemLp.topMargin = Math.round(3f * d);
        statusStack.addView(compassTelemetryContainer, telemLp);

        // Lock Sensor button at bottom
        lockBtn = new NorthstarButton(
                context, theme, "LOCK SENSOR", 18f, 13f,
                theme.fillOff, theme.accent,
                null
        );
        lockBtn.setOnTap(() -> {
            locked = !locked;
            lockBtn.setLabel(locked ? "SENSOR LOCKED" : "LOCK SENSOR");
            lockBtn.setStyle(
                    locked ? theme.fillOn : theme.fillOff,
                    locked ? Theme.WHITE : theme.accent,
                    240L
            );
            if (onLock != null) {
                onLock.onLockChanged(locked);
            }
        });
        LayoutParams lockLp = new LayoutParams(Math.round(230f * d), Math.round(54f * d),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lockLp.bottomMargin = Math.round(52f * d);
        uiContainer.addView(lockBtn, lockLp);

        themeListener = this::applyTheme;
        theme.bind(themeListener);

        postDelayed(this::reveal, 60L);
    }

    public void applyContentInsets(int left, int top, int right, int bottom) {
        uiContainer.setPadding(left, top, right, bottom);
    }

    private static TextView makeText(Context context, String text, float sizePx, int color) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx);
        tv.setGravity(Gravity.CENTER);
        return tv;
    }

    private static LinearLayout makeReadoutCol(Context context, TextView label,
                                               TextView value, float d) {
        LinearLayout col = new LinearLayout(context);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(label);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        vLp.topMargin = Math.round(6f * d);
        col.addView(value, vLp);
        return col;
    }

    private void reveal() {
        if (revealed) return;
        revealed = true;
        Anim.run(400L, Anim.OUT_QUAD, uiContainer::setAlpha);
    }

    private void applyTheme() {
        int mu = Theme.toColor(theme.muted, 1.0f);
        int ac = Theme.toColor(theme.accent, 1.0f);
        subText.setTextColor(mu);
        yawLabel.setTextColor(mu);
        pitchLabel.setTextColor(mu);
        rollLabel.setTextColor(mu);
        calibratingText.setTextColor(ac);
        compassInstructionText.setTextColor(mu);
        compassTelemetryLeft.setTextColor(mu);
        compassTelemetryRight.setTextColor(mu);
        vTextViewOld.setTextColor(mu);
        vTextViewNew.setTextColor(mu);
        if (Boolean.TRUE.equals(sensorState)) {
            sensorStatus.setTextColor(ac);
        } else {
            sensorStatus.setTextColor(mu);
        }
        if (fusion != null) {
            String cs = fusion.getCompassState();
            String displayState = "ok".equalsIgnoreCase(cs) || "active".equalsIgnoreCase(cs) || "ready".equalsIgnoreCase(cs) ? "ACTIVE" : cs.toUpperCase(Locale.US);
            String fullText = "COMPASS  /  " + displayState;
            compassDebugText.setText(fullText);
            if ("ok".equalsIgnoreCase(cs) || "active".equalsIgnoreCase(cs) || "ready".equalsIgnoreCase(cs)) {
                compassDebugText.setTextColor(ac);
            } else if ("interference".equalsIgnoreCase(cs) || "no signal".equalsIgnoreCase(cs)) {
                compassDebugText.setTextColor(Theme.toColor(Theme.RED));
            } else {
                compassDebugText.setTextColor(mu);
            }
            shownCompass = fullText;
        }
        scopeView.invalidate();
    }

    private void applySensorStyle(double gyroHz) {
        if (Boolean.TRUE.equals(sensorState)) {
            String hzStr = gyroHz > 0.0 ? String.format(Locale.US, "  (%d Hz)", Math.round(gyroHz)) : "";
            sensorStatus.setText("GYROSCOPE  /  ACTIVE" + hzStr);
            sensorStatus.setTextColor(Theme.toColor(theme.accent, 1.0f));
        } else {
            sensorStatus.setText("GYROSCOPE  /  WAITING");
            sensorStatus.setTextColor(Theme.toColor(theme.muted, 1.0f));
        }
    }

    public void update(Tracking.Pose pose, boolean sensorOk, double gyroHz) {
        double yaw = pose.yaw;
        double pitch = pose.pitch;
        double roll = pose.roll;

        long now = SystemClock.uptimeMillis();
        boolean isCal = fusion.isCalibrating();
        if (isCal != wasCalibrating) {
            wasCalibrating = isCal;
            if (isCal) {
                calDotStep = 0;
                lastCalDotMs = now;
                calibratingText.setText("CALIBRATING.");
                calibratingText.setVisibility(VISIBLE);
            }
            if (calTween != null) Anim.cancel(calTween);
            final float start = calProgress;
            final float target = isCal ? 1f : 0f;
            calTween = Anim.run(260L, Anim.OUT_CUBIC, e -> {
                calProgress = start + (target - start) * e;
                calibratingText.setAlpha(calProgress);
            }, () -> {
                calTween = null;
                if (!wasCalibrating) {
                    calibratingText.setVisibility(GONE);
                }
            });
        }
        if (isCal && now - lastCalDotMs >= 320L) {
            lastCalDotMs = now;
            calDotStep = (calDotStep + 1) % 3;
            if (calDotStep == 0) {
                calibratingText.setText("CALIBRATING.");
            } else if (calDotStep == 1) {
                calibratingText.setText("CALIBRATING..");
            } else {
                calibratingText.setText("CALIBRATING...");
            }
        }

        if (now - lastTextMs >= TEXT_INTERVAL_MS) {
            lastTextMs = now;
            String sy = String.format(Locale.US, "%+.1f°", yaw);
            String sp = String.format(Locale.US, "%+.1f°", pitch);
            String sr = String.format(Locale.US, "%+.1f°", roll);
            if (!sy.equals(shownYaw)) {
                yawValue.setText(sy);
                shownYaw = sy;
            }
            if (!sp.equals(shownPitch)) {
                pitchValue.setText(sp);
                shownPitch = sp;
            }
            if (!sr.equals(shownRoll)) {
                rollValue.setText(sr);
                shownRoll = sr;
            }

            String cs = fusion.getCompassState();
            int muColor = Theme.toColor(theme.muted, 1.0f);
            int acColor = Theme.toColor(theme.accent, 1.0f);

            String displayState = "ok".equalsIgnoreCase(cs) || "active".equalsIgnoreCase(cs) || "ready".equalsIgnoreCase(cs) ? "ACTIVE" : cs.toUpperCase(Locale.US);
            String fullText = "COMPASS  /  " + displayState;

            if (!fullText.equals(shownCompass)) {
                compassDebugText.setText(fullText);
                if ("ok".equalsIgnoreCase(cs) || "active".equalsIgnoreCase(cs) || "ready".equalsIgnoreCase(cs)) {
                    compassDebugText.setTextColor(acColor);
                } else if ("interference".equalsIgnoreCase(cs) || "no signal".equalsIgnoreCase(cs)) {
                    compassDebugText.setTextColor(Theme.toColor(Theme.RED));
                } else {
                    compassDebugText.setTextColor(muColor);
                }
                shownCompass = fullText;
            }

            if ("learning".equalsIgnoreCase(cs)) {
                if (compassInstructionText.getVisibility() != VISIBLE) {
                    compassInstructionText.setVisibility(VISIBLE);
                    compassInstructionText.setText("LOOK STRAIGHT AT MONITOR, THEN LEFT & RIGHT (PAUSE 1.5S EACH)");
                }
                if (compassTelemetryContainer.getVisibility() != VISIBLE) {
                    compassTelemetryContainer.setVisibility(VISIBLE);
                }
                Fusion.CompassDebug dbg = fusion.getCompassDebug();
                String leftTelem = String.format(Locale.US, "S: %.1fs   V: ", dbg.stillTime);
                compassTelemetryLeft.setText(leftTelem);

                int newVote = dbg.votes;
                if (lastSeenVote == -999) {
                    lastSeenVote = newVote;
                    vTextViewNew.setText(String.valueOf(newVote));
                    vTextViewNew.setTranslationY(0f);
                    vTextViewNew.setAlpha(0.8f);
                    vTextViewOld.setVisibility(GONE);
                } else if (newVote != lastSeenVote) {
                    int oldV = lastSeenVote;
                    lastSeenVote = newVote;

                    vTextViewOld.setText(String.valueOf(oldV));
                    vTextViewOld.setTranslationY(0f);
                    vTextViewOld.setAlpha(0.8f);
                    vTextViewOld.setVisibility(VISIBLE);

                    vTextViewNew.setText(String.valueOf(newVote));
                    float h = vContainer.getHeight();
                    if (h == 0) h = vTextViewNew.getMeasuredHeight() > 0 ? vTextViewNew.getMeasuredHeight() : Math.round(14f * unitScale);

                    vTextViewNew.setTranslationY(-h);
                    vTextViewNew.setAlpha(0f);
                    vTextViewNew.setVisibility(VISIBLE);

                    vTextViewNew.animate().cancel();
                    vTextViewOld.animate().cancel();

                    android.view.animation.DecelerateInterpolator interpolator = new android.view.animation.DecelerateInterpolator(1.5f);

                    vTextViewNew.animate()
                            .translationY(0f)
                            .alpha(0.8f)
                            .setDuration(180L)
                            .setInterpolator(interpolator)
                            .start();

                    vTextViewOld.animate()
                            .translationY(h)
                            .alpha(0f)
                            .setDuration(180L)
                            .setInterpolator(interpolator)
                            .withEndAction(() -> vTextViewOld.setVisibility(GONE))
                            .start();
                }

                String rightTelem = String.format(Locale.US, "   dY: %+.0f°   dX: %+.0f°", dbg.dy, dbg.dh);
                compassTelemetryRight.setText(rightTelem);
            } else {
                if (compassInstructionText.getVisibility() != GONE) {
                    compassInstructionText.setVisibility(GONE);
                    lastSeenVote = -999;
                }
                if (compassTelemetryContainer.getVisibility() != GONE) {
                    compassTelemetryContainer.setVisibility(GONE);
                    lastSeenVote = -999;
                }
            }
        }

        scopeView.setPose(yaw, pitch, roll);

        if (sensorState == null || sensorOk != sensorState || Math.abs(gyroHz - lastGyroHz) >= 1.0) {
            sensorState = sensorOk;
            lastGyroHz = gyroHz;
            applySensorStyle(gyroHz);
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

    private static final class ScopeView extends View {
        private final Theme theme;
        private final float radiusPx;
        private final float density;
        private final Runnable onTap;

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF horizonRect = new RectF();

        private double yaw = 0.0;
        private double pitch = 0.0;
        private double roll = 0.0;

        ScopeView(Context context, Theme theme, float radiusDp, float unitPx, Runnable onTap) {
            super(context);
            this.theme = theme;
            this.density = unitPx;
            this.radiusPx = radiusDp * unitPx;
            this.onTap = onTap;
            setClickable(true);
        }

        void setPose(double yaw, double pitch, double roll) {
            this.yaw = yaw;
            this.pitch = pitch;
            this.roll = roll;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float cx = getWidth() * 0.5f;
            float cy = getHeight() * 0.5f;
            float r = radiusPx;

            // Outer ring
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(Math.round(0.08f * 255f), 0, 0, 0));
            canvas.drawCircle(cx, cy, r + 8f * density, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1f, density));
            paint.setColor(Theme.toColor(theme.accent, 0.34f));
            canvas.drawCircle(cx, cy, r + 8f * density, paint);

            // Main scope circle
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.toColor(theme.fillOff));
            canvas.drawCircle(cx, cy, r, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f * density);
            paint.setColor(Theme.toColor(theme.accent, 1.0f));
            canvas.drawCircle(cx, cy, r, paint);

            // Inner ring
            paint.setStrokeWidth(Math.max(1f, density));
            paint.setColor(Theme.toColor(theme.line, 0.34f));
            canvas.drawCircle(cx, cy, r * 0.66f, paint);

            // Crosshairs
            paint.setColor(Theme.toColor(theme.line, 0.45f));
            float halfCross = r * 0.78f;
            canvas.drawLine(cx - halfCross, cy, cx + halfCross, cy, paint);
            canvas.drawLine(cx, cy - halfCross, cx, cy + halfCross, paint);

            // Roll horizon bar (centered pivot)
            canvas.save();
            canvas.rotate((float) -roll, cx, cy);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Theme.toColor(theme.accent, 1.0f));
            float hw = r * 0.48f;
            float hh = 1.5f * density;
            horizonRect.set(cx - hw, cy - hh, cx + hw, cy + hh);
            canvas.drawRoundRect(horizonRect, hh, hh, paint);
            canvas.restore();

            // Yaw/Pitch marker dot
            float maxOffset = r * 0.48f;
            float dx = (float) Math.max(-maxOffset, Math.min(maxOffset, yaw * 1.15 * density));
            float dy = (float) Math.max(-maxOffset, Math.min(maxOffset, pitch * 1.15 * density));
            float mx = cx + dx;
            float my = cy - dy;
            float dotR = 6f * density;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(mx, my, dotR, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f * density);
            paint.setColor(Theme.toColor(theme.accent, 1.0f));
            canvas.drawCircle(mx, my, dotR, paint);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = event.getX() - getWidth() * 0.5f;
                float dy = event.getY() - getHeight() * 0.5f;
                if (dx * dx + dy * dy <= radiusPx * radiusPx && onTap != null) {
                    onTap.run();
                    return true;
                }
            } else if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                float dx = event.getX() - getWidth() * 0.5f;
                float dy = event.getY() - getHeight() * 0.5f;
                return dx * dx + dy * dy <= radiusPx * radiusPx;
            }
            return super.onTouchEvent(event);
        }
    }
}
