package com.carplay.dash;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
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
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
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

    private WebView mapWeb, ytWeb;
    private View mapCard, rightColumn, youtubeCard, shortcutsCard;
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
        clockView.setText(new SimpleDateFormat(pattern, Locale.US).format(new Date()));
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

        mapCard = findViewById(R.id.mapCard);
        rightColumn = findViewById(R.id.rightColumn);
        youtubeCard = findViewById(R.id.youtubeCard);
        shortcutsCard = findViewById(R.id.shortcutsCard);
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

        setMode(MODE_DASH);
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
        WebView active = (mode == MODE_MAPS) ? mapWeb : ytWeb;
        if (mode != MODE_MAPS && mode != MODE_YOUTUBE && mode != MODE_DASH) active = ytWeb;
        if (active.canGoBack()) {
            active.goBack();
        } else if (mode != MODE_DASH) {
            setMode(MODE_DASH);
        } else {
            super.onBackPressed();
        }
    }

    /* ---------- تبديل الأوضاع بدون إعادة تحميل الـ WebView ---------- */
    private LinearLayout.LayoutParams lp(View v) {
        return (LinearLayout.LayoutParams) v.getLayoutParams();
    }

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void setMode(int newMode) {
        mode = newMode;
        btnDash.setSelected(mode == MODE_DASH);
        btnMaps.setSelected(mode == MODE_MAPS);
        btnYt.setSelected(mode == MODE_YOUTUBE);

        LinearLayout.LayoutParams map = lp(mapCard);
        LinearLayout.LayoutParams right = lp(rightColumn);
        LinearLayout.LayoutParams yt = lp(youtubeCard);
        LinearLayout.LayoutParams sc = lp(shortcutsCard);

        switch (mode) {
            case MODE_MAPS:
                // الخريطة بكامل الشاشة. عمود يوتيوب يبقى "موجوداً" بحجم 1px (INVISIBLE)
                // حتى لا يتوقف الصوت/الفيديو ولا يُعاد تحميل الصفحة.
                mapCard.setVisibility(View.VISIBLE);
                map.weight = 1;
                right.width = 1;
                right.weight = 0;
                right.leftMargin = 0;
                rightColumn.setVisibility(View.INVISIBLE);
                shortcutsCard.setVisibility(View.VISIBLE);
                break;

            case MODE_YOUTUBE:
                mapCard.setVisibility(View.GONE);
                right.width = 0;
                right.weight = 1;
                right.leftMargin = 0;
                rightColumn.setVisibility(View.VISIBLE);
                shortcutsCard.setVisibility(View.GONE);
                yt.weight = 1;
                break;

            default: // MODE_DASH
                mapCard.setVisibility(View.VISIBLE);
                map.weight = 62;
                right.width = 0;
                right.weight = 38;
                right.leftMargin = dp(10);
                rightColumn.setVisibility(View.VISIBLE);
                shortcutsCard.setVisibility(View.VISIBLE);
                yt.weight = 58;
                sc.weight = 42;
                break;
        }

        mapCard.setLayoutParams(map);
        rightColumn.setLayoutParams(right);
        youtubeCard.setLayoutParams(yt);
        shortcutsCard.setLayoutParams(sc);
    }

    /* ---------- فتح تطبيق Google Maps الرسمي ---------- */
    private void openGoogleMapsApp() {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(GMAPS_PKG);
            if (i == null) {
                i = new Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q="));
                i.setPackage(GMAPS_PKG);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i); // صوت يوتيوب يستمر لأننا لا نوقف الـ WebView
        } catch (ActivityNotFoundException e) {
            Toast.makeText(this, "تطبيق خرائط جوجل غير مثبت", Toast.LENGTH_LONG).show();
        }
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
