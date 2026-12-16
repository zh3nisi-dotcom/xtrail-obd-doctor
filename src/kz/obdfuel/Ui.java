package kz.obdfuel;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Variant A "dark panel" design tokens and view builders. */
public final class Ui {
    private Ui() { }

    // palette
    public static final int BG = 0xFF0E1216, SURFACE = 0xFF161C22, SURFACE2 = 0xFF1A2027, LINE = 0xFF222A32,
            TEXT = 0xFFE8EDF1, MUTED = 0xFF9AA7B2, DIM = 0xFF7F8B96,
            ACCENT = 0xFF3CCFAE, ACCENT_DARK = 0xFF2A6B5E, ON_ACCENT = 0xFF06201A,
            RED = 0xFFE5484D, RED_TEXT = 0xFFFF8589, AMBER = 0xFFF0B429, BLUE = 0xFF6CB4F0;

    /** Tinted backgrounds/strokes/text for severities: 0 ok, 1 info, 2 warn, 3 high. */
    public static final int[] SEV_BG = {0xFF13211E, 0xFF13202A, 0xFF2A2113, 0xFF2A1517};
    public static final int[] SEV_STROKE = {0xFF23463D, 0xFF22405A, 0xFF5A4520, 0xFF5A2A2E};
    public static final int[] SEV_TEXT = {0xFF7FE0C8, 0xFF8EC8F2, 0xFFF5C76B, 0xFFFF9A9E};

    public static int dp(Context c, float v) { return (int) (v * c.getResources().getDisplayMetrics().density + 0.5f); }

    public static GradientDrawable round(Context c, int color, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) g.setStroke(dp(c, 1), strokeColor);
        return g;
    }

    public static TextView text(Context c, String s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        t.setLineSpacing(0, 1.15f);
        return t;
    }

    public static TextView title(Context c, String s, float sp) {
        TextView t = text(c, s, sp, TEXT, false);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return t;
    }

    public static LinearLayout col(Context c, int gapDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        if (gapDp > 0) l.setDividerDrawable(spacer(c, gapDp)); l.setShowDividers(gapDp > 0 ? LinearLayout.SHOW_DIVIDER_MIDDLE : 0);
        return l;
    }

    public static LinearLayout row(Context c, int gapDp) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        if (gapDp > 0) { l.setDividerDrawable(spacerH(c, gapDp)); l.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE); }
        return l;
    }

    private static GradientDrawable spacer(Context c, int dp) { GradientDrawable g = new GradientDrawable(); g.setSize(1, dp(c, dp)); g.setColor(0); return g; }
    private static GradientDrawable spacerH(Context c, int dp) { GradientDrawable g = new GradientDrawable(); g.setSize(dp(c, dp), 1); g.setColor(0); return g; }

    /** Rounded surface card with padding. */
    public static LinearLayout card(Context c, int padDp) {
        LinearLayout l = col(c, 0);
        l.setBackground(round(c, SURFACE, 16, 0));
        l.setPadding(dp(c, padDp), dp(c, padDp), dp(c, padDp), dp(c, padDp));
        return l;
    }

    /** Small caps section label. */
    public static TextView section(Context c, String s) {
        TextView t = text(c, s.toUpperCase(), 12, 0xFF8C99A4, true);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(c, 4), dp(c, 18), 0, dp(c, 8));
        return t;
    }

    /** Pill button: filled when bg != 0, outlined otherwise. */
    public static Button pill(Context c, String s, int bg, int fg, float heightDp) {
        Button b = new Button(c);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setTextColor(fg);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null);
        b.setMinHeight(dp(c, heightDp));
        b.setMinimumHeight(dp(c, heightDp));
        GradientDrawable shape = round(c, bg == 0 ? 0x00000000 : bg, heightDp / 2f, bg == 0 ? 0xFF2A333C : 0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null));
        b.setPadding(dp(c, 18), 0, dp(c, 18), 0);
        return b;
    }

    public static void restylePill(Context c, Button b, int bg, int fg, float heightDp) {
        GradientDrawable shape = round(c, bg == 0 ? 0x00000000 : bg, heightDp / 2f, bg == 0 ? 0xFF2A333C : 0);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), shape, null));
        b.setTextColor(fg);
    }

    /** Round 44dp icon button with a text glyph. */
    public static TextView iconButton(Context c, String glyph, String description) {
        TextView t = text(c, glyph, 20, 0xFFC9D3DB, false);
        t.setGravity(Gravity.CENTER);
        t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), round(c, SURFACE2, 22, 0), null));
        t.setContentDescription(description);
        t.setClickable(true);
        t.setFocusable(true);
        return t;
    }

    /** Screen header: big title, muted subtitle, optional right-hand view. Returns the subtitle view. */
    public static TextView header(Activity a, LinearLayout parent, String title, String subtitle, View right) {
        LinearLayout r = row(a, 8);
        LinearLayout tc = col(a, 2);
        tc.addView(title(a, title, 22));
        TextView sub = text(a, subtitle, 13, MUTED, false);
        tc.addView(sub);
        r.addView(tc, new LinearLayout.LayoutParams(0, -2, 1));
        if (right != null) r.addView(right, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
        parent.addView(r);
        return sub;
    }

    public static TextView gearButton(final Activity a) {
        TextView g = iconButton(a, "⚙", L.tr("Настройки", "Settings", "Баптаулар"));
        g.setOnClickListener(v -> a.startActivity(new Intent(a, SettingsActivity.class)));
        return g;
    }

    /** Bottom navigation: Record / Analysis / Modules. */
    public static View bottomNav(final Activity a, int selected) {
        LinearLayout nav = new LinearLayout(a);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(BG);
        View top = new View(a);
        String[] labels = {L.tr("Запись", "Record", "Жазу"), L.tr("Анализ", "Analysis", "Талдау"), L.tr("Блоки", "Modules", "Блоктар")};
        final Class<?>[] targets = {MainActivity.class, AnalysisActivity.class, ScanActivity.class};
        for (int i = 0; i < labels.length; i++) {
            TextView t = text(a, labels[i], 13, i == selected ? ACCENT : DIM, i == selected);
            t.setGravity(Gravity.CENTER);
            t.setMinHeight(dp(a, 56));
            final int k = i;
            if (i != selected) {
                t.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22FFFFFF), null, null));
                t.setOnClickListener(v -> {
                    Intent in = new Intent(a, targets[k]);
                    in.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
                    a.startActivity(in);
                    a.overridePendingTransition(0, 0);
                });
            }
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        LinearLayout wrap = col(a, 0);
        View line = new View(a);
        line.setBackgroundColor(0xFF1F272F);
        wrap.addView(line, new LinearLayout.LayoutParams(-1, 1));
        wrap.addView(nav);
        return wrap;
    }

    /** Small value tile: label / big value / unit. */
    public static LinearLayout tile(Context c, String label, String value, String unit, TextView[] outValue) {
        LinearLayout l = col(c, 2);
        l.setBackground(round(c, SURFACE, 16, 0));
        l.setPadding(dp(c, 12), dp(c, 12), dp(c, 12), dp(c, 12));
        l.addView(text(c, label, 12, MUTED, false));
        TextView v = text(c, value, 20, TEXT, true);
        l.addView(v);
        if (unit != null) l.addView(text(c, unit, 12, MUTED, false));
        if (outValue != null) outValue[0] = v;
        return l;
    }

    /** Lighten a chart color that would be too dark on the dark background. */
    public static int forDark(int color) {
        int r = (color >> 16) & 0xFF, g = (color >> 8) & 0xFF, b = color & 0xFF;
        double lum = (0.299 * r + 0.587 * g + 0.114 * b) / 255.0;
        if (lum >= 0.5) return color;
        double k = 0.5;
        r = (int) (r + (255 - r) * k); g = (int) (g + (255 - g) * k); b = (int) (b + (255 - b) * k);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
