package com.carplay.dash;

import android.location.Location;

/** نقطة جغرافية خفيفة تُستخدم في الخريطة والبحث. */
final class GeoPoint {
    final double latitude;
    final double longitude;
    final float accuracy;
    final float speed;
    final float bearing;
    final long time;
    final String provider;
    final boolean hasAccuracy;
    final boolean hasSpeed;
    final boolean hasBearing;

    GeoPoint(double latitude, double longitude) {
        this(latitude, longitude, 0f, 0f, 0f, 0L, "", false, false, false);
    }

    GeoPoint(double latitude, double longitude, float accuracy, float speed,
             float bearing, long time, String provider, boolean hasAccuracy,
             boolean hasSpeed, boolean hasBearing) {
        this.latitude = latitude;
        this.longitude = longitude;
        this.accuracy = accuracy;
        this.speed = speed;
        this.bearing = bearing;
        this.time = time;
        this.provider = provider;
        this.hasAccuracy = hasAccuracy;
        this.hasSpeed = hasSpeed;
        this.hasBearing = hasBearing;
    }

    static GeoPoint fromLocation(Location location) {
        return new GeoPoint(location.getLatitude(), location.getLongitude(),
                location.getAccuracy(), location.getSpeed(), location.getBearing(),
                location.getTime(), location.getProvider(), location.hasAccuracy(),
                location.hasSpeed(), location.hasBearing());
    }

    static boolean isValid(double latitude, double longitude) {
        return !Double.isNaN(latitude) && !Double.isInfinite(latitude)
                && !Double.isNaN(longitude) && !Double.isInfinite(longitude)
                && latitude >= -90d && latitude <= 90d
                && longitude >= -180d && longitude <= 180d;
    }
}
