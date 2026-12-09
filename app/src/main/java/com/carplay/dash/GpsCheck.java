package com.carplay.dash;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.location.GpsSatellite;
import android.location.GpsStatus;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;

/** نافذة تبيّن هل تصل إشارة GPS إلى أندرويد. استدعِها بعد منح إذن الموقع الدقيق. */
@SuppressWarnings("deprecation") // GpsStatus: المتاح على الأجهزة القديمة
final class GpsCheck implements LocationListener, GpsStatus.Listener {

    private final LocationManager lm;
    private final AlertDialog dialog;
    private int seen, used;
    private float accuracy = -1;

    static void show(Activity a) {
        new GpsCheck(a);
    }

    private GpsCheck(Activity a) {
        lm = (LocationManager) a.getSystemService(Context.LOCATION_SERVICE);
        dialog = new AlertDialog.Builder(a)
                .setTitle("فحص GPS")
                .setMessage("...")
                .setPositiveButton("إغلاق", null)
                .create();
        if (lm == null) {
            dialog.setMessage("خدمة الموقع غير متاحة على هذا الجهاز");
            showStyled();
            return;
        }
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                lm.removeUpdates(GpsCheck.this);
                lm.removeGpsStatusListener(GpsCheck.this);
            }
        });
        showStyled();
        if (!lm.getAllProviders().contains(LocationManager.GPS_PROVIDER)) {
            dialog.setMessage("أندرويد في هذه الشاشة لا يرى أي جهاز GPS");
            return;
        }
        lm.addGpsStatusListener(this);
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000, 0, this);
        refresh();
    }

    private void showStyled() {
        dialog.show();
        ThemeManager.applyDialog(dialog);
        Fonts.apply(dialog.getWindow().getDecorView());
    }

    private void refresh() {
        String text = "GPS: " + (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                ? "مفعّل" : "مغلق (فعّله من الإعدادات)")
                + "\nالأقمار الظاهرة: " + seen
                + "\nالأقمار المستخدمة: " + used
                + "\nالموقع: " + (accuracy < 0 ? "لم يتحدد بعد"
                : "تحدد (دقة " + Math.round(accuracy) + " متر)")
                + "\n\nانتظر دقيقتين والسيارة في مكان مكشوف.";
        dialog.setMessage(text);
    }

    @Override
    public void onGpsStatusChanged(int event) {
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
        refresh();
    }

    @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
    @Override public void onProviderEnabled(String provider) { refresh(); }
    @Override public void onProviderDisabled(String provider) { refresh(); }
}
