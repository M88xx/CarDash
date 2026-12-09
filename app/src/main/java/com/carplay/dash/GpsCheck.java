package com.carplay.dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.location.GpsSatellite;
import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;

import java.util.Locale;

/** نافذة تبيّن حالة مزودي الموقع وتعطّل طريق فتح إعدادات الموقع. */
@SuppressWarnings("deprecation") // GpsStatus: المتاح على الأجهزة القديمة
final class GpsCheck implements LocationListener, GpsStatus.Listener {

    private final LocationManager lm;
    private final AlertDialog dialog;
    private int seen, used;
    private float accuracy = -1;
    private long fixAt;
    private double latitude = Double.NaN;
    private double longitude = Double.NaN;

    static void show(Activity a) {
        new GpsCheck(a);
    }

    private GpsCheck(final Activity a) {
        lm = (LocationManager) a.getSystemService(Context.LOCATION_SERVICE);
        dialog = new AlertDialog.Builder(a)
                .setTitle("فحص الموقع")
                .setMessage("...")
                .setPositiveButton("إعدادات الموقع", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        try {
                            a.startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                        } catch (Exception ignored) { }
                    }
                })
                .setNegativeButton("إغلاق", null)
                .create();
        if (lm == null) {
            dialog.setMessage("خدمة الموقع غير متاحة على هذا الجهاز");
            showStyled();
            return;
        }
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                try { lm.removeUpdates(GpsCheck.this); } catch (SecurityException ignored) { }
                try { lm.removeGpsStatusListener(GpsCheck.this); } catch (SecurityException ignored) { }
            }
        });
        showStyled();
        if (Build.VERSION.SDK_INT >= 23
                && a.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED
                && a.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            dialog.setMessage("لم يُمنح التطبيق إذن الموقع. اضغط «سماح» في نافذة الإذن ثم أعد فتح الفحص.");
            return;
        }
        try {
            if (lm.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
                lm.addGpsStatusListener(this);
                lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
            }
            if (lm.getAllProviders().contains(LocationManager.NETWORK_PROVIDER)) {
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 1000, 0, this);
            }
        } catch (SecurityException e) {
            dialog.setMessage("إذن الموقع غير متاح. امنح الإذن من إعدادات التطبيق.");
            return;
        } catch (IllegalArgumentException ignored) { }
        refresh();
    }

    private void showStyled() {
        dialog.show();
        ThemeManager.applyDialog(dialog);
        Fonts.apply(dialog.getWindow().getDecorView());
    }

    private void refresh() {
        if (lm == null) return;
        String text = "GPS: " + (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                ? "مفعّل" : "مغلق أو غير متاح")
                + "\nNetwork: " + (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                ? "مفعّل" : "مغلق أو غير متاح")
                + "\nالأقمار الظاهرة: " + seen
                + "\nالأقمار المستخدمة: " + used
                + "\nالموقع: " + (fixAt == 0 ? "لم يتحدد بعد"
                : String.format(Locale.US, "%.6f, %.6f (دقة %.0f م، منذ %.0f ث)",
                        latitude, longitude, accuracy,
                        (System.currentTimeMillis() - fixAt) / 1000f))
                + "\n\nعلى المحاكي: Extended Controls ← Location، ثم أرسل إحداثيات."
                + "\nفي السيارة: فعّل الموقع وانتظر دقيقتين في مكان مكشوف.";
        dialog.setMessage(text);
    }

    @Override
    public void onGpsStatusChanged(int event) {
        if (lm == null) return;
        GpsStatus status = lm.getGpsStatus(null);
        if (status == null) return;
        seen = 0;
        used = 0;
        for (GpsSatellite s : status.getSatellites()) {
            seen++;
            if (s.usedInFix()) used++;
        }
        refresh();
    }

    @Override
    public void onLocationChanged(Location location) {
        accuracy = location.getAccuracy();
        latitude = location.getLatitude();
        longitude = location.getLongitude();
        fixAt = System.currentTimeMillis();
        refresh();
    }

    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    @Override public void onProviderEnabled(String provider) { refresh(); }
    @Override public void onProviderDisabled(String provider) { refresh(); }
}
