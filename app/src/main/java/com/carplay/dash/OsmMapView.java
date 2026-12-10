package com.carplay.dash;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Handler;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * خريطة أصلية خفيفة مبنية على Canvas وبلاطات OpenStreetMap.
 * لا تستخدم WebView أو JavaScript، لذلك لا تتأثر بقدم محرك Chrome في الجهاز.
 */
public final class OsmMapView extends View implements OsmTileCache.Listener {
    interface Listener {
        void onFollowModeChanged(boolean following);
        void onPlaceSelected(OsmPlace place);
        void onMapAvailable();
        void onMapUnavailable();
    }

    private static final int MIN_ZOOM = 3;
    private static final int MAX_ZOOM = 19;
    private static final int TILE_SIZE = OsmTileCache.TILE_SIZE;
    private static final double MAX_LATITUDE = 85.05112878d;
    private static final double EARTH_RADIUS = 6378137d;

    private final float density;
    private final Handler handler = new Handler();
    private final OsmTileCache tileCache;
    private final Paint tilePaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint backgroundPaint = new Paint();
    private final Paint placeholderPaint = new Paint();
    private final Paint markerBorderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerFillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint markerTextPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint accuracyPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint locationPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint attributionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path locationArrow = new Path();
    private final Set<OsmTileCache.TileKey> failedTiles =
            new HashSet<OsmTileCache.TileKey>();
    private final List<OsmPlace> places = new ArrayList<OsmPlace>();

    private double centerLatitude = 24.7136d;
    private double centerLongitude = 46.6753d;
    private int zoom = 14;
    private GeoPoint currentLocation;
    private double displayLatitude = 24.7136d;
    private double displayLongitude = 46.6753d;
    private float targetBearing;
    private float displayBearing;
    private boolean hasBearing;
    private boolean following = true;
    private boolean initializedFromLocation;
    private boolean destroyed;
    private boolean errorNotified;
    private Listener listener;

    private float downX;
    private float downY;
    private float lastX;
    private float lastY;
    private boolean moved;
    private boolean multiTouch;
    private long lastTapUpAt;
    private float lastTapX;
    private float lastTapY;
    private float pinchStartDistance;
    private int pinchStartZoom;
    private GeoPoint pinchAnchor;

    private final Runnable locationAnimation = new Runnable() {
        @Override public void run() {
            if (destroyed || currentLocation == null) return;
            long elapsed = SystemClock.uptimeMillis() - animationStartedAt;
            float progress = Math.min(1f, (float) elapsed / 260f);
            float eased = 1f - (1f - progress) * (1f - progress);
            displayLatitude = animationFromLat
                    + (currentLocation.latitude - animationFromLat) * eased;
            displayLongitude = animationFromLon
                    + (currentLocation.longitude - animationFromLon) * eased;
            displayBearing = animationFromBearing
                    + shortestAngle(animationFromBearing, targetBearing) * eased;
            invalidate();
            if (progress < 1f) handler.postDelayed(this, 33L);
        }
    };
    private long animationStartedAt;
    private double animationFromLat;
    private double animationFromLon;
    private float animationFromBearing;

    public OsmMapView(Context context) {
        this(context, null);
    }

    public OsmMapView(Context context, AttributeSet attributes) {
        super(context, attributes);
        density = getResources().getDisplayMetrics().density;
        // بعض وحدات GPU القديمة في شاشات السيارات والمحاكيات لا ترسم Bitmaps داخل Canvas بشكل صحيح.
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        tileCache = new OsmTileCache(context);
        setBackgroundColor(0xFFE5E7EB);

        backgroundPaint.setColor(0xFFE5E7EB);
        placeholderPaint.setColor(0xFFD1D5DB);
        placeholderPaint.setStyle(Paint.Style.FILL);
        markerBorderPaint.setColor(Color.WHITE);
        markerBorderPaint.setStyle(Paint.Style.FILL);
        markerTextPaint.setColor(Color.WHITE);
        markerTextPaint.setTextSize(10f * density);
        markerTextPaint.setTypeface(Fonts.bold(context));
        markerTextPaint.setTextAlign(Paint.Align.CENTER);
        accuracyPaint.setColor(0x330A84FF);
        accuracyPaint.setStyle(Paint.Style.FILL);
        locationPaint.setColor(0xFF0A84FF);
        locationPaint.setStyle(Paint.Style.FILL);
        attributionPaint.setColor(0xFF111827);
        attributionPaint.setTextSize(9f * density);
        attributionPaint.setTypeface(Fonts.medium(context));
        attributionPaint.setShadowLayer(2f * density, 0f, 0f, Color.WHITE);
    }

    void setListener(Listener listener) {
        this.listener = listener;
    }

    @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        if (!initializedFromLocation && currentLocation != null) {
            setCenter(currentLocation.latitude, currentLocation.longitude);
            initializedFromLocation = true;
        }
    }

    GeoPoint getCurrentLocation() {
        return currentLocation;
    }

    GeoPoint getCenter() {
        return new GeoPoint(centerLatitude, centerLongitude);
    }

    void setLocation(GeoPoint location) {
        if (location == null || !GeoPoint.isValid(location.latitude, location.longitude)) return;
        GeoPoint previous = currentLocation;
        currentLocation = location;
        float newBearing = targetBearing;
        if (location.hasBearing) {
            newBearing = location.bearing;
        } else if (previous != null) {
            float distance = OsmGeocoder.distanceMeters(previous.latitude, previous.longitude,
                    location.latitude, location.longitude);
            if (distance > 2f) {
                newBearing = calculateBearing(previous.latitude, previous.longitude,
                        location.latitude, location.longitude);
            }
        }
        targetBearing = newBearing;
        boolean movedFarEnoughForBearing = previous != null
                && OsmGeocoder.distanceMeters(previous.latitude, previous.longitude,
                        location.latitude, location.longitude) > 2f;
        hasBearing = location.hasBearing || movedFarEnoughForBearing;

        if (following) {
            handler.removeCallbacks(locationAnimation);
            displayLatitude = location.latitude;
            displayLongitude = location.longitude;
            displayBearing = targetBearing;
            setCenter(location.latitude, location.longitude);
            initializedFromLocation = true;
        } else if (distanceMoved(new GeoPoint(displayLatitude, displayLongitude), location)) {
            animateLocation(location);
        }
        invalidate();
    }

    void setPlaces(List<OsmPlace> newPlaces) {
        places.clear();
        if (newPlaces != null) {
            places.addAll(newPlaces);
            for (OsmPlace place : places) place.selected = false;
        }
        invalidate();
    }

    void selectPlace(OsmPlace place, boolean center) {
        for (OsmPlace item : places) item.selected = item == place;
        if (place != null) {
            if (center) {
                setFollowing(false);
                setCenter(place.latitude, place.longitude);
            }
            if (listener != null) listener.onPlaceSelected(place);
        }
        invalidate();
    }

    void clearSelection() {
        for (OsmPlace item : places) item.selected = false;
        invalidate();
    }

    void centerOn(double latitude, double longitude) {
        setFollowing(false);
        setCenter(latitude, longitude);
        invalidate();
    }

    void centerOn(GeoPoint point) {
        if (point != null) centerOn(point.latitude, point.longitude);
    }

    void followLocation() {
        if (currentLocation == null) return;
        setFollowing(true);
        if (zoom < 15) zoom = 16;
        setCenter(currentLocation.latitude, currentLocation.longitude);
        displayLatitude = currentLocation.latitude;
        displayLongitude = currentLocation.longitude;
        invalidate();
    }

    void setFollowing(boolean value) {
        if (following == value) return;
        following = value;
        if (listener != null) listener.onFollowModeChanged(following);
    }

    boolean isFollowing() {
        return following;
    }

    void zoomIn() {
        zoomAt(zoom + 1, getWidth() / 2f, getHeight() / 2f);
    }

    void zoomOut() {
        zoomAt(zoom - 1, getWidth() / 2f, getHeight() / 2f);
    }

    void reloadTiles() {
        failedTiles.clear();
        errorNotified = false;
        invalidate();
    }

    void diagnose(OsmTileCache.DiagnosticsCallback callback) {
        double[] center = project(centerLatitude, centerLongitude);
        int tilesAtZoom = 1 << zoom;
        int x = ((int) Math.floor(center[0] / TILE_SIZE) % tilesAtZoom + tilesAtZoom) % tilesAtZoom;
        int y = (int) Math.floor(center[1] / TILE_SIZE);
        tileCache.diagnose(zoom, x, y, callback);
    }

    String getDebugState() {
        return "center=" + String.format(java.util.Locale.US, "%.6f,%.6f",
                centerLatitude, centerLongitude)
                + ", zoom=" + zoom + ", view=" + getWidth() + "x" + getHeight()
                + ", failedTiles=" + failedTiles.size();
    }

    String getCacheStats() {
        return tileCache.getStats();
    }

    void clearCache() {
        tileCache.clearCache();
        failedTiles.clear();
        errorNotified = false;
        invalidate();
    }

    void shutdown() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        tileCache.shutdown();
    }

    private void animateLocation(GeoPoint location) {
        handler.removeCallbacks(locationAnimation);
        animationFromLat = displayLatitude;
        animationFromLon = displayLongitude;
        animationFromBearing = displayBearing;
        animationStartedAt = SystemClock.uptimeMillis();
        handler.post(locationAnimation);
    }

    private boolean distanceMoved(GeoPoint a, GeoPoint b) {
        return OsmGeocoder.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude) > 0.2f;
    }

    private float calculateBearing(double lat1, double lon1, double lat2, double lon2) {
        double latitude1 = Math.toRadians(lat1);
        double latitude2 = Math.toRadians(lat2);
        double deltaLongitude = Math.toRadians(lon2 - lon1);
        double y = Math.sin(deltaLongitude) * Math.cos(latitude2);
        double x = Math.cos(latitude1) * Math.sin(latitude2)
                - Math.sin(latitude1) * Math.cos(latitude2) * Math.cos(deltaLongitude);
        return (float) Math.toDegrees(Math.atan2(y, x));
    }

    private static float shortestAngle(float from, float to) {
        float difference = (to - from) % 360f;
        if (difference > 180f) difference -= 360f;
        if (difference < -180f) difference += 360f;
        return difference;
    }

    private void setCenter(double latitude, double longitude) {
        centerLatitude = Math.max(-MAX_LATITUDE, Math.min(MAX_LATITUDE, latitude));
        if (longitude > 180d || longitude < -180d) {
            centerLongitude = ((longitude + 180d) % 360d + 360d) % 360d - 180d;
        } else {
            centerLongitude = longitude;
        }
    }

    private void setCenterWorld(double worldX, double worldY) {
        double worldSize = TILE_SIZE * Math.pow(2d, zoom);
        centerLongitude = worldX / worldSize * 360d - 180d;
        double mercator = Math.PI - 2d * Math.PI * worldY / worldSize;
        centerLatitude = Math.toDegrees(Math.atan(Math.sinh(mercator)));
        setCenter(centerLatitude, centerLongitude);
    }

    private double[] project(double latitude, double longitude) {
        double worldSize = TILE_SIZE * Math.pow(2d, zoom);
        return new double[]{projectX(longitude, worldSize), projectY(latitude, worldSize)};
    }

    private double projectX(double longitude, double worldSize) {
        return (longitude + 180d) / 360d * worldSize;
    }

    private double projectY(double latitude, double worldSize) {
        double sin = Math.sin(Math.toRadians(Math.max(-MAX_LATITUDE,
                Math.min(MAX_LATITUDE, latitude))));
        return (0.5d - Math.log((1d + sin) / (1d - sin)) / (4d * Math.PI)) * worldSize;
    }

    private GeoPoint unproject(double worldX, double worldY) {
        double worldSize = TILE_SIZE * Math.pow(2d, zoom);
        double longitude = worldX / worldSize * 360d - 180d;
        double mercator = Math.PI - 2d * Math.PI * worldY / worldSize;
        double latitude = Math.toDegrees(Math.atan(Math.sinh(mercator)));
        return new GeoPoint(latitude, longitude);
    }

    private double[] screenToWorld(float screenX, float screenY) {
        double[] center = project(centerLatitude, centerLongitude);
        return new double[]{center[0] + screenX - getWidth() / 2f,
                center[1] + screenY - getHeight() / 2f};
    }

    private GeoPoint screenToLatLng(float screenX, float screenY) {
        double[] world = screenToWorld(screenX, screenY);
        return unproject(world[0], world[1]);
    }

    private double[] latLngToScreen(double latitude, double longitude) {
        double[] point = project(latitude, longitude);
        double[] center = project(centerLatitude, centerLongitude);
        return new double[]{point[0] - center[0] + getWidth() / 2f,
                point[1] - center[1] + getHeight() / 2f};
    }

    private void zoomAt(int requestedZoom, float focusX, float focusY) {
        int newZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, requestedZoom));
        if (newZoom == zoom || getWidth() == 0 || getHeight() == 0) return;
        GeoPoint anchor = screenToLatLng(focusX, focusY);
        zoom = newZoom;
        double[] anchorWorld = project(anchor.latitude, anchor.longitude);
        setCenterWorld(anchorWorld[0] - (focusX - getWidth() / 2f),
                anchorWorld[1] - (focusY - getHeight() / 2f));
        invalidate();
    }

    private void zoomAround(int requestedZoom, GeoPoint anchor, float focusX, float focusY) {
        int newZoom = Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, requestedZoom));
        if (newZoom == zoom) return;
        zoom = newZoom;
        double[] anchorWorld = project(anchor.latitude, anchor.longitude);
        setCenterWorld(anchorWorld[0] - (focusX - getWidth() / 2f),
                anchorWorld[1] - (focusY - getHeight() / 2f));
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (getWidth() == 0 || getHeight() == 0) return;
        drawTiles(canvas);
        drawPlaces(canvas);
        drawCurrentLocation(canvas);
        drawAttribution(canvas);
    }

    private void drawTiles(Canvas canvas) {
        double[] center = project(centerLatitude, centerLongitude);
        double left = center[0] - getWidth() / 2f;
        double top = center[1] - getHeight() / 2f;
        int firstX = (int) Math.floor(left / TILE_SIZE);
        int firstY = (int) Math.floor(top / TILE_SIZE);
        int lastX = (int) Math.floor((left + getWidth()) / TILE_SIZE);
        int lastY = (int) Math.floor((top + getHeight()) / TILE_SIZE);
        int tilesAtZoom = 1 << zoom;

        canvas.drawRect(0f, 0f, getWidth(), getHeight(), backgroundPaint);
        for (int tileY = firstY; tileY <= lastY; tileY++) {
            if (tileY < 0 || tileY >= tilesAtZoom) continue;
            for (int tileX = firstX; tileX <= lastX; tileX++) {
                int wrappedX = ((tileX % tilesAtZoom) + tilesAtZoom) % tilesAtZoom;
                OsmTileCache.TileKey key = new OsmTileCache.TileKey(zoom, wrappedX, tileY);
                float drawX = (float) (tileX * TILE_SIZE - left);
                float drawY = (float) (tileY * TILE_SIZE - top);
                Bitmap bitmap = tileCache.getFromMemory(key);
                if (bitmap != null && !bitmap.isRecycled()) {
                    canvas.drawBitmap(bitmap, drawX, drawY, tilePaint);
                } else {
                    canvas.drawRect(drawX, drawY, drawX + TILE_SIZE, drawY + TILE_SIZE,
                            placeholderPaint);
                    if (!failedTiles.contains(key)) tileCache.load(key, this);
                }
            }
        }
    }

    private void drawPlaces(Canvas canvas) {
        float radius = 8f * density;
        double[] center = project(centerLatitude, centerLongitude);
        double worldSize = TILE_SIZE * Math.pow(2d, zoom);
        for (OsmPlace place : places) {
            float x = (float) (projectX(place.longitude, worldSize) - center[0]
                    + getWidth() / 2f);
            float y = (float) (projectY(place.latitude, worldSize) - center[1]
                    + getHeight() / 2f);
            if (x < -radius * 2 || x > getWidth() + radius * 2
                    || y < -radius * 2 || y > getHeight() + radius * 2) {
                continue;
            }
            if (place.selected) {
                markerFillPaint.setColor(0x330A84FF);
                canvas.drawCircle(x, y, radius * 2.2f, markerFillPaint);
            }
            markerBorderPaint.setColor(Color.WHITE);
            canvas.drawCircle(x, y, radius + 2f * density, markerBorderPaint);
            markerFillPaint.setColor(place.getMarkerColor());
            canvas.drawCircle(x, y, radius, markerFillPaint);
            String label = place.getKindLabel();
            if (label.length() > 2) label = label.substring(0, 2);
            canvas.drawText(label, x, y + 3.5f * density, markerTextPaint);
        }
    }

    private void drawCurrentLocation(Canvas canvas) {
        if (currentLocation == null) return;
        double[] screen = latLngToScreen(displayLatitude, displayLongitude);
        float x = (float) screen[0];
        float y = (float) screen[1];
        if (x < -150f || x > getWidth() + 150f || y < -150f || y > getHeight() + 150f) return;

        if (currentLocation.hasAccuracy && currentLocation.accuracy > 0f) {
            double[] center = project(displayLatitude, displayLongitude);
            double worldSize = TILE_SIZE * Math.pow(2d, zoom);
            double metersPerPixel = Math.cos(Math.toRadians(displayLatitude))
                    * 2d * Math.PI * EARTH_RADIUS / worldSize;
            float radius = (float) (currentLocation.accuracy / Math.max(0.01d, metersPerPixel));
            radius = Math.max(12f * density, Math.min(140f * density, radius));
            canvas.drawCircle(x, y, radius, accuracyPaint);
        }

        locationArrow.reset();
        locationArrow.moveTo(0f, -13f * density);
        locationArrow.lineTo(9f * density, 10f * density);
        locationArrow.lineTo(0f, 6f * density);
        locationArrow.lineTo(-9f * density, 10f * density);
        locationArrow.close();
        canvas.save();
        canvas.translate(x, y);
        if (hasBearing) canvas.rotate(displayBearing);
        markerBorderPaint.setColor(Color.WHITE);
        canvas.drawCircle(0f, 0f, 12f * density, markerBorderPaint);
        locationPaint.setColor(0xFF0A84FF);
        canvas.drawCircle(0f, 0f, 9f * density, locationPaint);
        canvas.drawPath(locationArrow, markerBorderPaint);
        canvas.restore();
    }

    private void drawAttribution(Canvas canvas) {
        String text = "© OpenStreetMap contributors • Esri, HERE, Garmin, GIS User Community";
        float padding = 6f * density;
        float x = getWidth() - padding - attributionPaint.measureText(text);
        float y = getHeight() - padding;
        canvas.drawText(text, x, y, attributionPaint);
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downX = lastX = event.getX();
            downY = lastY = event.getY();
            moved = false;
            multiTouch = false;
            pinchAnchor = null;
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            multiTouch = true;
            moved = true;
            pinchStartDistance = pointerDistance(event);
            pinchStartZoom = zoom;
            float[] middle = pointerMiddle(event);
            pinchAnchor = screenToLatLng(middle[0], middle[1]);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (event.getPointerCount() >= 2) {
                multiTouch = true;
                float[] middle = pointerMiddle(event);
                float distance = pointerDistance(event);
                if (pinchAnchor != null && pinchStartDistance > 0f && distance > 0f) {
                    float targetZoom = pinchStartZoom
                            + (float) (Math.log(distance / pinchStartDistance) / Math.log(2d));
                    zoomAround(Math.round(targetZoom), pinchAnchor, middle[0], middle[1]);
                }
                return true;
            }
            float x = event.getX();
            float y = event.getY();
            float deltaX = x - lastX;
            float deltaY = y - lastY;
            if (!multiTouch) {
                if (Math.abs(x - downX) > ViewConfiguration.get(getContext()).getScaledTouchSlop()
                        || Math.abs(y - downY) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                    moved = true;
                }
                if (moved) {
                    setFollowing(false);
                    panBy(deltaX, deltaY);
                }
            }
            lastX = x;
            lastY = y;
            return true;
        }
        if (action == MotionEvent.ACTION_POINTER_UP) {
            int lifted = event.getActionIndex();
            if (event.getPointerCount() > 2) {
                int first = lifted == 0 ? 1 : 0;
                int second = lifted <= 1 ? 2 : 1;
                float dx = event.getX(first) - event.getX(second);
                float dy = event.getY(first) - event.getY(second);
                pinchStartDistance = (float) Math.sqrt(dx * dx + dy * dy);
                pinchStartZoom = zoom;
                pinchAnchor = screenToLatLng((event.getX(first) + event.getX(second)) / 2f,
                        (event.getY(first) + event.getY(second)) / 2f);
                lastX = event.getX(first);
                lastY = event.getY(first);
                downX = lastX;
                downY = lastY;
                return true;
            }
            int remaining = event.getPointerCount() == 2 ? (lifted == 0 ? 1 : 0) : 0;
            lastX = event.getX(remaining);
            lastY = event.getY(remaining);
            downX = lastX;
            downY = lastY;
            multiTouch = false;
            pinchAnchor = null;
            return true;
        }
        if (action == MotionEvent.ACTION_UP) {
            if (!moved && !multiTouch && event.getPointerCount() == 1) {
                float x = event.getX();
                float y = event.getY();
                long now = SystemClock.uptimeMillis();
                if (now - lastTapUpAt < 320L
                        && Math.abs(x - lastTapX) < 45f * density
                        && Math.abs(y - lastTapY) < 45f * density) {
                    zoomAt(zoom + 1, x, y);
                    lastTapUpAt = 0L;
                } else {
                    lastTapUpAt = now;
                    lastTapX = x;
                    lastTapY = y;
                    handleTap(x, y);
                }
            }
            multiTouch = false;
            pinchAnchor = null;
            return true;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            multiTouch = false;
            pinchAnchor = null;
            return true;
        }
        return super.onTouchEvent(event);
    }

    private void panBy(float deltaX, float deltaY) {
        double[] world = screenToWorld(0f, 0f);
        double worldSize = TILE_SIZE * Math.pow(2d, zoom);
        double newX = world[0] - deltaX;
        double newY = world[1] - deltaY;
        newY = Math.max(0d, Math.min(worldSize, newY));
        setCenterWorld(newX, newY);
        invalidate();
    }

    private float pointerDistance(MotionEvent event) {
        float dx = event.getX(0) - event.getX(1);
        float dy = event.getY(0) - event.getY(1);
        return (float) Math.sqrt(dx * dx + dy * dy);
    }

    private float[] pointerMiddle(MotionEvent event) {
        return new float[]{(event.getX(0) + event.getX(1)) / 2f,
                (event.getY(0) + event.getY(1)) / 2f};
    }

    private void handleTap(float x, float y) {
        OsmPlace nearest = null;
        float nearestDistance = 28f * density;
        for (OsmPlace place : places) {
            double[] screen = latLngToScreen(place.latitude, place.longitude);
            float dx = (float) screen[0] - x;
            float dy = (float) screen[1] - y;
            float distance = (float) Math.sqrt(dx * dx + dy * dy);
            if (distance < nearestDistance) {
                nearestDistance = distance;
                nearest = place;
            }
        }
        if (nearest != null) selectPlace(nearest, false);
    }

    @Override public void onTileFinished(OsmTileCache.TileKey key, Bitmap bitmap) {
        if (destroyed) return;
        if (bitmap == null) {
            failedTiles.add(key);
            if (!errorNotified && listener != null) {
                errorNotified = true;
                listener.onMapUnavailable();
            }
        } else {
            boolean hadFailures = !failedTiles.isEmpty();
            failedTiles.remove(key);
            if (hadFailures && failedTiles.isEmpty() && listener != null) {
                listener.onMapAvailable();
            }
        }
        invalidate();
    }
}
