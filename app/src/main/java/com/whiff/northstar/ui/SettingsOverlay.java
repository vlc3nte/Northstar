package com.whiff.northstar.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.whiff.northstar.core.Anim;
import com.whiff.northstar.core.Config;
import com.whiff.northstar.core.Fusion;
import com.whiff.northstar.core.Network;
import com.whiff.northstar.core.Theme;

import java.util.Locale;

/**
 * Port of ui/settings.lua.
 * Dark dimmed settings panel with fade + vertical slide animation,
 * IPv4/UDP port fields with live filtering and validation,
 * smoothing & stability sliders, toggle switches, gyro calibration, and status line.
 */
@SuppressLint("ViewConstructor")
public final class SettingsOverlay extends FrameLayout {

    public interface NetworkChangeListener {
        void onNetworkChange(String ip, int port);
    }

    public interface CompassChangeListener {
        void onCompassChange(boolean enabled);
    }

    public interface OutputHzChangeListener {
        void onOutputHzChange(int hz);
    }

    private static final float SLIDE_DP = 22f;
    private static final int HINT_COLOR = Color.argb(120, 185, 190, 198);
    private static final String IP_HINT = "Insert IP address";
    private static final String PORT_HINT = "Insert UDP port";
    private static final String CAL_HINT = "Keep the phone still for 2 seconds to calibrate";
    private static final String COMPASS_LEARN_HINT =
            "COMPASS  /  LEARNING  /  LOOK LEFT AND RIGHT, PAUSE 3 S EACH";

    private final Config config;
    private final Theme theme;
    private final Fusion fusion;
    private final NetworkChangeListener onNetworkChange;
    private final CompassChangeListener onCompassChange;
    private final OutputHzChangeListener onOutputHzChange;

    private final float density;
    private final float slidePx;
    private final FrameLayout panelWrapper;

    private final TextView ipLabel;
    private final TextView portLabel;
    private final EditText ipField;
    private final EditText portField;
    private final GradientDrawable ipBg;
    private final GradientDrawable portBg;

    private final TextView smoothLabel;
    private final TextView smoothValue;
    private final NorthstarSlider smoothSlider;

    private final TextView stabLabel;
    private final TextView stabValue;
    private final NorthstarSlider stabSlider;

    private final TextView hzLabel;
    private final TextView hzValue;
    private final NorthstarSlider hzSlider;

    private final TextView hintText;
    private final TextView statusText;
    private float[] statusColor = Theme.RED;
    private Anim.Tween statusTween;

    private final NorthstarButton volumeBtn;
    private final NorthstarButton adaptiveBtn;
    private final NorthstarButton tiltBtn;
    private final NorthstarButton compassBtn;

    private boolean open = false;
    private Anim.Tween tween;
    private final Runnable themeListener;

    @SuppressLint("ClickableViewAccessibility")
    public SettingsOverlay(Context context, Config config, Theme theme, Fusion fusion,
                           NetworkChangeListener onNetworkChange,
                           CompassChangeListener onCompassChange,
                           OutputHzChangeListener onOutputHzChange) {
        super(context);
        this.config = config;
        this.theme = theme;
        this.fusion = fusion;
        this.onNetworkChange = onNetworkChange;
        this.onCompassChange = onCompassChange;
        this.onOutputHzChange = onOutputHzChange;
        float wPx = context.getResources().getDisplayMetrics().widthPixels;
        float hPx = context.getResources().getDisplayMetrics().heightPixels;
        this.density = Math.min(wPx / 390f, hPx / 844f);
        this.slidePx = SLIDE_DP * density;
        this.statusColor = theme.muted;

        setVisibility(GONE);
        setAlpha(0f);

        // Dark backdrop that blocks touches and hides the keyboard
        setBackgroundColor(Color.argb(
                Math.round(0.92f * 255f),
                Math.round(0.005f * 255f),
                Math.round(0.018f * 255f),
                Math.round(0.028f * 255f)
        ));
        setClickable(true);
        setFocusable(true);
        setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                hideKeyboard();
                commitNetworkFields();
            }
            return true;
        });

        panelWrapper = new FrameLayout(context);
        panelWrapper.setTranslationY(slidePx);
        addView(panelWrapper, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        panelWrapper.addView(scroll, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        LinearLayout outer = new LinearLayout(context);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setGravity(Gravity.CENTER_HORIZONTAL);
        int padH = dp(24);
        outer.setPadding(padH, dp(36), padH, dp(40));
        scroll.addView(outer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        int widthPx = context.getResources().getDisplayMetrics().widthPixels;
        int panelWidth = Math.min(widthPx - dp(48), dp(340));

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        outer.addView(panel, new LinearLayout.LayoutParams(
                panelWidth, ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        // Title
        TextView title = makeText(context, "S E T T I N G S", 17f, Theme.toColor(Theme.WHITE));
        title.setAlpha(0.94f);
        panel.addView(title);

        // IP & Port row
        LinearLayout netLabels = new LinearLayout(context);
        netLabels.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams netLabelsLp = matchWrap();
        netLabelsLp.topMargin = dp(28);
        panel.addView(netLabels, netLabelsLp);

        int gap = dp(12);
        int ipW = (int) Math.floor((panelWidth - gap) * 0.56);
        int portW = panelWidth - ipW - gap;

        ipLabel = makeText(context, "DESTINATION IP", 10f, Theme.toColor(theme.muted));
        ipLabel.setGravity(Gravity.START);
        ipLabel.setPadding(dp(4), 0, 0, 0);
        LinearLayout.LayoutParams ipLabelLp = new LinearLayout.LayoutParams(ipW, ViewGroup.LayoutParams.WRAP_CONTENT);
        netLabels.addView(ipLabel, ipLabelLp);

        portLabel = makeText(context, "UDP PORT", 10f, Theme.toColor(theme.muted));
        portLabel.setGravity(Gravity.START);
        portLabel.setPadding(dp(4), 0, 0, 0);
        LinearLayout.LayoutParams portLabelLp = new LinearLayout.LayoutParams(portW, ViewGroup.LayoutParams.WRAP_CONTENT);
        portLabelLp.leftMargin = gap;
        netLabels.addView(portLabel, portLabelLp);

        LinearLayout fieldsRow = new LinearLayout(context);
        fieldsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams fieldsRowLp = matchWrap();
        fieldsRowLp.topMargin = dp(8);
        panel.addView(fieldsRow, fieldsRowLp);

        ipBg = makeFieldBackground();
        ipField = makeEditText(context, IP_HINT, false, ipBg);
        fieldsRow.addView(ipField, new LinearLayout.LayoutParams(ipW, dp(42)));

        portBg = makeFieldBackground();
        portField = makeEditText(context, PORT_HINT, true, portBg);
        LinearLayout.LayoutParams portFieldLp = new LinearLayout.LayoutParams(portW, dp(42));
        portFieldLp.leftMargin = gap;
        fieldsRow.addView(portField, portFieldLp);

        // Smoothing slider
        LinearLayout smoothHeader = new LinearLayout(context);
        smoothHeader.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams smoothHeaderLp = matchWrap();
        smoothHeaderLp.topMargin = dp(26);
        panel.addView(smoothHeader, smoothHeaderLp);

        smoothLabel = makeText(context, "SMOOTHING", 11f, Theme.toColor(theme.muted));
        smoothLabel.setGravity(Gravity.START);
        smoothHeader.addView(smoothLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        smoothValue = makeText(context, "80%", 11f, Theme.toColor(Theme.WHITE));
        smoothValue.setGravity(Gravity.END);
        smoothHeader.addView(smoothValue, wrapWrap());

        smoothSlider = new NorthstarSlider(
                context, theme, Config.DEFAULT_SMOOTHING,
                v -> {
                    fusion.setSmoothing(v);
                    smoothValue.setText(String.format(Locale.US, "%d%%", Math.round(v)));
                },
                v -> {
                    config.setSmoothing(v);
                    config.save();
                }
        );
        LinearLayout.LayoutParams sliderLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
        );
        panel.addView(smoothSlider, sliderLp);

        // Stability slider
        LinearLayout stabHeader = new LinearLayout(context);
        stabHeader.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams stabHeaderLp = matchWrap();
        stabHeaderLp.topMargin = dp(12);
        panel.addView(stabHeader, stabHeaderLp);

        stabLabel = makeText(context, "STABILITY", 11f, Theme.toColor(theme.muted));
        stabLabel.setGravity(Gravity.START);
        stabHeader.addView(stabLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        stabValue = makeText(context, "50%", 11f, Theme.toColor(Theme.WHITE));
        stabValue.setGravity(Gravity.END);
        stabHeader.addView(stabValue, wrapWrap());

        stabSlider = new NorthstarSlider(
                context, theme, Config.DEFAULT_STABILITY,
                v -> {
                    fusion.setStability(v);
                    stabValue.setText(String.format(Locale.US, "%d%%", Math.round(v)));
                },
                v -> {
                    config.setStability(v);
                    config.save();
                }
        );
        panel.addView(stabSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
        ));

        // Output rate (Hz) slider
        LinearLayout hzHeader = new LinearLayout(context);
        hzHeader.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams hzHeaderLp = matchWrap();
        hzHeaderLp.topMargin = dp(12);
        panel.addView(hzHeader, hzHeaderLp);

        hzLabel = makeText(context, "OUTPUT RATE", 11f, Theme.toColor(theme.muted));
        hzLabel.setGravity(Gravity.START);
        hzHeader.addView(hzLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        hzValue = makeText(context, Config.DEFAULT_OUTPUT_HZ + " Hz", 11f, Theme.toColor(Theme.WHITE));
        hzValue.setGravity(Gravity.END);
        hzHeader.addView(hzValue, wrapWrap());

        hzSlider = new NorthstarSlider(
                context, theme, Config.MIN_OUTPUT_HZ, Config.MAX_OUTPUT_HZ, Config.DEFAULT_OUTPUT_HZ,
                v -> {
                    int hz = Config.clampOutputHz((int) Math.round(v));
                    hzValue.setText(String.format(Locale.US, "%d Hz", hz));
                    if (this.onOutputHzChange != null) {
                        this.onOutputHzChange.onOutputHzChange(hz);
                    }
                },
                v -> {
                    int hz = Config.clampOutputHz((int) Math.round(v));
                    config.setOutputHz(hz);
                    config.save();
                    if (this.onOutputHzChange != null) {
                        this.onOutputHzChange.onOutputHzChange(hz);
                    }
                }
        );
        panel.addView(hzSlider, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(40)
        ));

        hintText = makeText(context,
                "Stability slows tiny movements. Fast turns stay instant.",
                9f, Theme.toColor(theme.muted));
        LinearLayout.LayoutParams hintLp = matchWrap();
        hintLp.topMargin = dp(4);
        panel.addView(hintText, hintLp);

        int bh = dp(40);
        int bgap = dp(10);

        // Toggle buttons
        volumeBtn = new NorthstarButton(context, theme, "VOLUME RECENTER", 14f, 13f,
                theme.fillOff, theme.accent, null);
        volumeBtn.setOnTap(() -> {
            config.setVolumeRecenter(!config.isVolumeRecenter());
            config.save();
            refreshVolume(240L);
        });
        panel.addView(volumeBtn, buttonLp(bh, dp(22)));

        adaptiveBtn = new NorthstarButton(context, theme, "ADAPTIVE COLORS", 14f, 13f,
                theme.fillOff, theme.accent, null);
        adaptiveBtn.setOnTap(() -> {
            boolean on = !config.isAdaptiveColors();
            config.setAdaptiveColors(on);
            config.save();
            theme.setAdaptive(on, 500L);
            refreshAdaptive(240L);
        });
        panel.addView(adaptiveBtn, buttonLp(bh, bgap));

        tiltBtn = new NorthstarButton(context, theme, "TILT CORRECTION", 14f, 13f,
                theme.fillOff, theme.accent, null);
        tiltBtn.setOnTap(() -> {
            boolean on = !config.isTiltCorrection();
            config.setTiltCorrection(on);
            config.save();
            fusion.setTiltCorrection(on);
            refreshTilt(240L);
        });
        panel.addView(tiltBtn, buttonLp(bh, bgap));

        compassBtn = new NorthstarButton(context, theme, "COMPASS ASSIST", 14f, 13f,
                theme.fillOff, theme.accent, null);
        compassBtn.setOnTap(() -> {
            boolean on = !config.isCompassAssist();
            config.setCompassAssist(on);
            config.save();
            fusion.setCompassAssist(on);
            if (onCompassChange != null) onCompassChange.onCompassChange(on);
            refreshCompass(240L);
            if (on) {
                setStatus(COMPASS_LEARN_HINT, theme.muted);
            } else {
                setStatus(CAL_HINT, theme.muted);
            }
        });
        panel.addView(compassBtn, buttonLp(bh, bgap));

        // Calibrate button
        NorthstarButton calibrateBtn = new NorthstarButton(context, theme, "CALIBRATE GYRO",
                14f, 13f, theme.fillOff, theme.accent, () -> {
            if (fusion.isCalibrating()) return;
            setStatus("CALIBRATING  /  KEEP STILL", theme.accent);
            fusion.startCalibration(2.0, (ok, bx, by, bz) -> post(() -> {
                if (!ok) {
                    setStatus("CALIBRATION FAILED  /  REST THE PHONE ON A SURFACE", Theme.RED);
                    return;
                }
                config.setBias(bx, by, bz);
                config.save();
                setStatus("CALIBRATION DONE", theme.accent);
            }));
        });
        panel.addView(calibrateBtn, buttonLp(bh, bgap));

        // Status text
        statusText = makeText(context, CAL_HINT, 9f, Theme.toColor(theme.muted));
        LinearLayout.LayoutParams statusLp = matchWrap();
        statusLp.topMargin = dp(18);
        panel.addView(statusText, statusLp);

        // Close button
        NorthstarButton closeBtn = new NorthstarButton(context, theme, "CLOSE",
                18f, 13f, theme.fillOff, theme.accent, this::hide);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(dp(230), dp(50));
        closeLp.topMargin = dp(34);
        panel.addView(closeBtn, closeLp);

        themeListener = this::applyTheme;
        theme.bind(themeListener);
    }

    public void applyContentInsets(int left, int top, int right, int bottom) {
        panelWrapper.setPadding(left, top, right, bottom);
    }

    private int dp(float v) {
        return Math.round(v * density);
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
    }

    private static LinearLayout.LayoutParams wrapWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
    }

    private static LinearLayout.LayoutParams buttonLp(int heightPx, int topMarginPx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, heightPx
        );
        lp.topMargin = topMarginPx;
        return lp;
    }

    private TextView makeText(Context context, String text, float units, int color) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, units * density);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private GradientDrawable makeFieldBackground() {
        GradientDrawable gd = new GradientDrawable();
        gd.setShape(GradientDrawable.RECTANGLE);
        gd.setCornerRadius(12f * density);
        gd.setColor(Theme.toColor(theme.fillOff));
        gd.setStroke(Math.max(1, dp(1)), Theme.toColor(theme.accent, 0.45f));
        return gd;
    }

    private EditText makeEditText(Context context, String hint, boolean isPort, GradientDrawable bg) {
        EditText et = new EditText(context);
        et.setBackground(bg);
        et.setHint(hint);
        et.setHintTextColor(HINT_COLOR);
        et.setTextColor(Theme.toColor(Theme.WHITE));
        et.setTextSize(TypedValue.COMPLEX_UNIT_PX, 13f * density);
        et.setGravity(Gravity.CENTER);
        et.setSingleLine(true);
        et.setPadding(dp(8), 0, dp(8), 0);
        et.setImeOptions(isPort ? EditorInfo.IME_ACTION_DONE : EditorInfo.IME_ACTION_NEXT);
        et.setInputType(isPort ? InputType.TYPE_CLASS_NUMBER
                : (InputType.TYPE_CLASS_PHONE));

        InputFilter charFilter = (source, start, end, dest, dstart, dend) -> {
            StringBuilder clean = null;
            for (int i = start; i < end; i++) {
                char c = source.charAt(i);
                boolean allowed = Character.isDigit(c) || (!isPort && c == '.');
                if (!allowed) {
                    if (clean == null) {
                        clean = new StringBuilder(end - start);
                        clean.append(source, start, i);
                    }
                } else if (clean != null) {
                    clean.append(c);
                }
            }
            return clean != null ? clean.toString() : null;
        };
        et.setFilters(new InputFilter[]{
                charFilter,
                new InputFilter.LengthFilter(isPort ? 5 : 15)
        });

        et.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                hideKeyboard();
                commitNetworkFields();
                return true;
            }
            return false;
        });

        et.setOnFocusChangeListener((v, hasFocus) -> {
            if (!hasFocus) {
                et.post(() -> {
                    if ((ipField == null || !ipField.hasFocus()) &&
                        (portField == null || !portField.hasFocus())) {
                        commitNetworkFields();
                    }
                });
            }
        });
        return et;
    }

    private void hideKeyboard() {
        View focus = findFocus();
        if (focus != null) {
            focus.clearFocus();
        }
        InputMethodManager imm = (InputMethodManager)
                getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(getWindowToken(), 0);
        }
    }

    private void setStatus(String msg, float[] color) {
        statusText.setText(msg);
        statusColor = color != null ? color : theme.muted;
        statusText.setTextColor(Theme.toColor(statusColor, 1.0f));
        if (statusTween != null) Anim.cancel(statusTween);
        statusTween = Anim.run(220L, Anim.OUT_QUAD, statusText::setAlpha, () -> statusTween = null);
    }

    private void commitNetworkFields() {
        String ip = ipField.getText() != null
                ? ipField.getText().toString().replaceAll("\\s+", "") : "";
        String portStr = portField.getText() != null
                ? portField.getText().toString().trim() : "";

        if (ip.isEmpty() && portStr.isEmpty()) {
            if (!config.getIp().isEmpty() || config.getPort() != 0) {
                config.setIp("");
                config.setPort(0);
                config.save();
                if (onNetworkChange != null) {
                    onNetworkChange.onNetworkChange("", 0);
                }
            }
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portStr);
        } catch (NumberFormatException e) {
            port = -1;
        }

        if (!Network.isValidIp(ip) || !Network.isValidPort(port)) {
            setStatus("INVALID IP OR PORT", Theme.RED);
            ipField.setText(config.getIp());
            portField.setText(config.getPort() > 0 ? String.valueOf(config.getPort()) : "");
            return;
        }

        if (!ip.equals(config.getIp()) || port != config.getPort()) {
            config.setIp(ip);
            config.setPort(port);
            config.save();
            if (onNetworkChange != null) {
                onNetworkChange.onNetworkChange(ip, port);
            }
            setStatus(String.format(Locale.US, "SENDING TO  %s:%d", ip, port), theme.accent);
        }
    }

    private void refreshToggle(NorthstarButton btn, String name, boolean on, long durationMs) {
        btn.setLabel(name + (on ? "  /  ON" : "  /  OFF"));
        btn.setStyle(
                on ? theme.fillOn : theme.fillOff,
                on ? theme.accent : theme.muted,
                durationMs
        );
    }

    private void refreshVolume(long d) {
        refreshToggle(volumeBtn, "VOLUME RECENTER", config.isVolumeRecenter(), d);
    }

    private void refreshAdaptive(long d) {
        refreshToggle(adaptiveBtn, "ADAPTIVE COLORS", config.isAdaptiveColors(), d);
    }

    private void refreshTilt(long d) {
        refreshToggle(tiltBtn, "TILT CORRECTION", config.isTiltCorrection(), d);
    }

    private void refreshCompass(long d) {
        refreshToggle(compassBtn, "COMPASS ASSIST", config.isCompassAssist(), d);
    }

    private void applyTheme() {
        int mu = Theme.toColor(theme.muted, 1.0f);
        ipLabel.setTextColor(mu);
        portLabel.setTextColor(mu);
        smoothLabel.setTextColor(mu);
        stabLabel.setTextColor(mu);
        hzLabel.setTextColor(mu);
        hintText.setTextColor(mu);

        int fieldFill = Theme.toColor(theme.fillOff);
        int fieldStroke = Theme.toColor(theme.accent, 0.45f);
        ipBg.setColor(fieldFill);
        ipBg.setStroke(Math.max(1, dp(1)), fieldStroke);
        portBg.setColor(fieldFill);
        portBg.setStroke(Math.max(1, dp(1)), fieldStroke);

        smoothSlider.recolor();
        stabSlider.recolor();
        hzSlider.recolor();
        statusText.setTextColor(Theme.toColor(statusColor, 1.0f));
    }

    private void openingStatus() {
        if ("fault".equals(fusion.getTiltState())) {
            setStatus("TILT CORRECTION OFF  /  SENSOR MISMATCH", Theme.RED);
            return;
        }
        if (config.isCompassAssist()) {
            String cs = fusion.getCompassState();
            if ("no signal".equals(cs)) {
                setStatus("COMPASS  /  NO SIGNAL", Theme.RED);
                return;
            } else if ("learning".equals(cs)) {
                setStatus(COMPASS_LEARN_HINT, theme.muted);
                return;
            } else if ("ok".equals(cs)) {
                setStatus("COMPASS  /  ACTIVE", theme.accent);
                return;
            }
        }
        setStatus(CAL_HINT, theme.muted);
    }

    public void show() {
        if (open) return;
        open = true;

        double pct = config.getSmoothing();
        smoothSlider.setValue(pct);
        smoothValue.setText(String.format(Locale.US, "%d%%", Math.round(pct)));

        double stab = config.getStability();
        stabSlider.setValue(stab);
        stabValue.setText(String.format(Locale.US, "%d%%", Math.round(stab)));

        int hz = config.getOutputHz();
        hzSlider.setValue(hz);
        hzValue.setText(String.format(Locale.US, "%d Hz", hz));

        ipField.setText(config.getIp());
        portField.setText(config.getPort() > 0 ? String.valueOf(config.getPort()) : "");
        refreshVolume(0L);
        refreshAdaptive(0L);
        refreshTilt(0L);
        refreshCompass(0L);
        openingStatus();

        setVisibility(VISIBLE);
        bringToFront();

        if (tween != null) Anim.cancel(tween);
        final float a0 = getAlpha();
        final float y0 = panelWrapper.getTranslationY();
        tween = Anim.run(280L, Anim.OUT_CUBIC, e -> {
            setAlpha(a0 + (1f - a0) * e);
            panelWrapper.setTranslationY(y0 + (0f - y0) * e);
        }, () -> tween = null);
    }

    public void hide() {
        if (!open) return;
        open = false;

        hideKeyboard();
        commitNetworkFields();

        if (tween != null) Anim.cancel(tween);
        final float a0 = getAlpha();
        final float y0 = panelWrapper.getTranslationY();
        tween = Anim.run(220L, Anim.IN_CUBIC, e -> {
            setAlpha(a0 * (1f - e));
            panelWrapper.setTranslationY(y0 + (slidePx - y0) * e);
        }, () -> {
            tween = null;
            if (!open) {
                setVisibility(GONE);
                setAlpha(0f);
                panelWrapper.setTranslationY(slidePx);
            }
        });
    }

    public boolean isOpen() {
        return open;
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
