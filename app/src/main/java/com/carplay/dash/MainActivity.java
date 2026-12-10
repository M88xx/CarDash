package com.carplay.dash;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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
import android.provider.Settings;
import android.util.Log;
import android.text.format.DateFormat;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity implements OsmMapView.Listener {
    private static final int MODE_DASH = 0, MODE_MAPS = 1, MODE_YOUTUBE = 2;
    private static final int BROWSER_OFF = 0, BROWSER_OVER_MAP = 1, BROWSER_OVER_YOUTUBE = 2;
    private static final float DEFAULT_SPLIT = 0.62f, DEFAULT_VIDEO = 0.58f;
    private static final String YT_URL = "https://m.youtube.com";
    private static final String GMAPS_PKG = "com.google.android.apps.maps";
    private static final int REQ_LOCATION = 1;

    private WebView ytWeb, browserWeb;
    private boolean youtubeLoaded;
    private boolean chromeYoutube;
    private boolean chromeBrowser;
    private boolean mapUnavailable;
    private String lastMapError;
    private SplitLayout contentSplit, sideSplit;
    private FrameLayout mapCard, youtubeCard;
    private View browserPanel, mapOverlay, searchResultsPanel, placeDetailsPanel;
    private EditText urlView, searchInput;
    private TextView dateView, clockView, netView, mapStatus, searchInfo, searchResultsEmpty;
    private TextView placeName, placeAddress;
    private SharedPreferences prefs;
    private int browserSlot = BROWSER_OFF;
    private View bookmarksView;
    private BrowserHome browserHome;
    private DockIcon btnBrowser, btnDash, btnMaps, btnYt;
    private String lastWebError = "-";
    private ListView searchResults;
    private OsmMapView mapView;
    private Button btnRecenter;
    private Button[] nearbyButtons;
    private String[] nearbyCategories;

    private View rootLayout, dockPanel, dockHeader, dockIcons;
    private LinearLayout mainRow;
    private View standbyContainer;
    private TextView standbyClock, standbyDate, standbyTemperature, standbyWeatherLabel;
    private SpeedometerView standbySpeed;
    private WeatherManager weatherManager;
    private boolean standbyVisible;
    private boolean weatherPending;
    private boolean destroyed;
    private float vehicleSpeed;
    private long previousSpeedTime;
    private double previousSpeedLatitude;
    private double previousSpeedLongitude;

    private FrameLayout fullscreenContainer;
    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;
    private String geoOrigin;
    private GeolocationPermissions.Callback geoCallback;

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
            scheduleClock();
        }
    };

    private void scheduleClock() {
        handler.removeCallbacks(clockTask);
        long now = System.currentTimeMillis();
        long delay = standbyVisible ? 1000L : 60000L - (now % 60000L) + 50L;
        handler.postDelayed(clockTask, delay);
    }

    private void updateClock() {
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm";
        Date now = new Date();
        clockView.setText(new SimpleDateFormat(pattern, Locale.US).format(now));
        dateView.setText(new SimpleDateFormat("EEEE", new Locale("ar")).format(now)
                + "\n" + new SimpleDateFormat("d/M/yyyy", Locale.US).format(now));
        if (standbyVisible) updateStandbyClock();
    }

    private void updateStandbyClock() {
        Date now = new Date();
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm:ss" : "h:mm:ss a";
        standbyClock.setText(new SimpleDateFormat(pattern, new Locale("ar")).format(now));
        standbyDate.setText(new SimpleDateFormat("EEEE، d MMMM yyyy", new Locale("ar")).format(now));
    }

    private void applyAppearance() {
        ThemeManager.applyWindow(this);
        Fonts.apply(rootLayout);
        ThemeManager.applyToView(rootLayout);
        if (placeAdapter != null) placeAdapter.notifyDataSetChanged();
        if (browserHome != null) browserHome.refresh();
        if (searchResults != null) {
            searchResults.setDivider(new ColorDrawable(ThemeManager.secondaryColor(this)));
            searchResults.setDividerHeight(dp(1));
        }
        if (standbySpeed != null) standbySpeed.invalidate();
        if (netView != null) updateNetwork();
    }

    /* ---------- حالة الشبكة ---------- */
    private final BroadcastReceiver netReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (updateNetwork() && mapUnavailable) reloadMap();
        }
    };

    private boolean updateNetwork() {
        ConnectivityManager manager = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo info = manager == null ? null : manager.getActiveNetworkInfo();
        boolean connected = info != null && info.isConnected();
        if (connected) {
            int type = info.getType();
            netView.setText(type == ConnectivityManager.TYPE_WIFI ? "Wi-Fi"
                    : type == ConnectivityManager.TYPE_ETHERNET ? "LAN" : "Data");
            netView.setTextColor(0xFF30D158);
        } else {
            netView.setText("Offline");
            netView.setTextColor(0xFFFF453A);
        }
        return connected;
    }

    /* ---------- دورة الحياة ---------- */
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        ThemeManager.applyTheme(this);
        super.onCreate(savedInstanceState);
        Tls12SocketFactory.enable();

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        setContentView(R.layout.activity_main);

        prefs = getSharedPreferences("ui", MODE_PRIVATE);
        chromeYoutube = prefs.getBoolean("chromeYoutube",
                prefs.getBoolean("useChrome", true));
        chromeBrowser = prefs.getBoolean("chromeBrowser", false);
        rootLayout = findViewById(R.id.rootLayout);
        mainRow = (LinearLayout) findViewById(R.id.mainRow);
        dockPanel = findViewById(R.id.dockPanel);
        dockHeader = findViewById(R.id.dockHeader);
        dockIcons = findViewById(R.id.dockIcons);
        contentSplit = (SplitLayout) findViewById(R.id.contentRow);
        sideSplit = (SplitLayout) findViewById(R.id.rightColumn);
        mapCard = (FrameLayout) findViewById(R.id.mapCard);
        youtubeCard = (FrameLayout) findViewById(R.id.youtubeCard);
        browserPanel = findViewById(R.id.browserPanel);
        browserWeb = (WebView) findViewById(R.id.browserWebView);
        urlView = (EditText) findViewById(R.id.urlView);
        dateView = (TextView) findViewById(R.id.dateView);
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
        standbyContainer = findViewById(R.id.standbyContainer);
        standbyClock = (TextView) findViewById(R.id.standbyClock);
        standbyDate = (TextView) findViewById(R.id.standbyDate);
        standbyTemperature = (TextView) findViewById(R.id.standbyTemperature);
        standbyWeatherLabel = (TextView) findViewById(R.id.standbyWeatherLabel);
        standbySpeed = (SpeedometerView) findViewById(R.id.standbySpeed);
        weatherManager = new WeatherManager();
        btnRecenter = (Button) findViewById(R.id.btnRecenter);

        btnDash = (DockIcon) findViewById(R.id.btnDash);
        btnMaps = (DockIcon) findViewById(R.id.btnMaps);
        btnYt = (DockIcon) findViewById(R.id.btnYoutube);
        btnDash.setIconType(DockIcon.DASHBOARD);
        btnMaps.setIconType(DockIcon.MAPS);
        btnYt.setIconType(DockIcon.YOUTUBE);
        btnBrowser = (DockIcon) findViewById(R.id.btnBrowser);
        btnBrowser.setIconType(DockIcon.BROWSER);
        btnBrowser.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { toggleBrowser(); }
        });
        DockIcon btnSettings = (DockIcon) findViewById(R.id.btnSettings);
        btnSettings.setIconType(DockIcon.SETTINGS);
        btnSettings.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showSettings(); }
        });
        DockIcon btnStandby = (DockIcon) findViewById(R.id.btnStandby);
        btnStandby.setIconType(DockIcon.STANDBY);
        btnStandby.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showStandby(); }
        });
        findViewById(R.id.btnCloseStandby).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { closeStandby(); }
        });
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
            @Override public void onClick(View view) {
                if (browserSlot != BROWSER_OFF) setMode(MODE_DASH);
                else setMode(MODE_MAPS);
            }
        });
        btnYt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                if (chromeYoutube) openYouTube();
                else setMode(MODE_YOUTUBE);
            }
        });

        findViewById(R.id.btnReloadMap).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { reloadMap(); }
        });
        findViewById(R.id.btnRetryMap).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { reloadMap(); }
        });
        mapStatus.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { reloadMap(); }
        });
        mapStatus.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View view) {
                showDiagnostics();
                return true;
            }
        });
        findViewById(R.id.btnYtHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { loadYouTubeHome(); }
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
        setupYouTubeWebView();
        setupSplits();
        setupBrowser();
        setMode(MODE_DASH);
        setBrowserSlot(prefs.getBoolean("browserAuto", false) ? browserPlace() : BROWSER_OFF);
        DockLayout.apply(this, mainRow, dockPanel, contentSplit, dockHeader, dockIcons);
        applyAppearance();
    }

    @Override
    protected void onResume() {
        super.onResume();
        handler.removeCallbacks(clockTask);
        updateClock();
        scheduleClock();
        registerReceiver(netReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        updateNetwork();
        if (hasLocationPermission()) startLocationUpdates();
        if (standbyVisible) requestWeather();
        updateWebViewActivity();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTask);
        stopLocationUpdates();
        if (ytWeb != null) ytWeb.onPause();
        if (browserWeb != null) browserWeb.onPause();
        try { unregisterReceiver(netReceiver); } catch (IllegalArgumentException ignored) { }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        handler.removeCallbacksAndMessages(null);
        stopLocationUpdates();
        if (geocoder != null) geocoder.shutdown();
        if (weatherManager != null) weatherManager.shutdown();
        if (mapView != null) mapView.shutdown();
        destroyWebView(ytWeb);
        destroyWebView(browserWeb);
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
        if (standbyVisible) {
            closeStandby();
            return;
        }
        if (urlView.hasFocus()) {
            hideKeyboard();
            return;
        }
        if (searchInput.hasFocus()) {
            searchInput.clearFocus();
            hideKeyboard();
            return;
        }
        if (browserSlot != BROWSER_OFF) {
            boolean onMapSide = mode == MODE_MAPS;
            if (browserSlot == (onMapSide ? BROWSER_OVER_MAP : BROWSER_OVER_YOUTUBE)) {
                if (bookmarksView.getVisibility() == View.VISIBLE) {
                    browserWeb.setVisibility(View.VISIBLE);
                    bookmarksView.setVisibility(View.GONE);
                    String current = browserWeb.getUrl();
                    urlView.setText(current == null ? "" : current);
                } else {
                    browserBack();
                }
                return;
            }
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
    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void setMode(int newMode) {
        if (newMode != MODE_YOUTUBE && customView != null) hideCustomView();
        mode = newMode;
        btnDash.setSelected(mode == MODE_DASH);
        btnMaps.setSelected(mode == MODE_MAPS);
        btnYt.setSelected(mode == MODE_YOUTUBE);
        mapOverlay.setVisibility(mode == MODE_MAPS ? View.VISIBLE : View.GONE);

        contentSplit.setShown(mode == MODE_MAPS ? SplitLayout.ONLY_FIRST
                : mode == MODE_YOUTUBE ? SplitLayout.ONLY_SECOND : SplitLayout.BOTH);
        sideSplit.setShown(mode == MODE_YOUTUBE ? SplitLayout.ONLY_FIRST : SplitLayout.BOTH);

        if (mode == MODE_MAPS) {
            ensureLocationUpdates();
            if (lastLocation != null) mapView.followLocation();
        } else if (mode == MODE_YOUTUBE && !youtubeLoaded) {
            youtubeLoaded = true;
            ytWeb.loadUrl(YT_URL);
        } else {
            searchResultsPanel.setVisibility(View.GONE);
            if (placeDetailsPanel.getVisibility() == View.VISIBLE) closePlaceDetails();
        }
        updateWebViewActivity();
    }

    private void updateWebViewActivity() {
        if (ytWeb != null) {
            if (mode == MODE_YOUTUBE && !chromeYoutube) ytWeb.onResume();
            else ytWeb.onPause();
        }
        if (browserWeb != null) {
            if (browserSlot != BROWSER_OFF) browserWeb.onResume();
            else browserWeb.onPause();
        }
    }

    private void loadYouTubeHome() {
        if (chromeYoutube) {
            openYouTube();
            return;
        }
        if (mode != MODE_YOUTUBE) setMode(MODE_YOUTUBE);
        else ytWeb.loadUrl(YT_URL);
    }

    private void openYouTube() {
        if (ExternalBrowser.openChromeOnly(this, YT_URL) == ExternalBrowser.Result.CHROME) return;
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage("com.google.android.youtube");
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(launch);
                return;
            }
        } catch (ActivityNotFoundException ignored) { }
        if (ExternalBrowser.open(this, YT_URL) != ExternalBrowser.Result.FAILED) return;
        Toast.makeText(this, "لا يوجد متصفح خارجي؛ تشغيل WebView الداخلي كحل احتياطي",
                Toast.LENGTH_LONG).show();
        setMode(MODE_YOUTUBE);
    }

    /* ---------- شاشة التوقف ---------- */
    private void showStandby() {
        hideKeyboard();
        standbyVisible = true;
        standbyContainer.setVisibility(View.VISIBLE);
        standbySpeed.setSpeed(vehicleSpeed);
        updateStandbyClock();
        scheduleClock();
        requestWeather();
    }

    private void closeStandby() {
        if (!standbyVisible) return;
        standbyVisible = false;
        standbyContainer.setVisibility(View.GONE);
        scheduleClock();
    }

    private void requestWeather() {
        if (destroyed || weatherPending || !standbyVisible || weatherManager == null) return;
        if (lastLocation == null) {
            standbyTemperature.setText("--°");
            standbyWeatherLabel.setText("جارٍ تحديد موقعك…");
            return;
        }
        weatherPending = true;
        standbyWeatherLabel.setText("جارٍ تحديث الحرارة…");
        weatherManager.request(this, lastLocation, new WeatherManager.Callback() {
            @Override public void onTemperature(float celsius) {
                weatherPending = false;
                if (destroyed || !standbyVisible) return;
                standbyTemperature.setText(Math.round(celsius) + "°");
                standbyWeatherLabel.setText("درجة الحرارة الآن • Open-Meteo");
            }

            @Override public void onUnavailable() {
                weatherPending = false;
                if (destroyed || !standbyVisible) return;
                standbyTemperature.setText("--°");
                standbyWeatherLabel.setText("تعذّر تحديث الحرارة — تحقق من الإنترنت");
            }
        });
    }

    private float updateVehicleSpeed(Location location) {
        long now = location.getTime();
        // نعتمد GPS للسرعة؛ Network Provider احتياطي فقط عند غياب تحديث GPS حديث.
        if (!LocationManager.GPS_PROVIDER.equals(location.getProvider())
                && previousSpeedTime > 0L && now - previousSpeedTime < 5000L) {
            return vehicleSpeed;
        }
        float kmh = location.hasSpeed() ? Math.max(0f, location.getSpeed() * 3.6f) : Float.NaN;
        long elapsed = now - previousSpeedTime;
        if (Float.isNaN(kmh) && previousSpeedTime > 0L && elapsed >= 750L && elapsed <= 8000L) {
            float[] result = new float[2];
            Location.distanceBetween(previousSpeedLatitude, previousSpeedLongitude,
                    location.getLatitude(), location.getLongitude(), result);
            if (result[0] >= 1f) kmh = result[0] * 3.6f / (elapsed / 1000f);
        }
        if (!Float.isNaN(kmh)) vehicleSpeed = kmh;
        else if (previousSpeedTime > 0L && elapsed > 10000L) vehicleSpeed = 0f;
        previousSpeedTime = now;
        previousSpeedLatitude = location.getLatitude();
        previousSpeedLongitude = location.getLongitude();
        return vehicleSpeed;
    }

    /* ---------- المقاسات والجهة (تُحفظ) ---------- */
    private void setupSplits() {
        sideSplit.setVertical(true);
        contentSplit.setRatio(prefs.getFloat("split", DEFAULT_SPLIT));
        sideSplit.setRatio(prefs.getFloat("video", DEFAULT_VIDEO));
        contentSplit.setSwapped(prefs.getBoolean("mapRight", false));
        contentSplit.setListener(new SplitLayout.Listener() {
            @Override public void onRatioChanged(float ratio) {
                prefs.edit().putFloat("split", ratio).apply();
            }
        });
        sideSplit.setListener(new SplitLayout.Listener() {
            @Override public void onRatioChanged(float ratio) {
                prefs.edit().putFloat("video", ratio).apply();
            }
        });
    }

    /* ---------- المتصفح ---------- */
    private void setupBrowser() {
        setupWebView(browserWeb);
        browserWeb.getSettings().setAllowFileAccess(false);
        browserWeb.getSettings().setUseWideViewPort(true);
        browserWeb.getSettings().setLoadWithOverviewMode(true);
        browserWeb.getSettings().setBuiltInZoomControls(true);
        browserWeb.getSettings().setDisplayZoomControls(false);
        browserWeb.setWebViewClient(new CarWebViewClient() {
            @Override public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (!urlView.hasFocus() && view.getVisibility() == View.VISIBLE) urlView.setText(url);
            }
        });

        findViewById(R.id.btnBrowserBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { browserBack(); }
        });
        findViewById(R.id.btnBrowserReload).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { browserWeb.reload(); }
        });
        findViewById(R.id.btnBrowserChrome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String url = browserWeb.getUrl();
                if (url == null || bookmarksView.getVisibility() == View.VISIBLE) {
                    url = "https://www.google.com";
                }
                openInChrome(url);
            }
        });
        bookmarksView = findViewById(R.id.bookmarksView);
        browserHome = new BrowserHome(this, prefs, (GridView) bookmarksView,
                new BrowserHome.Opener() {
                    @Override public void open(String url) { openUrl(url); }
                });
        findViewById(R.id.btnBrowserHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showBookmarks(); }
        });
        findViewById(R.id.btnBrowserStar).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                String url = browserWeb.getUrl();
                if (url == null || bookmarksView.getVisibility() == View.VISIBLE) {
                    browserHome.edit(-1, "", "");
                } else {
                    String title = browserWeb.getTitle();
                    browserHome.edit(-1, title == null ? "" : title, url);
                }
            }
        });
        findViewById(R.id.btnBrowserClose).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { setBrowserSlot(BROWSER_OFF); }
        });
        urlView.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView view, int actionId, KeyEvent event) {
                if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
                openAddress(view.getText().toString());
                return true;
            }
        });
    }

    private void openAddress(String text) {
        String value = text.trim();
        if (value.length() == 0) return;
        String url;
        if (value.startsWith("http://") || value.startsWith("https://")) {
            url = value;
        } else if (value.indexOf(' ') < 0 && value.indexOf('.') > 0) {
            url = "https://" + value;
        } else {
            url = "https://www.google.com/search?q=" + Uri.encode(value);
        }
        openUrl(url);
    }

    private void openUrl(String url) {
        hideKeyboard();
        if (chromeBrowser) {
            if (ExternalBrowser.open(this, url) != ExternalBrowser.Result.FAILED) return;
            Toast.makeText(this, "تعذّر فتح متصفح خارجي؛ تم استخدام WebView الداخلي",
                    Toast.LENGTH_LONG).show();
        }
        bookmarksView.setVisibility(View.GONE);
        browserWeb.setVisibility(View.VISIBLE);
        urlView.setText(url);
        browserWeb.loadUrl(url);
    }

    private void openInChrome(String url) {
        if (ExternalBrowser.open(this, url) != ExternalBrowser.Result.FAILED) return;
        Toast.makeText(this, "لا يوجد Chrome أو متصفح خارجي متاح", Toast.LENGTH_LONG).show();
    }

    private void showBookmarks() {
        hideKeyboard();
        browserWeb.setVisibility(View.GONE);
        bookmarksView.setVisibility(View.VISIBLE);
        urlView.setText("");
    }

    private void browserBack() {
        if (bookmarksView.getVisibility() == View.VISIBLE) return;
        if (browserWeb.canGoBack()) browserWeb.goBack();
        else showBookmarks();
    }

    private int browserPlace() {
        return prefs.getInt("browserPlace", BROWSER_OVER_YOUTUBE);
    }

    private void toggleBrowser() {
        if (browserSlot != BROWSER_OFF) {
            setBrowserSlot(BROWSER_OFF);
            return;
        }
        int place;
        if (mode == MODE_MAPS) place = BROWSER_OVER_YOUTUBE;
        else if (mode == MODE_YOUTUBE) place = BROWSER_OVER_MAP;
        else place = browserPlace();
        if (mode != MODE_DASH) setMode(MODE_DASH);
        setBrowserSlot(place);
        if (place == BROWSER_OVER_YOUTUBE) {
            Toast.makeText(this, "الخريطة وGoogle تعرضان معاً في وضع اللوحة",
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** المتصفح يغطي إحدى النافذتين؛ ما تحته يبقى يعمل فيستمر صوت يوتيوب. */
    private void setBrowserSlot(int slot) {
        browserSlot = slot;
        btnBrowser.setSelected(slot != BROWSER_OFF);
        if (slot == BROWSER_OFF) {
            hideKeyboard();
            browserPanel.setVisibility(View.GONE);
            updateWebViewActivity();
            return;
        }
        FrameLayout target = slot == BROWSER_OVER_MAP ? mapCard : youtubeCard;
        ViewGroup parent = (ViewGroup) browserPanel.getParent();
        if (parent != target) {
            parent.removeView(browserPanel);
            target.addView(browserPanel);
        }
        browserPanel.setVisibility(View.VISIBLE);
        updateWebViewActivity();
    }

    /* ---------- نافذة الإعدادات ---------- */
    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(10));

        addChoices(box, "المظهر", new String[]{"نهاري", "ليلي", "زجاجي"},
                ThemeManager.getMode(this), new Choice() {
                    @Override public void picked(int index) {
                        ThemeManager.setMode(MainActivity.this, index);
                        ThemeManager.applyTheme(MainActivity.this);
                        applyAppearance();
                    }
                });
        addChoices(box, "مكان الشريط الجانبي", new String[]{"يسار", "يمين", "أسفل"},
                DockLayout.getPosition(this), new Choice() {
                    @Override public void picked(int index) {
                        DockLayout.setPosition(MainActivity.this, index);
                        DockLayout.apply(MainActivity.this, mainRow, dockPanel, contentSplit,
                                dockHeader, dockIcons);
                    }
                });
        addChoices(box, "مكان الخريطة", new String[]{"يسار (يوتيوب يمين)", "يمين (يوتيوب يسار)"},
                prefs.getBoolean("mapRight", false) ? 1 : 0, new Choice() {
                    @Override public void picked(int index) {
                        prefs.edit().putBoolean("mapRight", index == 1).apply();
                        contentSplit.setSwapped(index == 1);
                    }
                });
        addChoices(box, "مكان المتصفح", new String[]{"بدل الخريطة", "بدل يوتيوب"},
                browserPlace() - 1, new Choice() {
                    @Override public void picked(int index) {
                        prefs.edit().putInt("browserPlace", index + 1).apply();
                        if (browserSlot != BROWSER_OFF) setBrowserSlot(index + 1);
                    }
                });
        CheckBox auto = new CheckBox(this);
        auto.setText("فتح المتصفح تلقائياً عند تشغيل التطبيق");
        auto.setMinHeight(dp(44));
        auto.setChecked(prefs.getBoolean("browserAuto", false));
        auto.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                prefs.edit().putBoolean("browserAuto", checked).apply();
            }
        });
        box.addView(auto);

        CheckBox externalYt = new CheckBox(this);
        externalYt.setText("استخدام Chrome ليوتيوب (موصى به)");
        externalYt.setMinHeight(dp(44));
        externalYt.setChecked(chromeYoutube);
        externalYt.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                chromeYoutube = checked;
                prefs.edit().putBoolean("chromeYoutube", checked).apply();
                if (checked && mode == MODE_YOUTUBE) setMode(MODE_DASH);
                updateWebViewActivity();
            }
        });
        box.addView(externalYt);

        CheckBox externalBrowser = new CheckBox(this);
        externalBrowser.setText("فتح روابط المتصفح في Chrome (يعطّل العرض مع الخريطة)");
        externalBrowser.setMinHeight(dp(44));
        externalBrowser.setChecked(chromeBrowser);
        externalBrowser.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton button, boolean checked) {
                chromeBrowser = checked;
                prefs.edit().putBoolean("chromeBrowser", checked).apply();
            }
        });
        box.addView(externalBrowser);

        Button diagnostics = new Button(this);
        diagnostics.setText("تشخيص الخريطة والموقع والمتصفح");
        diagnostics.setMinHeight(dp(44));
        diagnostics.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) { showDiagnostics(); }
        });
        box.addView(diagnostics);

        Button clearMap = new Button(this);
        clearMap.setText("مسح ذاكرة الخريطة وإعادة التحميل");
        clearMap.setMinHeight(dp(44));
        clearMap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View view) {
                mapView.clearCache();
                reloadMap();
                Toast.makeText(MainActivity.this, "تم مسح ذاكرة الخريطة", Toast.LENGTH_SHORT).show();
            }
        });
        box.addView(clearMap);

        TextView info = new TextView(this);
        info.setText("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nWebView: " + browserWeb.getSettings().getUserAgentString()
                + "\nChrome: " + (ExternalBrowser.isChromeInstalled(this) ? "مثبت" : "غير مثبت")
                + "\nYouTube app: " + (ExternalBrowser.isYoutubeInstalled(this) ? "مثبت" : "غير مثبت")
                + "\nLast web error: " + lastWebError
                + "\nMap: OpenStreetMap (native)"
                + "\nMap error: " + (lastMapError == null ? "-" : lastMapError));
        info.setTextSize(13);
        info.setPadding(0, dp(12), 0, 0);
        box.addView(info);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("الإعدادات")
                .setView(scroll)
                .setPositiveButton("تم", null)
                .setNegativeButton("فحص GPS", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) { checkGps(); }
                })
                .setNeutralButton("المقاسات الافتراضية", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        prefs.edit().remove("split").remove("video").apply();
                        contentSplit.setRatio(DEFAULT_SPLIT);
                        sideSplit.setRatio(DEFAULT_VIDEO);
                    }
                })
                .show();
        ThemeManager.applyDialog(dialog);
        Fonts.apply(dialog.getWindow().getDecorView());
    }

    private interface Choice {
        void picked(int index);
    }

    private void addChoices(LinearLayout box, String title, String[] labels, int selected,
                            final Choice choice) {
        TextView text = new TextView(this);
        text.setText(title);
        text.setTextSize(18);
        text.setTextColor(0xFF0A84FF);
        text.setPadding(0, dp(8), 0, dp(4));
        box.addView(text);

        RadioGroup group = new RadioGroup(this);
        for (int i = 0; i < labels.length; i++) {
            RadioButton button = new RadioButton(this);
            button.setId(i + 1);
            button.setText(labels[i]);
            button.setMinHeight(dp(44));
            group.addView(button);
        }
        group.check(selected + 1);
        group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup group, int checkedId) {
                choice.picked(checkedId - 1);
            }
        });
        box.addView(group);
    }

    private void showDiagnostics() {
        final TextView report = new TextView(this);
        report.setTextSize(13f);
        report.setPadding(dp(18), dp(12), dp(18), dp(12));
        report.setTextIsSelectable(true);
        final String basics = "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nChrome: " + (ExternalBrowser.isChromeInstalled(this) ? "مثبت" : "غير مثبت")
                + "\nYouTube app: " + (ExternalBrowser.isYoutubeInstalled(this) ? "مثبت" : "غير مثبت")
                + "\nWebView: " + browserWeb.getSettings().getUserAgentString()
                + "\n\n" + locationDiagnostics()
                + "\nMap state: " + mapView.getDebugState()
                + "\nMap cache: " + mapView.getCacheStats()
                + "\n\nجارٍ اختبار خوادم البلاطات…";
        report.setText(basics);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(report);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("تشخيص CarDash")
                .setView(scroll)
                .setPositiveButton("إعدادات الموقع", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        try {
                            startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));
                        } catch (ActivityNotFoundException ignored) {
                            Toast.makeText(MainActivity.this, "إعدادات الموقع غير متاحة",
                                    Toast.LENGTH_SHORT).show();
                        }
                    }
                })
                .setNegativeButton("تم", null)
                .setNeutralButton("نسخ", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        ClipboardManager clipboard = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                        clipboard.setPrimaryClip(ClipData.newPlainText("CarDash diagnostics",
                                report.getText().toString()));
                        Toast.makeText(MainActivity.this, "تم نسخ التشخيص", Toast.LENGTH_SHORT).show();
                    }
                })
                .show();
        ThemeManager.applyDialog(dialog);
        Fonts.apply(dialog.getWindow().getDecorView());
        mapView.diagnose(new OsmTileCache.DiagnosticsCallback() {
            @Override public void onResult(String result) {
                if (destroyed || isFinishing()) return;
                report.setText(basics.replace("جارٍ اختبار خوادم البلاطات…", result));
            }
        });
    }

    private String locationDiagnostics() {
        StringBuilder text = new StringBuilder("الموقع:");
        text.append("\nإذن دقيق: ").append(hasFineLocationPermission());
        text.append("\nإذن عام: ").append(hasLocationPermission());
        LocationManager manager = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) {
            text.append("\nخدمة الموقع غير متاحة");
            return text.toString();
        }
        List<String> providers = manager.getAllProviders();
        text.append("\nGPS موجود: ").append(providers.contains(LocationManager.GPS_PROVIDER));
        text.append("، مفعّل: ").append(manager.isProviderEnabled(LocationManager.GPS_PROVIDER));
        text.append("\nNetwork موجود: ").append(providers.contains(LocationManager.NETWORK_PROVIDER));
        text.append("، مفعّل: ").append(manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER));
        if (lastLocation != null) {
            text.append("\nآخر موقع: ").append(String.format(Locale.US, "%.6f, %.6f",
                    lastLocation.latitude, lastLocation.longitude));
            if (lastLocation.hasAccuracy) {
                text.append("\nالدقة: ").append(Math.round(lastLocation.accuracy)).append(" م");
            }
        } else {
            text.append("\nلم يصل أي موقع بعد. على المحاكي استخدم Extended Controls → Location.");
        }
        return text.toString();
    }

    private void checkGps() {
        if (!hasLocationPermission()) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            Toast.makeText(this, "اضغط سماح، ثم افتح فحص الموقع مرة ثانية", Toast.LENGTH_LONG).show();
            return;
        }
        GpsCheck.show(this);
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
        List<String> providers = locationManager.getAllProviders();
        if (hasFineLocationPermission() && providers.contains(LocationManager.GPS_PROVIDER)) {
            try {
                locationManager.requestLocationUpdates(LocationManager.GPS_PROVIDER,
                        1000L, 2f, locationListener);
                started = true;
            } catch (SecurityException e) {
                Log.w("CarDash", "GPS permission denied", e);
            } catch (IllegalArgumentException ignored) { }
        }
        if (providers.contains(LocationManager.NETWORK_PROVIDER)) {
            try {
                locationManager.requestLocationUpdates(LocationManager.NETWORK_PROVIDER,
                        5000L, 10f, locationListener);
                started = true;
            } catch (SecurityException e) {
                Log.w("CarDash", "Network location permission denied", e);
            } catch (IllegalArgumentException ignored) { }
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
                vehicleSpeed = 0f;
                if (standbySpeed != null) standbySpeed.setSpeed(0f);
            }
        }
    };

    private void handleLocation(Location location) {
        if (location == null) return;
        GeoPoint point = GeoPoint.fromLocation(location);
        if (!GeoPoint.isValid(point.latitude, point.longitude)) return;
        boolean firstLocation = lastLocation == null;
        lastLocation = point;
        mapView.setLocation(point);
        updateLocationStatus(point);
        updateVehicleSpeed(location);
        if (standbyVisible && standbySpeed != null) standbySpeed.setSpeed(vehicleSpeed);
        if (standbyVisible && firstLocation) requestWeather();
    }

    private void updateLocationStatus(GeoPoint point) {
        if (mapUnavailable) {
            mapStatus.setText("الخريطة غير متاحة — اضغط ↻ أو تحقق من الإنترنت");
            return;
        }
        if (point == null) {
            mapStatus.setText("جارٍ تحديد الموقع…");
            return;
        }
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

    private boolean isMapsOrigin(String origin) {
        Uri uri = Uri.parse(origin);
        String host = uri.getHost();
        return "https".equals(uri.getScheme())
                && ("www.google.com".equals(host) || "maps.google.com".equals(host)
                || "www.google.com.sa".equals(host));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_LOCATION) return;
        boolean granted = hasLocationPermission();
        if (geoCallback != null) {
            geoCallback.invoke(geoOrigin, granted, false);
            geoCallback = null;
        }
        if (granted) {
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
        View target = urlView != null && urlView.hasFocus() ? urlView : searchInput;
        if (manager != null && target != null) {
            manager.hideSoftInputFromWindow(target.getWindowToken(), 0);
        }
        if (urlView != null) urlView.clearFocus();
        if (searchInput != null) searchInput.clearFocus();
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

    @Override public void onMapAvailable() {
        mapUnavailable = false;
        lastMapError = null;
        updateLocationStatus(lastLocation);
    }

    @Override public void onMapUnavailable() {
        mapUnavailable = true;
        lastMapError = OsmTileCache.getLastError();
        updateLocationStatus(lastLocation);
        Toast.makeText(this, "تعذّر تحميل بلاطات الخريطة. تحقق من الإنترنت ثم اضغط زر ↻.",
                Toast.LENGTH_LONG).show();
    }

    private void reloadMap() {
        mapUnavailable = false;
        lastMapError = null;
        mapView.reloadTiles();
        updateLocationStatus(lastLocation);
        Toast.makeText(this, "إعادة تحميل بلاطات الخريطة", Toast.LENGTH_SHORT).show();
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
    private void setupYouTubeWebView() {
        WebSettings settings = ytWeb.getSettings();
        settings.setMediaPlaybackRequiresUserGesture(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSaveFormData(false);
    }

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
            lastWebError = "SSL: " + error;
            Toast.makeText(MainActivity.this, "خطأ شهادة SSL — تحقق من تاريخ ووقت الجهاز",
                    Toast.LENGTH_LONG).show();
        }

        @Override public void onReceivedError(WebView view, int errorCode, String description,
                                              String failingUrl) {
            lastWebError = description + " (" + errorCode + ")";
        }
    }

    private class CarChromeClient extends WebChromeClient {
        @Override public void onGeolocationPermissionsShowPrompt(String origin,
                GeolocationPermissions.Callback callback) {
            if (!isMapsOrigin(origin)) {
                callback.invoke(origin, false, false);
            } else if (hasLocationPermission()) {
                callback.invoke(origin, true, false);
            } else {
                geoOrigin = origin;
                geoCallback = callback;
                requestPermissions(new String[]{
                        Manifest.permission.ACCESS_FINE_LOCATION,
                        Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            }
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

        @Override public boolean onConsoleMessage(ConsoleMessage message) {
            if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                String text = message.message();
                lastWebError = text.length() > 200 ? text.substring(0, 200) : text;
            }
            return false;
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
            text.setTextColor(ThemeManager.textColor(MainActivity.this));
            text.setTypeface(Fonts.medium(MainActivity.this));
            text.setTextSize(14f);
            text.setGravity(android.view.Gravity.RIGHT | android.view.Gravity.CENTER_VERTICAL);
            text.setPadding(dp(10), dp(10), dp(10), dp(10));
            text.setMinHeight(dp(62));
            return text;
        }
    }
}
