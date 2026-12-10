package com.carplay.dash;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import android.support.customtabs.CustomTabsIntent;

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

    enum Result { CHROME, OTHER, FAILED }

    static boolean isYoutubeInstalled(Activity activity) {
        try {
            activity.getPackageManager().getPackageInfo("com.google.android.youtube", 0);
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    static Result open(Activity activity, String url) {
        return open(activity, url, true);
    }

    static Result openChromeOnly(Activity activity, String url) {
        return open(activity, url, false);
    }

    private static Result open(Activity activity, String url, boolean allowFallback) {
        Uri uri = Uri.parse(url);
        CustomTabsIntent.Builder builder = new CustomTabsIntent.Builder();
        builder.setToolbarColor(0xFF141414);
        builder.setShowTitle(true);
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

        if (!allowFallback) return Result.FAILED;
        customTabsIntent.intent.setPackage(null);
        try {
            customTabsIntent.launchUrl(activity, uri);
            return Result.OTHER;
        } catch (RuntimeException ignored) {
            return Result.FAILED;
        }
    }
}
