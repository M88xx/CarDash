package com.carplay.dash;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.net.http.SslError;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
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
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final int MODE_DASH = 0, MODE_MAPS = 1, MODE_YOUTUBE = 2;
    private static final String MAPS_URL = "https://www.google.com/maps";
    private static final String YT_URL = "https://m.youtube.com";
    private static final String GMAPS_PKG = "com.google.android.apps.maps";

    private static final int BROWSER_OFF = 0, BROWSER_OVER_MAP = 1, BROWSER_OVER_YOUTUBE = 2;
    private static final float DEFAULT_SPLIT = 0.62f, DEFAULT_VIDEO = 0.58f;

    private WebView mapWeb, ytWeb, browserWeb;
    private SplitLayout contentSplit, sideSplit;
    private FrameLayout mapCard, youtubeCard;
    private View browserPanel;
    private EditText urlView;
    private TextView dateView;
    private SharedPreferences prefs;
    private int browserSlot = BROWSER_OFF;
    private View bookmarksView;
    private BrowserHome browserHome;
    private DockIcon btnBrowser;
    private String lastWebError = "-";
    private DockIcon btnDash, btnMaps, btnYt;
    private TextView clockView, netView;
    private FrameLayout fullscreenContainer;

    private View customView;
    private WebChromeClient.CustomViewCallback customCallback;

    private static final int REQ_LOCATION = 1;
    private String geoOrigin;
    private GeolocationPermissions.Callback geoCallback;

    private int mode = MODE_DASH;
    private final Handler handler = new Handler();

    /* ---------- الساعة (Handler: تعمل على API 16) ---------- */
    private final Runnable clockTask = new Runnable() {
        @Override
        public void run() {
            updateClock();
            long now = System.currentTimeMillis();
            handler.postDelayed(this, 60000 - (now % 60000) + 50);
        }
    };

    private void updateClock() {
        String pattern = DateFormat.is24HourFormat(this) ? "HH:mm" : "h:mm";
        Date now = new Date();
        clockView.setText(new SimpleDateFormat(pattern, Locale.US).format(now));
        // التاريخ الميلادي: اسم اليوم ثم الأرقام
        dateView.setText(new SimpleDateFormat("EEEE", new Locale("ar")).format(now)
                + "\n" + new SimpleDateFormat("d/M/yyyy", Locale.US).format(now));
    }

    /* ---------- حالة الشبكة ---------- */
    private final BroadcastReceiver netReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            updateNetwork();
        }
    };

    private void updateNetwork() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        NetworkInfo ni = cm.getActiveNetworkInfo();
        if (ni != null && ni.isConnected()) {
            int t = ni.getType();
            netView.setText(t == ConnectivityManager.TYPE_WIFI ? "Wi-Fi"
                    : t == ConnectivityManager.TYPE_ETHERNET ? "LAN" : "Data");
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

        prefs = getSharedPreferences("ui", MODE_PRIVATE);
        contentSplit = (SplitLayout) findViewById(R.id.contentRow);
        sideSplit = (SplitLayout) findViewById(R.id.rightColumn);
        mapCard = (FrameLayout) findViewById(R.id.mapCard);
        youtubeCard = (FrameLayout) findViewById(R.id.youtubeCard);
        browserPanel = findViewById(R.id.browserPanel);
        browserWeb = (WebView) findViewById(R.id.browserWebView);
        urlView = (EditText) findViewById(R.id.urlView);
        dateView = (TextView) findViewById(R.id.dateView);
        mapWeb = (WebView) findViewById(R.id.mapWebView);
        ytWeb = (WebView) findViewById(R.id.ytWebView);
        clockView = (TextView) findViewById(R.id.clockView);
        netView = (TextView) findViewById(R.id.netView);
        fullscreenContainer = (FrameLayout) findViewById(R.id.fullscreenContainer);

        btnDash = (DockIcon) findViewById(R.id.btnDash);
        btnMaps = (DockIcon) findViewById(R.id.btnMaps);
        btnYt = (DockIcon) findViewById(R.id.btnYoutube);
        btnDash.setIconType(DockIcon.DASHBOARD);
        btnMaps.setIconType(DockIcon.MAPS);
        btnYt.setIconType(DockIcon.YOUTUBE);

        btnDash.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMode(MODE_DASH); }
        });
        btnMaps.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMode(MODE_MAPS); }
        });
        btnYt.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { setMode(MODE_YOUTUBE); }
        });

        findViewById(R.id.btnOpenGmaps).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openGoogleMapsApp(); }
        });
        findViewById(R.id.btnReloadMap).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { mapWeb.loadUrl(MAPS_URL); }
        });
        findViewById(R.id.btnYtHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ytWeb.loadUrl(YT_URL); }
        });

        setupWebView(mapWeb);
        setupWebView(ytWeb);
        mapWeb.loadUrl(MAPS_URL);
        ytWeb.loadUrl(YT_URL);

        setupSplits();
        btnBrowser = (DockIcon) findViewById(R.id.btnBrowser);
        btnBrowser.setIconType(DockIcon.BROWSER);
        btnBrowser.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleBrowser(); }
        });
        setupBrowser();
        findViewById(R.id.btnSettings).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showSettings(); }
        });
        ((DockIcon) findViewById(R.id.btnSettings)).setIconType(DockIcon.SETTINGS);

        setMode(MODE_DASH);
        setBrowserSlot(prefs.getBoolean("browserAuto", false) ? browserPlace() : BROWSER_OFF);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // ملاحظة: عمداً لا نستدعي WebView.onPause() كي يستمر صوت يوتيوب في الخلفية
        handler.removeCallbacks(clockTask);
        handler.post(clockTask);
        registerReceiver(netReceiver, new IntentFilter(ConnectivityManager.CONNECTIVITY_ACTION));
        updateNetwork();
    }

    @Override
    protected void onPause() {
        super.onPause();
        handler.removeCallbacks(clockTask);
        try { unregisterReceiver(netReceiver); } catch (IllegalArgumentException ignored) { }
    }

    @Override
    protected void onDestroy() {
        destroyWebView(mapWeb);
        destroyWebView(ytWeb);
        destroyWebView(browserWeb);
        super.onDestroy();
    }

    private void destroyWebView(WebView w) {
        if (w == null) return;
        ViewGroup parent = (ViewGroup) w.getParent();
        if (parent != null) parent.removeView(w);
        w.destroy();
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
        boolean onMapSide = mode == MODE_MAPS;
        WebView active = onMapSide ? mapWeb : ytWeb;
        if (browserSlot == (onMapSide ? BROWSER_OVER_MAP : BROWSER_OVER_YOUTUBE)) {
            active = browserWeb;
        }
        boolean onBookmarks = bookmarksView.getVisibility() == View.VISIBLE;
        if (active == browserWeb && !onBookmarks) {
            browserBack();
        } else if (active != browserWeb && active.canGoBack()) {
            active.goBack();
        } else if (mode != MODE_DASH) {
            setMode(MODE_DASH);
        } else {
            super.onBackPressed();
        }
    }

    /* ---------- تبديل الأوضاع بدون إعادة تحميل الـ WebView ---------- */
    private void setMode(int newMode) {
        mode = newMode;
        btnDash.setSelected(mode == MODE_DASH);
        btnMaps.setSelected(mode == MODE_MAPS);
        btnYt.setSelected(mode == MODE_YOUTUBE);

        contentSplit.setShown(mode == MODE_MAPS ? SplitLayout.ONLY_FIRST
                : mode == MODE_YOUTUBE ? SplitLayout.ONLY_SECOND : SplitLayout.BOTH);
        sideSplit.setShown(mode == MODE_YOUTUBE ? SplitLayout.ONLY_FIRST : SplitLayout.BOTH);
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    /* ---------- المقاسات والجهة (تُحفظ) ---------- */
    private void setupSplits() {
        sideSplit.setVertical(true);
        contentSplit.setRatio(prefs.getFloat("split", DEFAULT_SPLIT));
        sideSplit.setRatio(prefs.getFloat("video", DEFAULT_VIDEO));
        contentSplit.setSwapped(prefs.getBoolean("mapRight", false));
        contentSplit.setListener(new SplitLayout.Listener() {
            @Override public void onRatioChanged(float r) {
                prefs.edit().putFloat("split", r).apply();
            }
        });
        sideSplit.setListener(new SplitLayout.Listener() {
            @Override public void onRatioChanged(float r) {
                prefs.edit().putFloat("video", r).apply();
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
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                if (!urlView.hasFocus() && view.getVisibility() == View.VISIBLE) urlView.setText(url);
            }
        });

        findViewById(R.id.btnBrowserBack).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { browserBack(); }
        });
        findViewById(R.id.btnBrowserReload).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { browserWeb.reload(); }
        });
        bookmarksView = findViewById(R.id.bookmarksView);
        browserHome = new BrowserHome(this, prefs, (GridView) bookmarksView,
                new BrowserHome.Opener() {
                    @Override public void open(String url) { openUrl(url); }
                });
        findViewById(R.id.btnBrowserHome).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showBookmarks(); }
        });
        findViewById(R.id.btnBrowserStar).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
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
            @Override public void onClick(View v) { setBrowserSlot(BROWSER_OFF); }
        });
        urlView.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, KeyEvent event) {
                if (event != null && event.getAction() != KeyEvent.ACTION_DOWN) return true;
                openAddress(v.getText().toString());
                return true;
            }
        });
    }

    private void openAddress(String text) {
        String t = text.trim();
        if (t.length() == 0) return;
        String url;
        if (t.startsWith("http://") || t.startsWith("https://")) {
            url = t;
        } else if (t.indexOf(' ') < 0 && t.indexOf('.') > 0) {
            url = "https://" + t;
        } else {
            url = "https://www.google.com/search?q=" + Uri.encode(t);
        }
        openUrl(url);
    }

    private void openUrl(String url) {
        hideKeyboard();
        bookmarksView.setVisibility(View.GONE);
        browserWeb.setVisibility(View.VISIBLE);
        urlView.setText(url);
        browserWeb.loadUrl(url);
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
        return prefs.getInt("browserPlace", BROWSER_OVER_MAP);
    }

    private void toggleBrowser() {
        if (browserSlot != BROWSER_OFF) {
            setBrowserSlot(BROWSER_OFF);
            return;
        }
        int place = browserPlace();
        // إذا كانت النافذة المقصودة مخفية نرجع للوضع المقسوم
        if (mode == (place == BROWSER_OVER_MAP ? MODE_YOUTUBE : MODE_MAPS)) setMode(MODE_DASH);
        setBrowserSlot(place);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        imm.hideSoftInputFromWindow(urlView.getWindowToken(), 0);
        urlView.clearFocus();
    }

    /** المتصفح يغطي إحدى النافذتين؛ ما تحته يبقى يعمل (فيستمر صوت يوتيوب). */
    private void setBrowserSlot(int slot) {
        browserSlot = slot;
        btnBrowser.setSelected(slot != BROWSER_OFF);
        if (slot == BROWSER_OFF) {
            hideKeyboard();
            browserPanel.setVisibility(View.GONE);
            return;
        }
        FrameLayout target = slot == BROWSER_OVER_MAP ? mapCard : youtubeCard;
        ViewGroup parent = (ViewGroup) browserPanel.getParent();
        if (parent != target) {
            parent.removeView(browserPanel);
            target.addView(browserPanel);
        }
        browserPanel.setVisibility(View.VISIBLE);
    }

    /* ---------- نافذة الإعدادات ---------- */
    private void showSettings() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(10), dp(20), dp(10));

        addChoices(box, "مكان الخريطة", new String[]{"يسار (يوتيوب يمين)", "يمين (يوتيوب يسار)"},
                prefs.getBoolean("mapRight", false) ? 1 : 0, new Choice() {
                    @Override public void picked(int i) {
                        prefs.edit().putBoolean("mapRight", i == 1).apply();
                        contentSplit.setSwapped(i == 1);
                    }
                });
        addChoices(box, "مكان المتصفح", new String[]{"بدل الخريطة", "بدل يوتيوب"},
                browserPlace() - 1, new Choice() {
                    @Override public void picked(int i) {
                        prefs.edit().putInt("browserPlace", i + 1).apply();
                        if (browserSlot != BROWSER_OFF) setBrowserSlot(i + 1);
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

        // معلومات للمساعدة في تشخيص مشاكل العرض
        TextView info = new TextView(this);
        info.setText("Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nWebView: " + mapWeb.getSettings().getUserAgentString()
                + "\nLast error: " + lastWebError);
        info.setTextSize(13);
        info.setPadding(0, dp(12), 0, 0);
        box.addView(info);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        new AlertDialog.Builder(this)
                .setTitle("الإعدادات")
                .setView(scroll)
                .setPositiveButton("تم", null)
                .setNegativeButton("فحص GPS", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        checkGps();
                    }
                })
                .setNeutralButton("المقاسات الافتراضية", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface dialog, int which) {
                        prefs.edit().remove("split").remove("video").apply();
                        contentSplit.setRatio(DEFAULT_SPLIT);
                        sideSplit.setRatio(DEFAULT_VIDEO);
                    }
                })
                .show();
    }

    private interface Choice {
        void picked(int index);
    }

    private void addChoices(LinearLayout box, String title, String[] labels, int selected,
                            final Choice choice) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18);
        t.setTextColor(0xFF0A84FF);
        t.setPadding(0, dp(8), 0, dp(4));
        box.addView(t);

        RadioGroup group = new RadioGroup(this);
        for (int i = 0; i < labels.length; i++) {
            RadioButton b = new RadioButton(this);
            b.setId(i + 1);
            b.setText(labels[i]);
            b.setMinHeight(dp(44));
            group.addView(b);
        }
        group.check(selected + 1);
        group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(RadioGroup g, int checkedId) {
                choice.picked(checkedId - 1);
            }
        });
        box.addView(group);
    }

    /* ---------- فتح تطبيق Google Maps الرسمي ---------- */
    private void openGoogleMapsApp() {
        Intent i = getPackageManager().getLaunchIntentForPackage(GMAPS_PKG);
        if (i == null) {
            // التطبيق غير مثبت: نفتح الخرائط في متصفح الشاشة
            i = new Intent(Intent.ACTION_VIEW, Uri.parse(MAPS_URL));
        }
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(i); // صوت يوتيوب يستمر لأننا لا نوقف الـ WebView
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "لا يوجد متصفح في الشاشة", Toast.LENGTH_LONG).show();
        }
    }

    private void checkGps() {
        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, REQ_LOCATION);
            Toast.makeText(this, "اضغط سماح، ثم افتح فحص GPS مرة ثانية", Toast.LENGTH_LONG).show();
            return;
        }
        GpsCheck.show(this);
    }

    /* ---------- إعداد الـ WebView ---------- */
    @SuppressLint("SetJavaScriptEnabled")
    private void setupWebView(WebView wv) {
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAppCacheEnabled(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        if (Build.VERSION.SDK_INT >= 17) {
            s.setMediaPlaybackRequiresUserGesture(false);
        }

        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        if (Build.VERSION.SDK_INT >= 21) {
            cm.setAcceptThirdPartyCookies(wv, true);
        }

        wv.setBackgroundColor(Color.BLACK);
        wv.setWebViewClient(new CarWebViewClient());
        wv.setWebChromeClient(new CarChromeClient());
    }

    private class CarWebViewClient extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String url) {
            // نبقى داخل الـ WebView لروابط http/https فقط، ونحجب intent:// و market:// ...
            return !(url.startsWith("http://") || url.startsWith("https://"));
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError error) {
            handler.cancel(); // لا نتجاوز أخطاء الشهادات لأسباب أمنية
            Toast.makeText(MainActivity.this, "خطأ شهادة SSL — تحقق من تاريخ ووقت الجهاز",
                    Toast.LENGTH_LONG).show();
        }
    }

    /* ---------- إذن الموقع للخريطة ---------- */
    private boolean hasLocationPermission() {
        if (Build.VERSION.SDK_INT < 23) return true;
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    /** الموقع لصفحات خرائط جوجل فقط (وليس يوتيوب أو أي موقع آخر). */
    private boolean isMapsOrigin(String origin) {
        Uri u = Uri.parse(origin);
        String host = u.getHost();
        return "https".equals(u.getScheme())
                && ("www.google.com".equals(host) || "maps.google.com".equals(host)
                || "www.google.com.sa".equals(host));
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        if (requestCode != REQ_LOCATION || geoCallback == null) return;
        boolean granted = hasLocationPermission();
        geoCallback.invoke(geoOrigin, granted, false);
        geoCallback = null;
        if (!granted) {
            Toast.makeText(this, "فعّل إذن الموقع للتطبيق من الإعدادات", Toast.LENGTH_LONG).show();
        }
    }

    private class CarChromeClient extends WebChromeClient {
        @Override
        public void onGeolocationPermissionsShowPrompt(String origin,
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

        @Override
        public void onShowCustomView(View view, CustomViewCallback callback) {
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

        @Override
        public void onHideCustomView() {
            hideCustomView();
        }

        @Override
        public boolean onConsoleMessage(ConsoleMessage m) {
            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                String text = m.message();
                lastWebError = text.length() > 200 ? text.substring(0, 200) : text;
            }
            return false;
        }

        @Override
        public Bitmap getDefaultVideoPoster() {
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
}
