package com.carplay.dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.webkit.WebView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;

/** ألوان الواجهة النهارية والليلية والزجاجية مع الحفظ. */
final class ThemeManager {
    static final int DAY = 0;
    static final int NIGHT = 1;
    static final int GLASS = 2;

    private static final String PREFS = "ui";
    private static final String KEY_THEME = "theme";
    private static int currentMode = NIGHT;

    private static final class Palette {
        int background;
        int dock;
        int card;
        int panel;
        int input;
        int surface;
        int text;
        int secondary;
        int accent;
        int border;
        int mask;
        boolean glass;
    }

    private static Palette palette(Context context) {
        int mode = getMode(context);
        Palette palette = new Palette();
        if (mode == DAY) {
            palette.background = 0xFFF2F4F8;
            palette.dock = 0xFFFFFFFF;
            palette.card = 0xFFFFFFFF;
            palette.panel = 0xFFFFFFFF;
            palette.input = 0xFFF1F5F9;
            palette.surface = 0xFFE2E8F0;
            palette.text = 0xFF111827;
            palette.secondary = 0xFF5F6B7A;
            palette.accent = 0xFF0A84FF;
            palette.border = 0x1A111827;
            palette.mask = palette.background;
        } else if (mode == GLASS) {
            palette.background = 0xFF0B1220;
            palette.dock = 0x88131C2E;
            palette.card = 0x332B3A55;
            palette.panel = 0x55303A55;
            palette.input = 0x223049;
            palette.surface = 0x55303A55;
            palette.text = 0xFFF8FAFC;
            palette.secondary = 0xFFC7D2E5;
            palette.accent = 0xFF38BDF8;
            palette.border = 0x66FFFFFF;
            palette.mask = palette.background;
            palette.glass = true;
        } else {
            palette.background = 0xFF08090D;
            palette.dock = 0xFF111318;
            palette.card = 0xFF1A1D24;
            palette.panel = 0xEE1A1D24;
            palette.input = 0xFF11141A;
            palette.surface = 0xFF2A2F3A;
            palette.text = 0xFFF8FAFC;
            palette.secondary = 0xFFAAB2C0;
            palette.accent = 0xFF0A84FF;
            palette.border = 0x26FFFFFF;
            palette.mask = palette.background;
        }
        return palette;
    }

    static int getMode(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_THEME, NIGHT);
    }

    static void setMode(Context context, int mode) {
        currentMode = Math.max(DAY, Math.min(GLASS, mode));
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_THEME, currentMode).apply();
    }

    static void applyTheme(Context context) {
        currentMode = getMode(context);
        int theme;
        if (currentMode == DAY) theme = R.style.AppThemeDay;
        else if (currentMode == GLASS) theme = R.style.AppThemeGlass;
        else theme = R.style.AppThemeNight;
        context.setTheme(theme);
    }

    static void applyWindow(Activity activity) {
        if (Build.VERSION.SDK_INT < 21) return;
        Palette palette = palette(activity);
        activity.getWindow().setStatusBarColor(palette.background);
        activity.getWindow().setNavigationBarColor(palette.background);
    }

    static void applyToView(View view) {
        applyToView(view, palette(view.getContext()));
    }

    private static void applyToView(View view, Palette palette) {
        if (view == null) return;
        String tag = view.getTag() instanceof String ? (String) view.getTag() : "";
        // لا نغيّر بنية WebView الداخلية أو محتوى صفحاته.
        if ("standby".equals(tag) || view instanceof WebView) return;

        if (view instanceof RoundedFrameLayout) {
            ((RoundedFrameLayout) view).setMaskColor(palette.mask);
        }
        if (view.getId() == R.id.rootLayout || view.getId() == R.id.mainRow) {
            view.setBackgroundColor(palette.background);
        } else if ("dock".equals(tag)) {
            view.setBackgroundDrawable(rounded(palette.dock, 0, palette.border, palette.glass,
                    view.getContext()));
        } else if ("card".equals(tag) || "browserPanel".equals(tag)) {
            view.setBackgroundDrawable(rounded(palette.card, 18, palette.border, palette.glass,
                    view.getContext()));
        } else if ("panel".equals(tag)) {
            view.setBackgroundDrawable(rounded(palette.panel, 12, palette.border, palette.glass,
                    view.getContext()));
        } else if (view instanceof DockIcon) {
            view.setBackgroundDrawable(dockIconBackground(view.getContext(), palette));
        } else if (view instanceof EditText) {
            view.setBackgroundDrawable(rounded(palette.input, 8, palette.border, palette.glass,
                    view.getContext()));
            ((EditText) view).setTextColor(palette.text);
            ((EditText) view).setHintTextColor(palette.secondary);
        } else if (view instanceof Button) {
            styleButton((Button) view, tag, palette);
        }

        // أزرار الألوان تُضبط في styleButton لتتغير مع حالة الضغط والاختيار.
        if (view instanceof TextView && !(view instanceof Button)) {
            TextView text = (TextView) view;
            int color = palette.text;
            if ("secondaryText".equals(tag) || "status".equals(tag)) color = palette.secondary;
            if ("accentText".equals(tag)) color = palette.accent;
            text.setTextColor(color);
        }

        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                applyToView(group.getChildAt(i), palette);
            }
        }
    }

    private static void styleButton(Button button, String tag, Palette palette) {
        int normal = palette.surface;
        int selected = palette.accent;
        if ("primary".equals(tag)) {
            normal = palette.accent;
            selected = palette.accent;
        } else if ("chip".equals(tag) || "control".equals(tag)) {
            selected = palette.accent;
        }
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(selected, 8, 0, false,
                button.getContext()));
        states.addState(new int[]{android.R.attr.state_selected}, rounded(selected, 8, 0, false,
                button.getContext()));
        states.addState(new int[]{}, rounded(normal, 8, palette.border, palette.glass,
                button.getContext()));
        button.setBackgroundDrawable(states);
        int defaultText = "primary".equals(tag) ? Color.WHITE : palette.text;
        button.setTextColor(new ColorStateList(
                new int[][]{
                        new int[]{android.R.attr.state_pressed},
                        new int[]{android.R.attr.state_selected},
                        new int[]{}
                },
                new int[]{Color.WHITE, Color.WHITE, defaultText}));
        button.setAllCaps(false);
    }

    static Drawable dockIconBackground(Context context) {
        return dockIconBackground(context, palette(context));
    }

    private static Drawable dockIconBackground(Context context, Palette palette) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(palette.accent, 12, 0, false,
                context));
        states.addState(new int[]{android.R.attr.state_selected}, rounded(palette.accent, 12, 0, false,
                context));
        states.addState(new int[]{}, rounded(palette.surface, 12, palette.border, palette.glass,
                context));
        return states;
    }

    static Drawable rounded(int color, int radiusDp, int strokeColor, boolean glass,
                            Context context) {
        float density = context.getResources().getDisplayMetrics().density;
        GradientDrawable drawable = new GradientDrawable();
        if (glass) {
            drawable.setColor(color);
            drawable.setStroke(Math.max(1, Math.round(density)), strokeColor);
        } else {
            drawable.setColor(color);
            if (strokeColor != 0) drawable.setStroke(Math.max(1, Math.round(density)), strokeColor);
        }
        drawable.setCornerRadius(radiusDp * density);
        return drawable;
    }

    static void applyDialog(AlertDialog dialog) {
        if (dialog == null) return;
        Palette palette = palette(dialog.getContext());
        dialog.getWindow().setBackgroundDrawable(rounded(palette.panel, 16, palette.border,
                palette.glass, dialog.getContext()));
        View content = dialog.getWindow().findViewById(android.R.id.content);
        if (content != null) applyToView(content, palette);
    }

    static int accentColor(Context context) {
        return palette(context).accent;
    }

    static int textColor(Context context) {
        return palette(context).text;
    }

    static int secondaryColor(Context context) {
        return palette(context).secondary;
    }

    static int surfaceColor(Context context) {
        return palette(context).surface;
    }
}
