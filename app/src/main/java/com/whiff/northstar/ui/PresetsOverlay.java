package com.whiff.northstar.ui;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.whiff.northstar.R;
import com.whiff.northstar.core.Anim;
import com.whiff.northstar.core.Config;
import com.whiff.northstar.core.Fusion;
import com.whiff.northstar.core.Preset;
import com.whiff.northstar.core.PresetManager;
import com.whiff.northstar.core.Theme;

import java.util.List;
import java.util.Locale;

/**
 * Full-screen Presets page overlay (3rd page in horizontal slide launcher).
 * Displays preset cards with LOAD, UPDATE (overwrite), and DELETE actions,
 * plus a "+ SAVE CURRENT AS PRESET" button at top.
 */
@SuppressLint("ViewConstructor")
public final class PresetsOverlay extends FrameLayout {

    public interface PresetApplyListener {
        void onApplyPreset(Preset preset);
    }

    private static final float SLIDE_DP = 22f;

    private final Config config;
    private final Theme theme;
    private final Fusion fusion;
    private final PresetManager presetManager;
    private final PresetApplyListener onApplyPreset;
    private final Runnable onBack;

    private final float density;
    private final float slidePx;
    private final FrameLayout panelWrapper;
    private final LinearLayout cardsContainer;
    private final TextView statusText;

    private boolean open = false;
    private float[] statusColor = Theme.RED;
    private Anim.Tween statusTween;

    private final Runnable themeListener;

    @SuppressLint("ClickableViewAccessibility")
    public PresetsOverlay(Context context, Config config, Theme theme, Fusion fusion,
                          PresetManager presetManager, PresetApplyListener onApplyPreset,
                          Runnable onBack) {
        super(context);
        this.config = config;
        this.theme = theme;
        this.fusion = fusion;
        this.presetManager = presetManager;
        this.onApplyPreset = onApplyPreset;
        this.onBack = onBack;

        float wPx = context.getResources().getDisplayMetrics().widthPixels;
        float hPx = context.getResources().getDisplayMetrics().heightPixels;
        this.density = Math.min(wPx / 390f, hPx / 844f);
        this.slidePx = SLIDE_DP * density;
        this.statusColor = theme.muted;

        setVisibility(GONE);
        setAlpha(0f);
        setBackgroundColor(Color.TRANSPARENT);
        setClickable(true);
        setFocusable(true);
        setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                if (this.onBack != null) {
                    this.onBack.run();
                }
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
        outer.setGravity(Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        int padH = dp(24);
        outer.setPadding(padH, 0, padH, dp(24));
        scroll.addView(outer, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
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
        TextView title = makeText(context, "P R E S E T S", 16f, Theme.toColor(Theme.WHITE));
        title.setAlpha(0.94f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        titleLp.topMargin = dp(62);
        panel.addView(title, titleLp);

        // Subtitle hint
        TextView sub = makeText(context, "SAVE & QUICK LOAD PRESETS", 9.5f, Theme.toColor(theme.muted));
        LinearLayout.LayoutParams subLp = matchWrap();
        subLp.topMargin = dp(6);
        panel.addView(sub, subLp);

        // "+ SAVE CURRENT AS PRESET" button
        int bh = dp(38);
        NorthstarButton saveBtn = new NorthstarButton(context, theme, "+ SAVE CURRENT AS PRESET",
                12f, 11f, theme.fillOff, theme.accent, this::showSavePresetDialog);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, bh
        );
        saveLp.topMargin = dp(20);
        panel.addView(saveBtn, saveLp);

        // Container for Preset Cards
        cardsContainer = new LinearLayout(context);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams cardsLp = matchWrap();
        cardsLp.topMargin = dp(18);
        panel.addView(cardsContainer, cardsLp);

        // Status Feedback Text
        statusText = makeText(context, "", 9f, Theme.toColor(theme.muted));
        LinearLayout.LayoutParams statusLp = matchWrap();
        statusLp.topMargin = dp(14);
        panel.addView(statusText, statusLp);

        // Back Button
        NorthstarButton backBtn = new NorthstarButton(context, theme, "BACK",
                16f, 12f, theme.fillOff, theme.accent, () -> {
            if (this.onBack != null) this.onBack.run();
        });
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(dp(220), dp(46));
        backLp.topMargin = dp(22);
        panel.addView(backBtn, backLp);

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

    private TextView makeText(Context context, String text, float units, int color) {
        TextView tv = new TextView(context);
        tv.setText(text);
        tv.setTextColor(color);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, units * density);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        return tv;
    }

    private void setStatus(String msg, float[] color) {
        statusText.setText(msg);
        statusColor = color != null ? color : theme.muted;
        statusText.setTextColor(Theme.toColor(statusColor, 1.0f));
        if (statusTween != null) Anim.cancel(statusTween);
        statusTween = Anim.run(220L, Anim.OUT_QUAD, statusText::setAlpha, () -> statusTween = null);
    }

    private void renderPresetCards() {
        cardsContainer.removeAllViews();
        List<Preset> list = presetManager.getPresets();
        Context context = getContext();

        if (list.isEmpty()) {
            TextView emptyText = makeText(context, "NO SAVED PRESETS", 11f, Theme.toColor(theme.muted));
            emptyText.setPadding(0, dp(20), 0, dp(20));
            cardsContainer.addView(emptyText, matchWrap());
            return;
        }

        for (int i = 0; i < list.size(); i++) {
            Preset p = list.get(i);
            LinearLayout card = new LinearLayout(context);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(14), dp(12), dp(14), dp(12));

            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.RECTANGLE);
            bg.setCornerRadius(14f * density);
            bg.setColor(Theme.toColor(theme.fillOff));
            bg.setStroke(Math.max(1, dp(1)), Theme.toColor(theme.line, 0.4f));
            card.setBackground(bg);

            LinearLayout.LayoutParams cardLp = matchWrap();
            if (i > 0) {
                cardLp.topMargin = dp(12);
            }
            cardsContainer.addView(card, cardLp);

            // Header row: Preset Name + Actions
            LinearLayout topRow = new LinearLayout(context);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);
            card.addView(topRow, matchWrap());

            TextView nameTv = makeText(context, p.name.toUpperCase(Locale.US), 13f, Theme.toColor(Theme.WHITE));
            nameTv.setGravity(Gravity.START);
            topRow.addView(nameTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            // Action buttons container
            LinearLayout actionsRow = new LinearLayout(context);
            actionsRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.addView(actionsRow, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
            ));

            int btnH = dp(28);

            // LOAD button
            NorthstarButton loadBtn = new NorthstarButton(context, theme, "LOAD", 10f, 9f,
                    theme.fillOn, theme.accent, () -> applyPresetInternal(p));
            actionsRow.addView(loadBtn, new LinearLayout.LayoutParams(dp(54), btnH));

            // UPDATE button
            NorthstarButton updateBtn = new NorthstarButton(context, theme, "UPDATE", 10f, 9f,
                    theme.fillOn, theme.muted, () -> updatePresetInternal(p));
            LinearLayout.LayoutParams updateLp = new LinearLayout.LayoutParams(dp(62), btnH);
            updateLp.leftMargin = dp(6);
            actionsRow.addView(updateBtn, updateLp);

            // DELETE button
            NorthstarButton deleteBtn = new NorthstarButton(context, theme, "X", 10f, 9f,
                    theme.fillOn, Theme.RED, () -> deletePresetInternal(p));
            LinearLayout.LayoutParams deleteLp = new LinearLayout.LayoutParams(dp(32), btnH);
            deleteLp.leftMargin = dp(6);
            actionsRow.addView(deleteBtn, deleteLp);

            // Summary line
            TextView summaryTv = makeText(context, p.getSummary(), 9.5f, Theme.toColor(theme.muted));
            summaryTv.setGravity(Gravity.START);
            LinearLayout.LayoutParams sumLp = matchWrap();
            sumLp.topMargin = dp(8);
            card.addView(summaryTv, sumLp);
        }
    }

    private void applyPresetInternal(Preset p) {
        presetManager.applyPresetToConfig(p, config);
        if (onApplyPreset != null) {
            onApplyPreset.onApplyPreset(p);
        }
        setStatus("APPLIED PRESET: " + p.name, theme.accent);
    }

    private void updatePresetInternal(Preset p) {
        boolean ok = presetManager.updatePreset(p.name, config);
        if (ok) {
            renderPresetCards();
            setStatus("OVERWROTE PRESET: " + p.name, theme.accent);
        } else {
            setStatus("FAILED TO UPDATE PRESET", Theme.RED);
        }
    }

    private void deletePresetInternal(Preset p) {
        boolean ok = presetManager.deletePreset(p.name);
        if (ok) {
            renderPresetCards();
            setStatus("DELETED PRESET: " + p.name, theme.muted);
        } else {
            setStatus("FAILED TO DELETE PRESET", Theme.RED);
        }
    }

    private void showSavePresetDialog() {
        Context context = getContext();
        EditText input = new EditText(context);
        input.setHint("Preset Name (e.g. SIMULATOR)");
        input.setSingleLine(true);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
        int pad = dp(16);
        input.setPadding(pad, pad, pad, pad);

        AlertDialog dialog = new AlertDialog.Builder(context, R.style.NorthstarDialogTheme)
                .setTitle("Save Current Preset")
                .setMessage("Enter a name for your current settings preset:")
                .setView(input)
                .setPositiveButton("SAVE", (d, which) -> {
                    String raw = input.getText() != null ? input.getText().toString() : "";
                    String name = PresetManager.sanitizeName(raw);
                    if (name.isEmpty()) {
                        setStatus("PRESET NAME CANNOT BE BLANK", Theme.RED);
                        return;
                    }
                    Preset newPreset = Preset.fromConfig(name, config);
                    PresetManager.SaveResult res = presetManager.addPreset(newPreset);
                    renderPresetCards();
                    setStatus(res.message, res.success ? theme.accent : Theme.RED);
                })
                .setNegativeButton("CANCEL", null)
                .create();

        dialog.show();
        com.whiff.northstar.MainActivity.styleDialog(context, dialog, theme);
    }

    private void applyTheme() {
        int mu = Theme.toColor(theme.muted, 1.0f);
        statusText.setTextColor(Theme.toColor(statusColor, 1.0f));
        renderPresetCards();
    }

    public void show() {
        if (open) return;
        open = true;
        renderPresetCards();
        setStatus("", theme.muted);
        setVisibility(VISIBLE);
        setAlpha(1f);
        panelWrapper.setTranslationY(0f);
        bringToFront();
    }

    public void hide() {
        if (!open) return;
        open = false;
        setVisibility(GONE);
        setTranslationX(0f);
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
