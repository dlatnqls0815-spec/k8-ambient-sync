package io.github.k8ambient.phone;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/**
 * Samsung One UI 7/8 inspired design helpers (pure Android SDK, no XML/Gradle resources).
 * Automatically adapts to system Light and Dark mode with 26dp rounded cards, high contrast
 * typography, pill controls and ripple feedback.
 */
final class OneUiStyle {
    final Context context;
    final boolean dark;
    final int bg;
    final int cardBg;
    final int cardSubtle;
    final int dividerColor;
    final int textPrimary;
    final int textSecondary;
    final int textMuted;
    final int accent;
    final int accentSoft;
    final int success;
    final int successSoft;
    final int warning;
    final int warningSoft;
    final int danger;
    final int dangerSoft;
    final int rippleColor;
    final int inputBg;
    final int inputStroke;

    OneUiStyle(Context context) {
        this.context = context;
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        this.dark = night == Configuration.UI_MODE_NIGHT_YES;
        if (dark) {
            bg = 0xFF000000;
            cardBg = 0xFF1C1C1E;
            cardSubtle = 0xFF26262A;
            dividerColor = 0xFF2E2E33;
            textPrimary = 0xFFFAFAFC;
            textSecondary = 0xFFA1A1AA;
            textMuted = 0xFF767680;
            accent = 0xFF3E91FF;
            accentSoft = 0xFF172C47;
            success = 0xFF2DD49A;
            successSoft = 0xFF13332A;
            warning = 0xFFFFB74D;
            warningSoft = 0xFF3B2B14;
            danger = 0xFFFF5C5C;
            dangerSoft = 0xFF3D191B;
            rippleColor = 0x26FFFFFF;
            inputBg = 0xFF28282D;
            inputStroke = 0xFF3A3A42;
        } else {
            bg = 0xFFF6F6F8;
            cardBg = 0xFFFFFFFF;
            cardSubtle = 0xFFF0F1F5;
            dividerColor = 0xFFE8E9EE;
            textPrimary = 0xFF0F1115;
            textSecondary = 0xFF5E626C;
            textMuted = 0xFF8C909B;
            accent = 0xFF0381FE;
            accentSoft = 0xFFE6F1FF;
            success = 0xFF00A870;
            successSoft = 0xFFE3F7EF;
            warning = 0xFFD97706;
            warningSoft = 0xFFFFF3DF;
            danger = 0xFFE53935;
            dangerSoft = 0xFFFFEBEE;
            rippleColor = 0x16000000;
            inputBg = 0xFFF3F4F8;
            inputStroke = 0xFFDCDFE8;
        }
    }

    int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, context.getResources().getDisplayMetrics()));
    }

    GradientDrawable rounded(int fillColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fillColor);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    GradientDrawable roundedBorder(int fillColor, int strokeColor, int strokeDp, int radiusDp) {
        GradientDrawable d = rounded(fillColor, radiusDp);
        d.setStroke(dp(strokeDp), strokeColor);
        return d;
    }

    Drawable rippleRounded(int fillColor, int radiusDp) {
        GradientDrawable content = rounded(fillColor, radiusDp);
        GradientDrawable mask = rounded(0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask);
    }

    Drawable rippleTransparent(int radiusDp) {
        GradientDrawable mask = rounded(0xFFFFFFFF, radiusDp);
        return new RippleDrawable(ColorStateList.valueOf(rippleColor), null, mask);
    }

    /** One UI section label placed cleanly above a rounded card. */
    TextView sectionTitle(LinearLayout parent, String text) {
        TextView view = new TextView(context);
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        view.setTextColor(textSecondary);
        view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(18), dp(18), dp(18), dp(8));
        view.setLayoutParams(lp);
        parent.addView(view);
        return view;
    }

    /** One UI 26dp rounded white/dark surface card. */
    LinearLayout card(LinearLayout parent) {
        LinearLayout box = new LinearLayout(context);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(rounded(cardBg, 26));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        box.setLayoutParams(lp);
        parent.addView(box);
        return box;
    }

    /** Thin inset divider matching One UI Settings list style. */
    void divider(LinearLayout card) {
        View line = new View(context);
        line.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
        lp.setMargins(dp(20), 0, dp(20), 0);
        line.setLayoutParams(lp);
        card.addView(line);
    }

    /** Clickable One UI list row with title, dynamic subtitle and right chevron. */
    static final class SettingRow {
        final LinearLayout root;
        final TextView title;
        final TextView subtitle;
        final TextView badge;
        SettingRow(LinearLayout root, TextView title, TextView subtitle, TextView badge) {
            this.root = root;
            this.title = title;
            this.subtitle = subtitle;
            this.badge = badge;
        }
    }

    SettingRow settingRow(LinearLayout card, String titleText, String subtitleText, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(15), dp(18), dp(15));
        row.setBackground(rippleTransparent(18));
        row.setClickable(true);
        row.setFocusable(true);
        if (onClick != null) row.setOnClickListener(onClick);

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(context);
        title.setText(titleText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTextColor(textPrimary);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(title);

        TextView sub = new TextView(context);
        sub.setText(subtitleText == null ? "" : subtitleText);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        sub.setTextColor(textSecondary);
        sub.setPadding(0, dp(2), 0, 0);
        sub.setVisibility(subtitleText == null || subtitleText.length() == 0 ? View.GONE : View.VISIBLE);
        texts.addView(sub);

        row.addView(texts);

        TextView badge = new TextView(context);
        badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        badge.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        badge.setPadding(dp(10), dp(4), dp(10), dp(4));
        badge.setVisibility(View.GONE);
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.setMarginEnd(dp(8));
        badge.setLayoutParams(badgeLp);
        row.addView(badge);

        TextView chevron = new TextView(context);
        chevron.setText("›");
        chevron.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        chevron.setTextColor(textMuted);
        row.addView(chevron);

        card.addView(row);
        return new SettingRow(row, title, sub, badge);
    }

    /** One UI switch row (entire row is tappable). */
    Switch switchRow(LinearLayout card, String titleText, String subtitleText, boolean checked,
                     CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(20), dp(14), dp(18), dp(14));
        row.setBackground(rippleTransparent(18));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams textLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        textLp.setMarginEnd(dp(12));
        texts.setLayoutParams(textLp);

        TextView title = new TextView(context);
        title.setText(titleText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTextColor(textPrimary);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(title);

        if (subtitleText != null && subtitleText.length() > 0) {
            TextView sub = new TextView(context);
            sub.setText(subtitleText);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            sub.setTextColor(textSecondary);
            sub.setPadding(0, dp(2), 0, 0);
            texts.addView(sub);
        }
        row.addView(texts);

        final Switch sw = new Switch(context);
        styleSwitch(sw);
        sw.setChecked(checked);
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw);

        row.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) { sw.toggle(); }
        });

        card.addView(row);
        return sw;
    }

    void styleSwitch(Switch sw) {
        int[][] states = {{android.R.attr.state_checked}, {-android.R.attr.state_checked}};
        sw.setThumbTintList(new ColorStateList(states, new int[] {0xFFFFFFFF, dark ? 0xFFE4E4EA : 0xFFFFFFFF}));
        sw.setTrackTintList(new ColorStateList(states, new int[] {accent, dark ? 0xFF4A4A52 : 0xFFC5C7D0}));
    }

    void styleSeekBar(SeekBar bar) {
        bar.setProgressTintList(ColorStateList.valueOf(accent));
        bar.setThumbTintList(ColorStateList.valueOf(accent));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(dark ? 0xFF3A3A42 : 0xFFDCE0EA));
    }

    /** Primary Samsung blue pill button. */
    Button primaryButton(LinearLayout parent, String label, View.OnClickListener listener) {
        return pillButton(parent, label, accent, 0xFFFFFFFF, listener);
    }

    /** Soft tonal pill button (One UI secondary action). */
    Button tonalButton(LinearLayout parent, String label, View.OnClickListener listener) {
        return pillButton(parent, label, accentSoft, accent, listener);
    }

    /** Neutral subtle pill button. */
    Button subtleButton(LinearLayout parent, String label, View.OnClickListener listener) {
        return pillButton(parent, label, cardSubtle, textPrimary, listener);
    }

    Button pillButton(LinearLayout parent, String label, int bgColor, int fgColor, View.OnClickListener listener) {
        Button btn = new Button(context);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btn.setTextColor(fgColor);
        btn.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        btn.setStateListAnimator(null);
        btn.setBackground(rippleRounded(bgColor, 22));
        btn.setMinHeight(dp(44));
        btn.setMinimumHeight(dp(44));
        btn.setPadding(dp(16), dp(10), dp(16), dp(10));
        if (listener != null) btn.setOnClickListener(listener);
        parent.addView(btn);
        return btn;
    }

    /** Styled rounded One UI text field. */
    EditText editField(String hint, String value) {
        EditText edit = new EditText(context);
        edit.setHint(hint);
        edit.setText(value);
        edit.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        edit.setTextColor(textPrimary);
        edit.setHintTextColor(textMuted);
        edit.setBackground(roundedBorder(inputBg, inputStroke, 1, 16));
        edit.setPadding(dp(14), dp(11), dp(14), dp(11));
        return edit;
    }

    /** Expandable One UI card that stays compact until tapped. */
    LinearLayout collapsibleCard(LinearLayout parent, String titleText, String subtitleText, boolean initiallyExpanded) {
        LinearLayout card = card(parent);
        final LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setVisibility(initiallyExpanded ? View.VISIBLE : View.GONE);

        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(20), dp(16), dp(20), dp(16));
        header.setBackground(rippleTransparent(22));

        LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(context);
        title.setText(titleText);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTextColor(textPrimary);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(title);

        if (subtitleText != null && subtitleText.length() > 0) {
            TextView sub = new TextView(context);
            sub.setText(subtitleText);
            sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            sub.setTextColor(textSecondary);
            sub.setPadding(0, dp(2), 0, 0);
            texts.addView(sub);
        }
        header.addView(texts);

        final TextView arrow = new TextView(context);
        arrow.setText(initiallyExpanded ? "⌃" : "⌄");
        arrow.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        arrow.setTextColor(textSecondary);
        header.addView(arrow);

        final View div = new View(context);
        div.setBackgroundColor(dividerColor);
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1) / 2));
        divLp.setMargins(dp(20), 0, dp(20), 0);
        div.setLayoutParams(divLp);
        div.setVisibility(initiallyExpanded ? View.VISIBLE : View.GONE);

        header.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                boolean show = content.getVisibility() != View.VISIBLE;
                content.setVisibility(show ? View.VISIBLE : View.GONE);
                div.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "⌃" : "⌄");
            }
        });

        card.addView(header);
        card.addView(div);
        card.addView(content);
        return content;
    }

    /** Creates a circular color dot / swatch drawable. */
    GradientDrawable circle(int fillColor, int borderColor, int borderDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(fillColor);
        if (borderDp > 0) d.setStroke(dp(borderDp), borderColor);
        return d;
    }

    /** Pill badge helper (used for status pills and slider values). */
    void applyBadge(TextView view, String label, int bgColor, int fgColor) {
        view.setText(label);
        view.setTextColor(fgColor);
        view.setBackground(rounded(bgColor, 12));
        view.setVisibility(View.VISIBLE);
    }

    static int rgbColor(int r, int g, int b) {
        return Color.rgb(Math.max(0, Math.min(255, r)), Math.max(0, Math.min(255, g)), Math.max(0, Math.min(255, b)));
    }
}
