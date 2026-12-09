package com.carplay.dash;

import android.net.Uri;
import android.os.Handler;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * بحث خفيف في بيانات OpenStreetMap دون مفتاح API.
 * Nominatim للبحث بالاسم، وOverpass للأماكن القريبة.
 */
final class OsmGeocoder {
    static final String CATEGORY_ALL = "all";
    static final String CATEGORY_FOOD = "food";
    static final String CATEGORY_FUEL = "fuel";
    static final String CATEGORY_COFFEE = "coffee";
    static final String CATEGORY_SHOPPING = "shopping";
    static final String CATEGORY_HEALTH = "health";

    interface Callback {
        void onResults(List<OsmPlace> places);
        void onError(String message);
    }

    private static final String TAG = "OsmGeocoder";
    private static final String USER_AGENT =
            "CarDash/1.1 (personal Android navigation; OpenStreetMap)";
    private static final String NOMINATIM =
            "https://nominatim.openstreetmap.org/search";
    private static final String[] OVERPASS_ENDPOINTS = {
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass.openstreetmap.fr/api/interpreter"
    };
    private static final Pattern COORD_PAIR = Pattern.compile(
            "(?<![\\d.])(-?\\d{1,3}(?:\\.\\d+)?)\\s*[,;]\\s*(-?\\d{1,3}(?:\\.\\d+)?)(?![\\d.])");
    private static final Pattern GOOGLE_3D_4D = Pattern.compile(
            "!3d(-?\\d{1,3}(?:\\.\\d+)?)!4d(-?\\d{1,3}(?:\\.\\d+)?)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern QUERY_VALUE = Pattern.compile(
            "(?:[?&](?:q|ll|destination|daddr)=)([^&]+)", Pattern.CASE_INSENSITIVE);

    private final Handler handler = new Handler();
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private long lastRequestAt;
    private volatile String cachedQuery;
    private volatile GeoPoint cachedSearchCenter;
    private volatile List<OsmPlace> cachedSearchResults;
    private volatile long cachedSearchAt;
    private volatile String cachedCategory;
    private volatile GeoPoint cachedNearbyCenter;
    private volatile List<OsmPlace> cachedNearbyResults;
    private volatile long cachedNearbyAt;

    void search(final String query, final GeoPoint around, final Callback callback) {
        if (query.equalsIgnoreCase(cachedQuery) && cachedSearchResults != null
                && (cachedSearchCenter == null || around == null
                || distanceMeters(around.latitude, around.longitude,
                        cachedSearchCenter.latitude, cachedSearchCenter.longitude) < 50000f)
                && System.currentTimeMillis() - cachedSearchAt < 5 * 60 * 1000L) {
            deliverSuccess(new ArrayList<OsmPlace>(cachedSearchResults), callback);
            return;
        }
        executor.execute(new Runnable() {
            @Override public void run() {
                try {
                    throttle();
                    StringBuilder url = new StringBuilder(NOMINATIM)
                            .append("?format=jsonv2")
                            .append("&q=").append(encode(query))
                            .append("&countrycodes=sa")
                            .append("&limit=12")
                            .append("&addressdetails=1")
                            .append("&namedetails=1")
                            .append("&accept-language=ar,en");
                    String body = request(url.toString(), null);
                    List<OsmPlace> places = parseNominatim(new JSONArray(body));
                    applyDistances(places, around);
                    cachedQuery = query;
                    cachedSearchCenter = around;
                    cachedSearchResults = new ArrayList<OsmPlace>(places);
                    cachedSearchAt = System.currentTimeMillis();
                    deliverSuccess(places, callback);
                } catch (Exception e) {
                    Log.w(TAG, "Nominatim search failed", e);
                    deliverError(callback);
                }
            }
        });
    }

    void nearby(final GeoPoint center, final String category, final Callback callback) {
        if (center == null || !GeoPoint.isValid(center.latitude, center.longitude)) {
            deliverError(callback);
            return;
        }
        if (category.equals(cachedCategory) && cachedNearbyResults != null
                && cachedNearbyCenter != null
                && distanceMeters(center.latitude, center.longitude,
                        cachedNearbyCenter.latitude, cachedNearbyCenter.longitude) < 300f
                && System.currentTimeMillis() - cachedNearbyAt < 5 * 60 * 1000L) {
            deliverSuccess(new ArrayList<OsmPlace>(cachedNearbyResults), callback);
            return;
        }
        final double lat = center.latitude;
        final double lon = center.longitude;
        executor.execute(new Runnable() {
            @Override public void run() {
                Exception lastError = null;
                for (String endpoint : OVERPASS_ENDPOINTS) {
                    try {
                        throttle();
                        String query = buildOverpassQuery(lat, lon, category);
                        String body = request(endpoint, "data=" + encode(query));
                        JSONObject root = new JSONObject(body);
                        if (root.has("remark")) {
                            throw new IOException(root.optString("remark", "Overpass error"));
                        }
                        List<OsmPlace> places = parseOverpass(root.getJSONArray("elements"));
                        sortByDistance(places, center);
                        cachedCategory = category;
                        cachedNearbyCenter = center;
                        cachedNearbyResults = new ArrayList<OsmPlace>(places);
                        cachedNearbyAt = System.currentTimeMillis();
                        deliverSuccess(places, callback);
                        return;
                    } catch (Exception e) {
                        lastError = e;
                        Log.w(TAG, "Overpass endpoint failed: " + endpoint, e);
                    }
                }
                if (lastError != null) Log.w(TAG, "All Overpass endpoints failed", lastError);
                deliverError(callback);
            }
        });
    }

    void shutdown() {
        executor.shutdownNow();
    }

    private void throttle() throws InterruptedException {
        long elapsed = System.currentTimeMillis() - lastRequestAt;
        if (elapsed < 1100L) Thread.sleep(1100L - elapsed);
        lastRequestAt = System.currentTimeMillis();
    }

    private String buildOverpassQuery(double lat, double lon, String category) {
        String around = "around:4000," + lat + "," + lon;
        String filter;
        if (CATEGORY_FOOD.equals(category)) {
            filter = "nwr(" + around + ")[\"amenity\"~\"^(restaurant|fast_food|food_court)$\"];";
        } else if (CATEGORY_FUEL.equals(category)) {
            filter = "nwr(" + around + ")[\"amenity\"=\"fuel\"];";
        } else if (CATEGORY_COFFEE.equals(category)) {
            filter = "nwr(" + around + ")[\"amenity\"=\"cafe\"];";
        } else if (CATEGORY_SHOPPING.equals(category)) {
            filter = "nwr(" + around + ")[\"shop\"~\"^(mall|supermarket|convenience|department_store|clothes|electronics)$\"];";
        } else if (CATEGORY_HEALTH.equals(category)) {
            filter = "nwr(" + around + ")[\"amenity\"~\"^(pharmacy|hospital|clinic|doctors|dentist)$\"];";
        } else {
            filter = "nwr(" + around + ")[\"amenity\"~\"^(restaurant|fast_food|cafe|fuel|pharmacy|hospital|clinic|bank|bus_station)$\"];"
                    + "nwr(" + around + ")[\"shop\"~\"^(mall|supermarket|convenience)$\"];"
                    + "nwr(" + around + ")[\"tourism\"~\"^(hotel|museum|attraction)$\"];";
        }
        return "[out:json][timeout:12];(" + filter + ");out center 70;";
    }

    private List<OsmPlace> parseNominatim(JSONArray array) throws JSONException {
        List<OsmPlace> result = new ArrayList<OsmPlace>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            OsmPlace place = new OsmPlace();
            place.id = item.optString("osm_type", "") + "/" + item.optString("osm_id", "");
            place.name = item.optString("name", "");
            place.address = item.optString("display_name", "");
            place.category = item.optString("class", "");
            place.subtype = item.optString("type", "");
            place.latitude = item.optDouble("lat", Double.NaN);
            place.longitude = item.optDouble("lon", Double.NaN);
            if (GeoPoint.isValid(place.latitude, place.longitude)) result.add(place);
        }
        return result;
    }

    private List<OsmPlace> parseOverpass(JSONArray array) throws JSONException {
        List<OsmPlace> result = new ArrayList<OsmPlace>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.getJSONObject(i);
            JSONObject tags = item.optJSONObject("tags");
            if (tags == null) continue;
            OsmPlace place = new OsmPlace();
            place.id = item.optString("type", "") + "/" + item.optString("id", "");
            place.name = tags.optString("name", tags.optString("name:ar", ""));
            place.latitude = item.optDouble("lat", Double.NaN);
            place.longitude = item.optDouble("lon", Double.NaN);
            if (!GeoPoint.isValid(place.latitude, place.longitude)) {
                JSONObject center = item.optJSONObject("center");
                if (center != null) {
                    place.latitude = center.optDouble("lat", Double.NaN);
                    place.longitude = center.optDouble("lon", Double.NaN);
                }
            }
            if (!GeoPoint.isValid(place.latitude, place.longitude)) continue;
            place.category = tags.optString("shop", tags.optString("tourism",
                    tags.optString("amenity", "")));
            place.subtype = tags.optString("shop", tags.optString("tourism",
                    tags.optString("amenity", "")));
            if (place.category.length() == 0) {
                place.category = tags.optString("historic", "");
                place.subtype = place.category;
            }
            place.address = buildAddress(tags);
            result.add(place);
        }
        return result;
    }

    private String buildAddress(JSONObject tags) {
        String house = tags.optString("addr:housenumber", "");
        String street = tags.optString("addr:street", "");
        String city = tags.optString("addr:city", tags.optString("addr:district", ""));
        StringBuilder address = new StringBuilder();
        if (house.length() > 0) address.append(house).append(" ");
        if (street.length() > 0) address.append(street);
        if (address.length() > 0 && city.length() > 0) address.append("، ");
        if (city.length() > 0) address.append(city);
        return address.toString();
    }

    private void applyDistances(List<OsmPlace> places, GeoPoint origin) {
        if (origin == null) return;
        for (OsmPlace place : places) {
            place.distanceMeters = distanceMeters(origin.latitude, origin.longitude,
                    place.latitude, place.longitude);
        }
    }

    private void sortByDistance(List<OsmPlace> places, final GeoPoint origin) {
        applyDistances(places, origin);
        if (origin == null) return;
        Collections.sort(places, new Comparator<OsmPlace>() {
            @Override public int compare(OsmPlace a, OsmPlace b) {
                if (a.distanceMeters < b.distanceMeters) return -1;
                if (a.distanceMeters > b.distanceMeters) return 1;
                return 0;
            }
        });
    }

    static float distanceMeters(double lat1, double lon1, double lat2, double lon2) {
        final double earth = 6371000d;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2d) * Math.sin(dLat / 2d)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2d) * Math.sin(dLon / 2d);
        return (float) (earth * 2d * Math.atan2(Math.sqrt(a), Math.sqrt(Math.max(0d, 1d - a))));
    }

    private void deliverSuccess(final List<OsmPlace> places, final Callback callback) {
        if (callback == null) return;
        handler.post(new Runnable() {
            @Override public void run() {
                callback.onResults(places);
            }
        });
    }

    private void deliverError(final Callback callback) {
        if (callback == null) return;
        handler.post(new Runnable() {
            @Override public void run() {
                callback.onError("تعذّر الوصول إلى خدمة الأماكن. تحقق من الإنترنت وحاول مرة أخرى.");
            }
        });
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String request(String urlText, String postBody) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(urlText).openConnection();
        InputStream input = null;
        try {
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(16000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", USER_AGENT);
            connection.setRequestProperty("Accept", "application/json");
            if (postBody != null) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                byte[] data = postBody.getBytes("UTF-8");
                connection.setFixedLengthStreamingMode(data.length);
                OutputStream output = connection.getOutputStream();
                try {
                    output.write(data);
                } finally {
                    output.close();
                }
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            input = connection.getInputStream();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) {
                output.write(buffer, 0, count);
                if (output.size() > 2 * 1024 * 1024) throw new IOException("Response too large");
            }
            return output.toString("UTF-8");
        } finally {
            if (input != null) try { input.close(); } catch (IOException ignored) { }
            connection.disconnect();
        }
    }

    /** يقبل lat,lng أو روابط Google وgeo: وروابط مشاركة الموقع. */
    static GeoPoint parseCoordinates(String input) {
        if (input == null) return null;
        String text = input.trim();
        if (text.length() == 0) return null;

        Matcher queryMatcher = QUERY_VALUE.matcher(text);
        if (queryMatcher.find()) {
            String value = Uri.decode(queryMatcher.group(1));
            GeoPoint parsed = parsePair(value);
            if (parsed != null) return parsed;
        }

        Matcher googleMatcher = GOOGLE_3D_4D.matcher(text);
        if (googleMatcher.find()) {
            GeoPoint parsed = makePoint(googleMatcher.group(1), googleMatcher.group(2));
            if (parsed != null) return parsed;
        }

        return parsePair(text);
    }

    private static GeoPoint parsePair(String text) {
        Matcher matcher = COORD_PAIR.matcher(text);
        if (matcher.find()) return makePoint(matcher.group(1), matcher.group(2));
        return null;
    }

    private static GeoPoint makePoint(String lat, String lon) {
        try {
            double latitude = Double.parseDouble(lat);
            double longitude = Double.parseDouble(lon);
            return GeoPoint.isValid(latitude, longitude)
                    ? new GeoPoint(latitude, longitude) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** يستخرج قيمة q من رابط خرائط إذا كانت اسماً وليست إحداثيات. */
    static String extractQueryValue(String input) {
        if (input == null) return "";
        Matcher matcher = QUERY_VALUE.matcher(input);
        if (!matcher.find()) return "";
        try {
            return URLDecoder.decode(matcher.group(1), "UTF-8").trim();
        } catch (Exception e) {
            return matcher.group(1).trim();
        }
    }
}
