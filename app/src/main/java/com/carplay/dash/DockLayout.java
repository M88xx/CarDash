package com.carplay.dash;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/** نقل الشريط الجانبي إلى اليسار أو اليمين أو أسفل الشاشة دون إعادة تحميل الويبات. */
final class DockLayout {
    static final int LEFT = 0;
    static final int RIGHT = 1;
    static final int BOTTOM = 2;

    private static final String PREFS = "ui";
    private static final String KEY_POSITION = "dockPosition";

    static int getPosition(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_POSITION, LEFT);
    }

    static void setPosition(Context context, int position) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putInt(KEY_POSITION, Math.max(LEFT, Math.min(BOTTOM, position))).apply();
    }

    static void apply(Activity activity, LinearLayout root, View dock, View content,
                      View header, View icons) {
        int position = getPosition(activity);
        float density = activity.getResources().getDisplayMetrics().density;
        root.removeAllViews();

        boolean bottom = position == BOTTOM;
        root.setOrientation(bottom ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (position == RIGHT || bottom) {
            root.addView(content);
            root.addView(dock);
        } else {
            root.addView(dock);
            root.addView(content);
        }

        LinearLayout.LayoutParams contentParams;
        LinearLayout.LayoutParams dockParams;
        if (bottom) {
            contentParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
            dockParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.round(76 * density));
        } else {
            contentParams = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            dockParams = new LinearLayout.LayoutParams(
                    Math.round(76 * density), ViewGroup.LayoutParams.MATCH_PARENT);
        }
        content.setLayoutParams(contentParams);
        dock.setLayoutParams(dockParams);

        LinearLayout dockContainer = (LinearLayout) dock;
        LinearLayout headerContainer = (LinearLayout) header;
        LinearLayout iconContainer = (LinearLayout) icons;
        dockContainer.setOrientation(bottom ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        dockContainer.setGravity(bottom ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);

        if (bottom) {
            headerContainer.setOrientation(LinearLayout.HORIZONTAL);
            headerContainer.setGravity(Gravity.CENTER_VERTICAL);
            headerContainer.setPadding(Math.round(12 * density), Math.round(4 * density),
                    Math.round(12 * density), Math.round(4 * density));
            headerContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));
            iconContainer.setOrientation(LinearLayout.HORIZONTAL);
            iconContainer.setGravity(Gravity.CENTER);
            iconContainer.setPadding(Math.round(6 * density), 0, Math.round(10 * density), 0);
            iconContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        } else {
            headerContainer.setOrientation(LinearLayout.VERTICAL);
            headerContainer.setGravity(Gravity.CENTER_HORIZONTAL);
            headerContainer.setPadding(0, Math.round(14 * density), 0, Math.round(8 * density));
            headerContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            iconContainer.setOrientation(LinearLayout.VERTICAL);
            iconContainer.setGravity(Gravity.CENTER);
            iconContainer.setPadding(0, 0, 0, 0);
            iconContainer.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }

        int iconSize = Math.round((bottom ? 40 : 44) * density);
        int iconMargin = Math.round((bottom ? 4 : 6) * density);
        for (int i = 0; i < iconContainer.getChildCount(); i++) {
            View icon = iconContainer.getChildAt(i);
            LinearLayout.LayoutParams params = (LinearLayout.LayoutParams) icon.getLayoutParams();
            params.width = iconSize;
            params.height = iconSize;
            params.leftMargin = 0;
            params.rightMargin = 0;
            params.topMargin = 0;
            params.bottomMargin = 0;
            if (bottom) {
                params.rightMargin = i == iconContainer.getChildCount() - 1 ? 0 : iconMargin;
            } else {
                params.bottomMargin = i == iconContainer.getChildCount() - 1 ? 0 : iconMargin;
            }
            icon.setLayoutParams(params);
        }
        root.requestLayout();
        root.invalidate();
    }
}
