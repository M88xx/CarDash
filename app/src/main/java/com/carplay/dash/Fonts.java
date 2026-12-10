package com.carplay.dash;

import android.content.Context;
import android.graphics.Typeface;
import android.webkit.WebView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

/** خط عربي حديث مرفق محلياً، متوافق مع أندرويد 4.1–4.4. */
final class Fonts {
    private static Typeface regular;
    private static Typeface medium;
    private static Typeface bold;

    static Typeface regular(Context context) {
        if (regular == null) {
            regular = Typeface.createFromAsset(context.getApplicationContext().getAssets(),
                    "fonts/IBMPlexSansArabic-Regular.ttf");
        }
        return regular;
    }

    static Typeface medium(Context context) {
        if (medium == null) {
            medium = Typeface.createFromAsset(context.getApplicationContext().getAssets(),
                    "fonts/IBMPlexSansArabic-Medium.ttf");
        }
        return medium;
    }

    static Typeface bold(Context context) {
        if (bold == null) {
            bold = Typeface.createFromAsset(context.getApplicationContext().getAssets(),
                    "fonts/IBMPlexSansArabic-Bold.ttf");
        }
        return bold;
    }

    static void apply(View view) {
        if (view == null || view instanceof WebView) return;
        if (view instanceof TextView) {
            TextView text = (TextView) view;
            Typeface current = text.getTypeface();
            boolean isBold = current != null && (current.getStyle() & Typeface.BOLD) != 0;
            text.setTypeface(isBold ? bold(text.getContext()) : medium(text.getContext()));
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) apply(group.getChildAt(i));
        }
    }
}
