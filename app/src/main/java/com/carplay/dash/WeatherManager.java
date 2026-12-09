package com.carplay.dash;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.util.Log;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** درجة الحرارة الحالية من Open-Meteo بدون مفتاح API. */
final class WeatherManager {
    interface Callback {
        void onTemperature(float celsius);
        void onUnavailable();
    }

    private static final String TAG = "WeatherManager";
    private static final String PREFS = "weather";
    private final Handler handler = new Handler();
    private volatile boolean closed;
    private final java.util.concurrent.ExecutorService executor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    void request(final Context context, final GeoPoint point, final Callback callback) {
        if (closed || callback == null) return;
        if (point == null) {
            deliverUnavailable(callback);
            return;
        }
        final SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long age = System.currentTimeMillis() - prefs.getLong("at", 0);
        float distance = OsmGeocoder.distanceMeters(point.latitude, point.longitude,
                prefs.getFloat("lat", 0f), prefs.getFloat("lon", 0f));
        if (age >= 0 && age < 30 * 60 * 1000L && distance < 5000f
                && prefs.contains("temp")) {
            handler.post(new Runnable() {
                @Override public void run() {
                    if (!closed) callback.onTemperature(prefs.getFloat("temp", 0f));
                }
            });
            return;
        }

        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    String url = "https://api.open-meteo.com/v1/forecast?latitude="
                            + point.latitude + "&longitude=" + point.longitude
                            + "&current=temperature_2m&timezone=auto";
                    HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
                    connection.setConnectTimeout(9000);
                    connection.setReadTimeout(12000);
                    connection.setRequestProperty("User-Agent", "CarDash/1.1 (Android dashboard)");
                    connection.setRequestProperty("Accept", "application/json");
                    InputStream input = null;
                    try {
                        int code = connection.getResponseCode();
                        if (code < 200 || code >= 300) throw new java.io.IOException("HTTP " + code);
                        input = connection.getInputStream();
                        ByteArrayOutputStream output = new ByteArrayOutputStream();
                        byte[] buffer = new byte[4096];
                        int count;
                        while ((count = input.read(buffer)) != -1) output.write(buffer, 0, count);
                        JSONObject root = new JSONObject(output.toString("UTF-8"));
                        JSONObject current = root.getJSONObject("current");
                        final float temperature = (float) current.getDouble("temperature_2m");
                        prefs.edit().putFloat("temp", temperature)
                                .putFloat("lat", (float) point.latitude)
                                .putFloat("lon", (float) point.longitude)
                                .putLong("at", System.currentTimeMillis()).apply();
                        handler.post(new Runnable() {
                            @Override public void run() {
                                if (!closed) callback.onTemperature(temperature);
                            }
                        });
                    } finally {
                        if (input != null) try { input.close(); } catch (Exception ignored) { }
                        connection.disconnect();
                    }
                } catch (Exception e) {
                    Log.w(TAG, "Weather request failed", e);
                    deliverUnavailable(callback);
                }
            }
        });
    }

    void shutdown() {
        closed = true;
        handler.removeCallbacksAndMessages(null);
        executor.shutdownNow();
    }

    private void deliverUnavailable(final Callback callback) {
        handler.post(new Runnable() {
            @Override public void run() {
                if (!closed) callback.onUnavailable();
            }
        });
    }
}
