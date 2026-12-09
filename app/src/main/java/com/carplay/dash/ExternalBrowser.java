package com.carplay.dash;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import androidx.browser.customtabs.CustomTabsIntent;

/** يفتح محرك Chrome الحديث بواجهة Custom Tab، مع بديل للمتصفح الافتراضي. */
final class ExternalBrowser {
    private static final String CHROME = "com.android.chrome";

    private ExternalBrowser() { }

    static boolean isChromeInstalled(Activity activity) {
        try {
            activity.getPackageManager().getPackageInfo(CHROME, 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    enum Result { CHROME, FAILED }

    static Result open(Activity activity, String url) {
        Uri uri = Uri.parse(url);
        CustomTabsIntent.Builder builder = new CustomTabsIntent.Builder();
        builder.setToolbarColor(0xFF141414);
        builder.setShowTitle(true);
        builder.setUrlBarHidingEnabled(true);
        CustomTabsIntent customTabsIntent = builder.build();
        customTabsIntent.intent.putExtra(Intent.EXTRA_REFERRER,
                Uri.parse("android-app://" + activity.getPackageName()));

        // نفرض Chrome أولاً حتى لا نستخدم متصفح السيارة القديم إن كان Chrome مثبتاً.
        customTabsIntent.intent.setPackage(CHROME);
        try {
            customTabsIntent.launchUrl(activity, uri);
            return Result.CHROME;
        } catch (RuntimeException ignored) {
            // قد يكون Chrome مثبتاً لكنه لا يدعم Custom Tabs على هذا الإصدار.
        }

        return Result.FAILED;
    }
}
