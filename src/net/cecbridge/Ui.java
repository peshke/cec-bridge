package net.cecbridge;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.Switch;
import android.widget.TextView;

/** One UI-style building blocks (dark), sized and focus-styled for a TV remote. */
final class Ui {
    static final int BG = 0xFF000000;
    static final int CARD = 0xFF1C1C1E;
    static final int FOCUS = 0xFF303036;
    static final int TEXT = 0xFFF2F2F2;
    static final int SUBTEXT = 0xFF9C9CA3;
    static final int ACCENT = 0xFF3E91FF;
    static final int GOOD = 0xFF3DDC84;
    static final int BAD = 0xFFFF5A4F;
    static final int OFF_TRACK = 0xFF4A4A50;

    private final Context c;
    private final float density;

    Ui(Context c) {
        this.c = c;
        this.density = c.getResources().getDisplayMetrics().density;
    }

    int dp(float v) {
        return Math.round(v * density);
    }

    TextView text(CharSequence s, float sp, int color, String family, int style) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(family, style));
        return t;
    }

    GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    /** Rounded container for a group of rows. */
    LinearLayout card() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(rounded(CARD, 26));
        // Room for the focused row's zoom and outline, and no clipping if it still overhangs.
        l.setPadding(dp(10), dp(8), dp(10), dp(8));
        l.setClipChildren(false);
        l.setClipToPadding(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(20);
        l.setLayoutParams(lp);
        return l;
    }

    /** Small label above a card, One UI style. */
    TextView sectionLabel(String s) {
        TextView t = text(s, 15, SUBTEXT, "sans-serif-medium", Typeface.NORMAL);
        t.setPadding(dp(22), dp(4), dp(22), dp(10));
        return t;
    }

    static final class Row {
        final LinearLayout view;
        final TextView title;
        final TextView subtitle;

        Row(LinearLayout view, TextView title, TextView subtitle) {
            this.view = view;
            this.title = title;
            this.subtitle = subtitle;
        }
    }

    /** Focusable list row: title, optional subtitle, optional trailing control (not focusable itself). */
    Row row(String tag, String title, String subtitle, View trailing, View.OnClickListener onClick) {
        LinearLayout row = new LinearLayout(c);
        row.setTag(tag);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(68));
        row.setPadding(dp(20), dp(12), dp(16), dp(12));
        row.setFocusable(true);
        row.setClickable(onClick != null);
        if (onClick != null) row.setOnClickListener(onClick);

        StateListDrawable bg = new StateListDrawable();
        GradientDrawable focused = rounded(FOCUS, 20);
        focused.setStroke(dp(2), ACCENT);
        bg.addState(new int[]{android.R.attr.state_focused}, focused);
        bg.addState(new int[]{android.R.attr.state_pressed}, rounded(FOCUS, 20));
        bg.addState(new int[]{}, rounded(0x00000000, 20));
        row.setBackground(bg);
        row.setOnFocusChangeListener((v, has) ->
                v.animate().scaleX(has ? 1.01f : 1f).scaleY(has ? 1.01f : 1f).setDuration(120).start());

        LinearLayout texts = new LinearLayout(c);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = text(title, 19, TEXT, "sans-serif", Typeface.NORMAL);
        texts.addView(t);
        TextView s = text(subtitle == null ? "" : subtitle, 15, SUBTEXT, "sans-serif", Typeface.NORMAL);
        s.setPadding(0, dp(2), 0, 0);
        s.setVisibility(subtitle == null ? View.GONE : View.VISIBLE);
        texts.addView(s);
        row.addView(texts, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        if (trailing != null) {
            trailing.setFocusable(false);
            trailing.setClickable(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.leftMargin = dp(16);
            row.addView(trailing, lp);
        }
        return new Row(row, t, s);
    }

    /** One UI master switch bar: a big pill, accent-filled when on. */
    Row master(String tag, boolean on, View.OnClickListener onClick) {
        Switch sw = toggle(on);
        int[][] states = {{android.R.attr.state_checked}, {}};
        sw.setTrackTintList(new ColorStateList(states, new int[]{0xFFB8D6FF, OFF_TRACK}));
        Row r = row(tag, on ? "On" : "Off", null, sw, onClick);
        r.title.setTextSize(22);
        r.title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        r.view.setMinimumHeight(dp(76));
        r.view.setPadding(dp(28), dp(14), dp(20), dp(14));
        StateListDrawable bg = new StateListDrawable();
        GradientDrawable focused = rounded(on ? ACCENT : FOCUS, 38);
        focused.setStroke(dp(2), on ? 0xFFFFFFFF : ACCENT);
        bg.addState(new int[]{android.R.attr.state_focused}, focused);
        bg.addState(new int[]{}, rounded(on ? 0xFF2F7BEF : CARD, 38));
        r.view.setBackground(bg);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(24);
        lp.leftMargin = dp(4);
        lp.rightMargin = dp(4);
        r.view.setLayoutParams(lp);
        return r;
    }

    View divider() {
        View v = new View(c);
        v.setBackgroundColor(0xFF2A2A2E);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1);
        lp.leftMargin = dp(20);
        lp.rightMargin = dp(20);
        v.setLayoutParams(lp);
        return v;
    }

    Switch toggle(boolean on) {
        Switch s = new Switch(c);
        s.setChecked(on);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{0xFFFFFFFF, 0xFFE0E0E0}));
        s.setTrackTintList(new ColorStateList(states, new int[]{ACCENT, OFF_TRACK}));
        return s;
    }

    RadioButton radio(boolean on) {
        RadioButton r = new RadioButton(c);
        r.setChecked(on);
        r.setButtonTintList(new ColorStateList(
                new int[][]{{android.R.attr.state_checked}, {}}, new int[]{ACCENT, SUBTEXT}));
        return r;
    }

    TextView chevron() {
        return text("›", 26, SUBTEXT, "sans-serif-light", Typeface.NORMAL);
    }

    /** Status line with a colored dot, for the header panel. */
    TextView statusChip() {
        TextView t = text("", 16, TEXT, "sans-serif", Typeface.NORMAL);
        t.setPadding(dp(16), dp(10), dp(18), dp(10));
        t.setBackground(rounded(CARD, 22));
        t.setCompoundDrawablePadding(dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(12);
        t.setLayoutParams(lp);
        return t;
    }

    void setChip(TextView chip, String label, boolean good) {
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(good ? GOOD : BAD);
        dot.setSize(dp(10), dp(10));
        chip.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
        chip.setText(label);
    }

    static void setChecked(View trailing, boolean on) {
        if (trailing instanceof CompoundButton) ((CompoundButton) trailing).setChecked(on);
    }
}
