package com.carplay.dash;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements OsmMapView.Listener {
    private static final int MODE_DASH = 0, MODE_MAPS = 1, MODE_YOUTUBE = 2;
    private static final String YT_URL = "https://m.youtube.com";
    private static final String GMAPS_PKG = "com.google.android.apps.maps";
    private static final int REQ_LOCATION = 1;

    private WebView ytWeb;
    private View mapCard, rightColumn, youtubeCard, shortcutsCard;
    private View mapOverlay, searchResultsPanel, placeDetailsPanel;
    private DockIcon btnDash, btnMaps, btnYt;
    private TextView clockView, netView, mapStatus, searchInfo, searchResultsEmpty;
    private TextView placeName, placeAddress;
    private EditText searchInput;
    private ListView searchResults;
    private OsmMapView mapView;
    private Button btnRecenter;
    private Button[] nearbyButtons;
    private String[] nearbyCategories;

    private FrameLayout fullscreenContainer;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;

    private OsmGeocoder geocoder;
    private PlaceAdapter placeAdapter;
    private LocationManager locationManager;
    private GeoPoint lastLocation;
    private OsmPlace selectedPlace;
    private boolean locationUpdatesStarted;
    private boolean locationPermissionAsked;
    private int searchRequestId;
    private String selectedCategory = OsmGeocoder.CATEGORY_ALL;

    private int mode = MODE_DASH;
    private final Handler handler = new Handler();

    /* ---------- الساعة ---------- */
    private final Runnable clockTask = new Runnable() {
        @Override public void run() {
            updateClock();
            long now = System.currentTimeMillis();
            handler.postDelayed(this, 60000 - (now % 60000) + 50);
        }
    };

    private void updateClock() {
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm";
        clockView.setText(new SimpleDateFormat(pattern, Locale.US).format(new Date()));
    }

    /* ---------- حالة الشبكة ---------- */
    private final BroadcastReceiver netReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateNetwork();
        }
    };

    private void updateNetwork() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo info = manager == null ? null : manager.getActiveNetworkInfo();
        if (info != null && info.isConnected()) {
            int type = info.getType();
            netView.setText(type == ConnectivityManager.TYPE_WIFI ? "Wi-Fi"
                    : type == ConnectivityManager.TYPE_ETHERNET ? "LAN" : "Data");
            netView.setTextColor(0xFF30D158);
        } else {
            netView.setText("Offline");
            netView.setTextColor(0xFFFF453A);
        }
    }

    /* ---------- دورة الحياة ---------- */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Tls12SocketFactory.enable();

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_main);

        mapCard = findViewById(R.id.mapCard);
        rightColumn = findViewById(R.id.rightColumn);
        youtubeCard = findViewById(R.id.youtubeCard);
        shortcutsCard = findViewById(R.id.shortcutsCard);
        mapOverlay = findViewById(R.id.mapOverlay);
        searchResultsPanel = findViewById(R.id.searchResultsPanel);
        placeDetailsPanel = findViewById(R.id.placeDetailsPanel);
        mapView = (OsmMapView) findViewById(R.id.mapView);
        ytWeb = (WebView) findViewById(R.id.ytWebView);
        clockView = (TextView) findViewById(R.id.clockView);
        netView = (TextView) findViewById(R.id.netView);
        mapStatus = (TextView) findViewById(R.id.mapStatus);
        searchInfo = (TextView) findViewById(R.id.searchInfo);
        searchResultsEmpty = (TextView) findViewById(R.id.searchResultsEmpty);
        placeName = (TextView) findViewById(R.id.placeName);
        placeAddress = (TextView) findViewById(R.id.placeAddress);
        searchInput = (EditText) findViewById(R.id.searchInput);
        searchResults = (ListView) findViewById(R.id.searchResults);
        fullscreenContainer = (FrameLayout) findViewById(R.id.fullscreenContainer);
        btnRecenter = (Button) findViewById(R.id.btnRecenter);

        btnDash = (DockIcon) findViewById(R.id.btnDash);
        btnMaps = (DockIcon) findViewById(R.id.btnMaps);
        btnYt = (DockIcon) findViewById(R.id.btnYoutube);
        btnDash.setIconType(DockIcon.DASHBOARD);
        btnMaps.setIconType(DockIcon.MAPS);
        btnYt.setIconType(DockIcon.YOUTUBE);
        btnRecenter.setSelected(true);

        geocoder = new OsmGeocoder();
        placeAdapter = new PlaceAdapter();
        searchResults.setAdapter(placeAdapter);
        searchResults.setEmptyView(searchResultsEmpty);
        mapView.setListener(this);

        btnDash.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { setMode(MODE_DASH); }
        });
        btnMaps.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { setMode(MODE_MAPS); }
        });
        btnYt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { setMode(MODE_YOUTUBE); }
        });

        findViewById(R.id.btnOpenGmaps).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openNavigationForCurrentTarget(); }
        });
        findViewById(R.id.btnReloadMap).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                mapView.reloadTiles();
                Toast.makeText(MainActivity.this, "إعادة تحميل بلاطات الخريطة", Toast.LENGTH_SHORT).show();
            }
        });
        findViewById(R.id.btnYtHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { ytWeb.loadUrl(YT_URL); }
        });
        findViewById(R.id.btnSearch).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { performSearch(); }
        });
        searchInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView textView, int actionId, android.view.KeyEvent event) {
                performSearch();
                return true;
            }
        });
        findViewById(R.id.btnZoomIn).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { mapView.zoomIn(); }
        });
        findViewById(R.id.btnZoomOut).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { mapView.zoomOut(); }
        });
        btnRecenter.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (lastLocation == null) {
                    ensureLocationUpdates();
                    Toast.makeText(MainActivity.this, "جارٍ تحديد موقعك…", Toast.LENGTH_SHORT).show();
                } else {
                    mapView.followLocation();
                }
            }
        });
        findViewById(R.id.btnCloseResults).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { searchResultsPanel.setVisibility(View.GONE); }
        });
        findViewById(R.id.btnClosePlace).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { closePlaceDetails(); }
        });
        findViewById(R.id.btnNavigate).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { openNavigationForCurrentTarget(); }
        });
        findViewById(R.id.btnCopyCoordinates).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { copyTargetCoordinates(); }
        });
        searchResults.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> parent, View view,
                                              int position, long id) {
                OsmPlace place = placeAdapter.getItem(position);
                if (place != null) mapView.selectPlace(place, true);
            }
        });

        nearbyButtons = new Button[]{
                (Button) findViewById(R.id.nearbyAll),
                (Button) findViewById(R.id.nearbyFood),
                (Button) findViewById(R.id.nearbyFuel),
                (Button) findViewById(R.id.nearbyCoffee),
                (Button) findViewById(R.id.nearbyShopping),
                (Button) findViewById(R.id.nearbyHealth)
        };
        nearbyCategories = new String[]{
                OsmGeocoder.CATEGORY_ALL, OsmGeocoder.CATEGORY_FOOD,
                OsmGeocoder.CATEGORY_FUEL, OsmGeocoder.CATEGORY_COFFEE,
                OsmGeocoder.CATEGORY_SHOPPING, OsmGeocoder.CATEGORY_HEALTH
        };
        for (int i = 0; i < nearbyButtons.length; i++) {
            final String category = nearbyCategories[i];
            nearbyButtons[i].setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View view) { searchNearby(category); }
            });
        }
        updateCategoryButtons();

        setupWebView(ytWeb);
        ytWeb.loadUrl(YT_URL);
        setMode(MODE_DASH);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // لا نستدعي WebView.onPause كي يستمر صوت يوتيوب في الخلفية.
        handler.removeCallbacks(clockTask);
        handler.post(clockTask);
        registerReceiver(netReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        updateNetwork();
        if (hasLocationPermission()) startLocationUpdates();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTask);
        stopLocationUpdates();
        try { unregisterReceiver(netReceiver); } catch (IllegalArgumentException ignored) { }
    }

    @Override
    protected void onDestroy() {
        stopLocationUpdates();
        if (geocoder != null) geocoder.shutdown();
        if (mapView != null) mapView.shutdown();
        destroyWebView(ytWeb);
        super.onDestroy();
    }

    private void destroyWebView(WebView webView) {
        if (webView == null) return;
        ViewGroup parent = (ViewGroup) webView.getParent();
        if (parent != null) parent.removeView(webView);
        webView.destroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus && Build.VERSION.SDK_INT >= 19) {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    @Override
    public void onBackPressed() {
        if (customView != null) {
            hideCustomView();
            return;
        }
        if (searchInput.hasFocus()) {
            searchInput.clearFocus();
            hideKeyboard();
            return;
        }
        if (placeDetailsPanel.getVisibility() == View.VISIBLE) {
            closePlaceDetails();
            return;
        }
        if (searchResultsPanel.getVisibility() == View.VISIBLE) {
            searchResultsPanel.setVisibility(View.GONE);
            return;
        }
        if (mode == MODE_MAPS) {
            setMode(MODE_DASH);
            return;
        }
        if (mode == MODE_YOUTUBE && ytWeb.canGoBack()) {
            ytWeb.goBack();
            return;
        }
        if (mode != MODE_DASH) {
            setMode(MODE_DASH);
            return;
        }
        super.onBackPressed();
    }

    /* ---------- تبديل الأوضاع ---------- */
    private LinearLayout.LayoutParams lp(View view) {
        return (LinearLayout.LayoutParams) view.getLayoutParams();
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void setMode(int newMode) {
        mode = newMode;
        btnDash.setSelected(mode == MODE_DASH);
        btnMaps.setSelected(mode == MODE_MAPS);
        btnYt.setSelected(mode == MODE_YOUTUBE);
        mapOverlay.setVisibility(mode == MODE_MAPS ? View.VISIBLE : View.GONE);

        LinearLayout.LayoutParams map = lp(mapCard);
        LinearLayout.LayoutParams right = lp(rightColumn);
        LinearLayout.LayoutParams youtube = lp(youtubeCard);
        LinearLayout.LayoutParams shortcuts = lp(shortcutsCard);

        switch (mode) {
            case MODE_MAPS:
                mapCard.setVisibility(View.VISIBLE);
                map.weight = 1;
                right.width = 1;
                right.weight = 0;
                right.leftMargin = 0;
                rightColumn.setVisibility(View.INVISIBLE);
                shortcutsCard.setVisibility(View.VISIBLE);
                ensureLocationUpdates();
                if (lastLocation != null) mapView.followLocation();
                break;

            case MODE_YOUTUBE:
                mapCard.setVisibility(View.GONE);
                searchResultsPanel.setVisibility(View.GONE);
                right.width = 0;
                right.weight = 1;
                right.leftMargin = 0;
                rightColumn.setVisibility(View.VISIBLE);
                shortcutsCard.setVisibility(View.GONE);
                youtube.weight = 1;
                break;

            default:
                mapCard.setVisibility(View.VISIBLE);
                searchResultsPanel.setVisibility(View.GONE);
                map.weight = 62;
                right.width = 0;
                right.weight = 38;
                right.leftMargin = dp(10);
                rightColumn.setVisibility(View.VISIBLE);
                shortcutsCard.setVisibility(View.VISIBLE);
                youtube.weight = 58;
                shortcuts.weight = 42;
                break;
        }

        mapCard.setLayoutParams(map);
        rightColumn.setLayoutParams(right);
        youtubeCard.setLayoutParams(youtube);
        shortcutsCard.setLayoutParams(shortcuts);
    }

    /* ---------- GPS أصلي وخفيف ---------- */
    private boolean hasFineLocationPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean hasLocationPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void ensureLocationUpdates() {
        if (!hasLocationPermission()) {
            if (Build.VERSION.SDK_INT >= 23 && !locationPermissionAsked) {
                locationPermissionAsked = true;
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            } else {
                Toast.makeText(this, "فعّل إذن الموقع للتطبيق من الإعدادات", Toast.LENGTH_LONG).show();
            }
            return;
        }
        startLocationUpdates();
    }

    private void startLocationUpdates() {
        if (locationUpdatesStarted || !hasLocationPermission()) return;
        locationManager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (locationManager == null) return;
        boolean started = false;
        try {
            List<String> providers = locationManager.getAllProviders();
            if (hasFineLocationPermission() && providers.contains(LocationManager.GPS_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        1000L, 2f, locationListener);
                started = true;
            }
            if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        5000L, 10f, locationListener);
                started = true;
            }
        } catch (SecurityException e) {
            Toast.makeText(this, "إذن الموقع غير متاح", Toast.LENGTH_SHORT).show();
        } catch (IllegalArgumentException e) {
            // قد لا يكون مزود الموقع مفعّلاً على بعض أجهزة السيارة.
        }
        locationUpdatesStarted = started;
        if (started) {
            Location best = getBestLastLocation();
            if (best != null) handleLocation(best);
        } else {
            mapStatus.setText("GPS غير متاح على هذا الجهاز");
        }
    }

    private Location getBestLastLocation() {
        if (locationManager == null || !hasLocationPermission()) return null;
        Location best = null;
        try {
            List<String> providers = locationManager.getAllProviders();
            for (String provider : providers) {
                if (!hasFineLocationPermission() && LocationManager.GPS_PROVIDER.equals(provider)) continue;
                Location candidate = locationManager.getLastKnownLocation(provider);
                if (candidate == null) continue;
                if (best == null || candidate.getTime() > best.getTime()
                        || (candidate.getTime() == best.getTime()
                        && candidate.getAccuracy() < best.getAccuracy())) {
                    best = candidate;
                }
            }
        } catch (SecurityException e) {
            return null;
        }
        return best;
    }

    private void stopLocationUpdates() {
        if (locationManager != null && locationUpdatesStarted) {
            try {
                locationManager.removeUpdates(locationListener);
            } catch (SecurityException ignored) { }
        }
        locationUpdatesStarted = false;
    }

    private final LocationListener locationListener = new LocationListener() {
        @Override public void onLocationChanged(Location location) {
            handleLocation(location);
        }

        @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

        @Override public void onProviderEnabled(String provider) { }

        @Override public void onProviderDisabled(String provider) {
            if (LocationManager.GPS_PROVIDER.equals(provider)) {
                mapStatus.setText("GPS متوقف — تحقق من تشغيل الموقع");
            }
        }
    };

    private void handleLocation(Location location) {
        if (location == null) return;
        GeoPoint point = GeoPoint.fromLocation(location);
        if (!GeoPoint.isValid(point.latitude, point.longitude)) return;
        lastLocation = point;
        mapView.setLocation(point);
        updateLocationStatus(point);
    }

    private void updateLocationStatus(GeoPoint point) {
        StringBuilder status = new StringBuilder();
        status.append(LocationManager.GPS_PROVIDER.equals(point.provider) ? "GPS" : "شبكة");
        if (point.hasAccuracy && point.accuracy > 0f) {
            status.append(" • دقة ").append(Math.round(point.accuracy)).append(" م");
        }
        if (point.hasSpeed && point.speed > 0.5f) {
            status.append(" • ").append(Math.round(point.speed * 3.6f)).append(" كم/س");
        }
        mapStatus.setText(status.toString());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_LOCATION) return;
        if (hasLocationPermission()) {
            startLocationUpdates();
            if (lastLocation != null) mapView.followLocation();
        } else {
            Toast.makeText(this, "بدون إذن الموقع لن تتحرك علامة السيارة على الخريطة",
                    Toast.LENGTH_LONG).show();
        }
    }

    /* ---------- البحث والأماكن ---------- */
    private void performSearch() {
        String raw = searchInput.getText().toString().trim();
        if (raw.length() == 0) {
            searchInput.setError("اكتب اسم مكان أو ألصق إحداثيات");
            return;
        }
        hideKeyboard();
        searchInput.clearFocus();
        GeoPoint coordinates = OsmGeocoder.parseCoordinates(raw);
        if (coordinates != null) {
            searchRequestId++;
            closePlaceDetails();
            placeAdapter.clear();
            mapView.setPlaces(null);
            mapView.centerOn(coordinates);
            searchResultsPanel.setVisibility(View.GONE);
            mapStatus.setText(String.format(Locale.US, "الإحداثيات: %.6f, %.6f",
                    coordinates.latitude, coordinates.longitude));
            Toast.makeText(this, "تم الانتقال إلى الإحداثيات", Toast.LENGTH_SHORT).show();
            return;
        }
        String query = OsmGeocoder.extractQueryValue(raw);
        if (query.length() == 0 || raw.startsWith("http")) query = raw;
        runNameSearch(query);
    }

    private void runNameSearch(String query) {
        final int requestId = ++searchRequestId;
        closePlaceDetails();
        placeAdapter.clear();
        searchResultsEmpty.setText("لا توجد نتائج مطابقة");
        searchInfo.setText("جارٍ البحث في السعودية…");
        searchResultsPanel.setVisibility(View.VISIBLE);
        geocoder.search(query, lastLocation, new OsmGeocoder.Callback() {
            @Override public void onResults(List<OsmPlace> places) {
                if (requestId != searchRequestId || isFinishing()) return;
                showResults(places, "نتائج البحث • " + places.size());
            }

            @Override public void onError(String message) {
                if (requestId != searchRequestId || isFinishing()) return;
                placeAdapter.clear();
                searchInfo.setText(message);
                searchResultsEmpty.setText(message);
            }
        });
    }

    private void searchNearby(String category) {
        selectedCategory = category;
        updateCategoryButtons();
        hideKeyboard();
        searchInput.clearFocus();
        closePlaceDetails();
        GeoPoint center = lastLocation != null ? lastLocation : mapView.getCenter();
        final int requestId = ++searchRequestId;
        placeAdapter.clear();
        searchResultsEmpty.setText("لا توجد أماكن ضمن ٤ كم");
        searchInfo.setText(lastLocation == null
                ? "جارٍ البحث حول مركز الخريطة…" : "جارٍ البحث قرب موقعك…");
        searchResultsPanel.setVisibility(View.VISIBLE);
        geocoder.nearby(center, category, new OsmGeocoder.Callback() {
            @Override public void onResults(List<OsmPlace> places) {
                if (requestId != searchRequestId || isFinishing()) return;
                showResults(places, "أماكن قريبة • " + places.size());
            }

            @Override public void onError(String message) {
                if (requestId != searchRequestId || isFinishing()) return;
                placeAdapter.clear();
                searchInfo.setText(message);
                searchResultsEmpty.setText(message);
            }
        });
    }

    private void showResults(List<OsmPlace> places, String info) {
        placeAdapter.clear();
        for (OsmPlace place : places) placeAdapter.add(place);
        mapView.setPlaces(places);
        searchInfo.setText(info);
        searchResultsPanel.setVisibility(View.VISIBLE);
    }

    private void updateCategoryButtons() {
        for (int i = 0; i < nearbyButtons.length; i++) {
            nearbyButtons[i].setSelected(nearbyCategories[i].equals(selectedCategory));
        }
    }

    private void hideKeyboard() {
        InputMethodManager manager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (manager != null) manager.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
    }

    /* ---------- تفاصيل المكان والملاحة ---------- */
    @Override public void onFollowModeChanged(boolean following) {
        btnRecenter.setSelected(following);
    }

    @Override public void onPlaceSelected(OsmPlace place) {
        selectedPlace = place;
        placeName.setText(place.getTitle());
        placeAddress.setText(place.getSubtitle());
        placeDetailsPanel.setVisibility(View.VISIBLE);
        searchResultsPanel.setVisibility(View.GONE);
    }

    @Override public void onMapUnavailable() {
        Toast.makeText(this, "تعذّر تحميل بعض بلاطات الخريطة. تحقق من الإنترنت أو أعد التحميل.",
                Toast.LENGTH_LONG).show();
    }

    private void closePlaceDetails() {
        selectedPlace = null;
        placeDetailsPanel.setVisibility(View.GONE);
        mapView.clearSelection();
    }

    private void openNavigationForCurrentTarget() {
        GeoPoint target;
        if (selectedPlace != null) {
            target = new GeoPoint(selectedPlace.latitude, selectedPlace.longitude);
        } else if (lastLocation != null) {
            target = lastLocation;
        } else {
            target = mapView.getCenter();
        }
        String coordinates = String.format(Locale.US, "%f,%f",
                target.latitude, target.longitude);
        try {
            Intent navigation = new Intent(Intent.ACTION_VIEW,
                    Uri.parse("google.navigation:q=" + coordinates + "&mode=d"));
            navigation.setPackage(GMAPS_PKG);
            navigation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(navigation);
        } catch (ActivityNotFoundException e) {
            boolean opened = false;
            try {
                Intent anyMap = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("geo:" + coordinates + "?q=" + coordinates));
                if (anyMap.resolveActivity(getPackageManager()) != null) {
                    startActivity(Intent.createChooser(anyMap, "فتح الموقع في تطبيق ملاحة"));
                    opened = true;
                }
            } catch (ActivityNotFoundException ignored) { }
            if (opened) return;
            try {
                Intent browser = new Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/dir/?api=1&destination="
                                + coordinates + "&travelmode=driving"));
                browser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(browser);
            } catch (ActivityNotFoundException ignored) {
                Toast.makeText(this, "لا يوجد تطبيق ملاحة أو متصفح مثبت", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void copyTargetCoordinates() {
        GeoPoint target;
        if (selectedPlace != null) {
            target = new GeoPoint(selectedPlace.latitude, selectedPlace.longitude);
        } else if (lastLocation != null) {
            target = lastLocation;
        } else {
            target = mapView.getCenter();
        }
        String coordinates = String.format(Locale.US, "%.6f, %.6f",
                target.latitude, target.longitude);
        ClipboardManager clipboard = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        clipboard.setPrimaryClip(ClipData.newPlainText("إحداثيات CarDash", coordinates));
        Toast.makeText(this, "تم نسخ الإحداثيات", Toast.LENGTH_SHORT).show();
    }

    /* ---------- إعداد WebView ليوتيوب فقط ---------- */
    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView(WebView webView) {
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAppCacheEnabled(true);
        settings.setCacheMode(WebSettings.LOAD_DEFAULT);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        if (Build.VERSION.SDK_INT >= 17) {
            settings.setMediaPlaybackRequiresUserGesture(false);
        }

        CookieManager cookies = CookieManager.getInstance();
        cookies.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) {
            cookies.setAcceptThirdPartyCookies(webView, true);
        }

        webView.setBackgroundColor(Color.BLACK);
        webView.setWebViewClient(new CarWebViewClient());
        webView.setWebChromeClient(new CarChromeClient());
    }

    private class CarWebViewClient extends WebViewClient {
        @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
            return !(url.startsWith("http://") || url.startsWith("https://"));
        }

        @Override public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel();
            Toast.makeText(MainActivity.this, "خطأ شهادة SSL — تحقق من تاريخ ووقت الجهاز",
                    Toast.LENGTH_LONG).show();
        }
    }

    private class CarChromeClient extends WebChromeClient {
        @Override public void onGeolocationPermissionsShowPrompt(String origin,
                GeolocationPermissions.Callback callback) {
            // الخريطة تستخدم GPS الأصلي ولا تحتاج منح الموقع لأي صفحة ويب.
            callback.invoke(origin, false, false);
        }

        @Override public void onShowCustomView(View view, CustomViewCallback callback) {
            if (customView != null) {
                callback.onCustomViewHidden();
                return;
            }
            customView = view;
            customCallback = callback;
            fullscreenContainer.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            fullscreenContainer.setVisibility(View.VISIBLE);
        }

        @Override public void onHideCustomView() {
            hideCustomView();
        }

        @Override public Bitmap getDefaultVideoPoster() {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
    }

    private void hideCustomView() {
        if (customView == null) return;
        fullscreenContainer.removeView(customView);
        fullscreenContainer.setVisibility(View.GONE);
        customView = null;
        if (customCallback != null) {
            customCallback.onCustomViewHidden();
            customCallback = null;
        }
    }

    private final class PlaceAdapter extends ArrayAdapter<OsmPlace> {
        PlaceAdapter() {
            super(MainActivity.this, 0);
        }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            TextView text;
            if (convertView == null) {
                text = (TextView) getLayoutInflater().inflate(android.R.layout.simple_list_item_1, parent, false);
            } else {
                text = (TextView) convertView;
            }
            OsmPlace place = getItem(position);
            if (place != null) text.setText(place.getTitle() + "\n" + place.getSubtitle());
            text.setTextColor(Color.WHITE);
            text.setTextSize(14f);
            text.setGravity(android.view.Gravity.RIGHT | android.view.Gravity.CENTER_VERTICAL);
            text.setPadding(dp(10), dp(10), dp(10), dp(10));
            text.setMinHeight(dp(62));
            return text;
        }
    }
}
