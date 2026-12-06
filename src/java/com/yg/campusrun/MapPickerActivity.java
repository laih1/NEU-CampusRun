package com.yg.campusrun;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 地图选点：自绘瓦片地图（高德卫星/路网、OSM），中心十字准星即所选位置，
 * 叠加跑道轮廓，支持记住上次操场位置，以及确定位置时自动匹配操场大小与方向角。
 *
 * 输入参数（Intent extras，经纬度为 WGS-84）：
 *   lat / lng / heading / straight / radius / zoom / layer / hasSaved
 * 输出（setResult RESULT_OK）：
 *   lat / lng（WGS-84）/ heading / straight / radius / zoom / layer / matchInfo
 */
public class MapPickerActivity extends Activity {

    private static final String TAG = "CampusRunMap";

    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LNG = "lng";
    public static final String EXTRA_HEADING = "heading";
    public static final String EXTRA_STRAIGHT = "straight";
    public static final String EXTRA_RADIUS = "radius";
    public static final String EXTRA_ZOOM = "zoom";
    public static final String EXTRA_LAYER = "layer";
    public static final String EXTRA_HAS_SAVED = "hasSaved";
    public static final String EXTRA_MATCH_INFO = "matchInfo";

    private WebView web;

    private static final int REQ_LOC = 0x2B10;
    private static final long LOC_TIMEOUT_MS = 12000L;
    private static final long FRESH_MS = 120000L;

    private Handler ui;
    private LocationManager lm;
    private LocationListener locListener;
    private Runnable locTimeout;
    private boolean locating;
    private boolean pendingLocate;
    private volatile boolean matching;
    private volatile boolean destroyed;
    private ExecutorService matchPool;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        ui = new Handler(Looper.getMainLooper());
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        matchPool = Executors.newSingleThreadExecutor();
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(0xFF0E1216);
        getWindow().setNavigationBarColor(0xFF10161C);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF0E1216);

        Intent in = getIntent();
        double lat = in.getDoubleExtra(EXTRA_LAT, 39.9042);
        double lng = in.getDoubleExtra(EXTRA_LNG, 116.4074);
        double heading = in.getDoubleExtra(EXTRA_HEADING, 0);
        double straight = in.getDoubleExtra(EXTRA_STRAIGHT, 84.39);
        double radius = in.getDoubleExtra(EXTRA_RADIUS, 36.8);
        double zoom = in.getDoubleExtra(EXTRA_ZOOM, 17.6);
        boolean hasSaved = in.getBooleanExtra(EXTRA_HAS_SAVED, false);
        String layer = "road";
        if (zoom < 3 || zoom > 18.8) zoom = 17.6;
        if (Math.abs(lat) < 1e-9 && Math.abs(lng) < 1e-9) {
            lat = 39.9042;
            lng = 116.4074;
        }

        try {
            web = new WebView(this);
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setLoadWithOverviewMode(true);
            s.setUseWideViewPort(true);
            s.setSupportZoom(false);
            s.setBuiltInZoomControls(false);
            s.setDisplayZoomControls(false);
            s.setCacheMode(WebSettings.LOAD_CACHE_ELSE_NETWORK);
            s.setTextZoom(100);
            s.setAllowContentAccess(false);
            s.setAllowFileAccessFromFileURLs(false);
            s.setAllowUniversalAccessFromFileURLs(false);
            s.setSavePassword(false);
            s.setSaveFormData(false);
            if (android.os.Build.VERSION.SDK_INT >= 21) {
                s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            }
            web.setBackgroundColor(Color.parseColor("#0B0F13"));
            web.setWebViewClient(new WebViewClient());
            web.setWebChromeClient(new WebChromeClient());
            web.addJavascriptInterface(new Bridge(), "And");
            web.loadUrl(buildUrl(lat, lng, heading, straight, radius, zoom, layer, hasSaved));
            root.addView(web, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        } catch (Throwable e) {
            Log.e(TAG, "WebView init failed", e);
            TextView tv = new TextView(this);
            tv.setText("地图组件不可用：" + e.getMessage()
                    + "\n\n可以返回上一页手动填写经纬度。");
            tv.setTextColor(0xFFB9C6D2);
            tv.setPadding(48, 160, 48, 48);
            root.addView(tv);
        }

        setContentView(root);
    }

    private String buildUrl(double lat, double lng, double heading, double straight,
                            double radius, double zoom, String layer, boolean hasSaved) {
        return String.format(Locale.US,
                "file:///android_asset/map.html?lat=%.7f&lng=%.7f&heading=%.2f&straight=%.2f&radius=%.2f&z=%.2f&layer=%s&saved=%d",
                lat, lng, heading, straight, radius, zoom, layer, hasSaved ? 1 : 0);
    }

    private void finishWith(double lat, double lng, double heading, double straight,
                            double radius, double zoom, String layer, String matchInfo) {
        Intent out = new Intent();
        out.putExtra(EXTRA_LAT, lat);
        out.putExtra(EXTRA_LNG, lng);
        out.putExtra(EXTRA_HEADING, heading);
        out.putExtra(EXTRA_STRAIGHT, straight);
        out.putExtra(EXTRA_RADIUS, radius);
        out.putExtra(EXTRA_ZOOM, zoom);
        out.putExtra(EXTRA_LAYER, layer == null ? "sat" : layer);
        if (matchInfo != null && matchInfo.length() > 0) {
            out.putExtra(EXTRA_MATCH_INFO, matchInfo);
        }
        setResult(RESULT_OK, out);
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    public void onBackPressed() {
        setResult(RESULT_CANCELED);
        finish();
        overridePendingTransition(0, 0);
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        try {
            stopFix();
        } catch (Throwable ignored) {
        }
        if (matchPool != null) {
            try {
                matchPool.shutdownNow();
            } catch (Throwable ignored) {
            }
        }
        if (web != null) {
            try {
                web.removeJavascriptInterface("And");
                web.loadUrl("about:blank");
                web.destroy();
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    /** JS 侧回调：数值已在 HTML 内转成 WGS-84。注意运行在 WebView 的 JS 线程。 */
    private class Bridge {

        @JavascriptInterface
        public void onPick(final double lat, final double lng, final double heading,
                           final double straight, final double radius,
                           final double zoom, final String layer, final String matchInfo) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!valid(lat, lng)) {
                        Toast.makeText(MapPickerActivity.this, "坐标无效：" + lat + "," + lng,
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    finishWith(lat, lng, heading, straight, radius, zoom, layer, matchInfo);
                }
            });
        }

        @JavascriptInterface
        public void autoMatch(final double wgsLat, final double wgsLng,
                              final double heading, final double straight, final double radius,
                              final double zoom, final String layer, final boolean confirmAfter) {
            if (!valid(wgsLat, wgsLng)) {
                js("window.onMatchDone(false, 0, 0, 0, 84.39, 36.8, '', '坐标无效', false);");
                return;
            }
            if (matching) return;
            matching = true;
            matchPool.execute(new Runnable() {
                @Override
                public void run() {
                    PlaygroundMatcher.MatchResult r;
                    try {
                        r = PlaygroundMatcher.match(wgsLat, wgsLng, heading, straight, radius);
                    } catch (Throwable e) {
                        r = new PlaygroundMatcher.MatchResult(false, wgsLat, wgsLng,
                                heading, straight, radius, "当前设置", "匹配异常，已保留当前尺寸");
                    }
                    matching = false;
                    if (destroyed) return;
                    final PlaygroundMatcher.MatchResult res = r;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (destroyed) return;
                            String srcEsc = jsEscape(res.source);
                            String noteEsc = jsEscape(res.note);
                            js(String.format(Locale.US,
                                    "window.onMatchDone(%s, %.7f, %.7f, %.2f, %.2f, %.2f, '%s', '%s', %s);",
                                    res.matched ? "true" : "false",
                                    res.lat, res.lng, res.heading, res.straight, res.radius,
                                    srcEsc, noteEsc, confirmAfter ? "true" : "false"));
                            if (confirmAfter) {
                                final String info = res.matched
                                        ? (res.source + " · " + res.note)
                                        : res.note;
                                ui.postDelayed(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (!destroyed) {
                                            finishWith(res.lat, res.lng, res.heading,
                                                    res.straight, res.radius, zoom, layer, info);
                                        }
                                    }
                                }, 320L);
                            }
                        }
                    });
                }
            });
        }

        @JavascriptInterface
        public void requestMyLocation() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    startLocate();
                }
            });
        }

        @JavascriptInterface
        public void onCancel() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    onBackPressed();
                }
            });
        }

        @JavascriptInterface
        public void log(String msg) {
            Log.i(TAG, "js: " + msg);
        }
    }

    private static String jsEscape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\"", "\\\"")
                .replace("<", "")
                .replace(">", "")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    // ---------------- 定位自己（蓝点） ----------------

    private boolean hasLocationPermission() {
        try {
            return checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable e) {
            return true;
        }
    }

    private void startLocate() {
        if (locating) return;
        if (!hasLocationPermission()) {
            pendingLocate = true;
            try {
                requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION}, REQ_LOC);
            } catch (Throwable e) {
                js("window.setMyPosFailed('无法申请定位权限')");
            }
            return;
        }
        if (MockRunService.running) {
            Toast.makeText(this, "模拟跑动进行中：读到的会是模拟轨迹上的点", Toast.LENGTH_SHORT).show();
        }
        beginFix();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != REQ_LOC) return;
        boolean ok = res != null && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (!ok) {
            pendingLocate = false;
            js("window.setMyPosFailed('未授予定位权限，取不到你的位置')");
            return;
        }
        if (pendingLocate) {
            pendingLocate = false;
            beginFix();
        }
    }

    private void beginFix() {
        if (lm == null) {
            js("window.setMyPosFailed('定位服务不可用')");
            return;
        }
        Location best = null;
        long now = System.currentTimeMillis();
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                Location l = lm.getLastKnownLocation(p);
                if (l == null) continue;
                if (now - l.getTime() > FRESH_MS) continue;
                if (best == null || l.getAccuracy() < best.getAccuracy()) best = l;
            } catch (Throwable ignored) {
            }
        }
        if (best != null) pushFix(best);

        locating = true;
        locListener = new LocationListener() {
            @Override
            public void onLocationChanged(Location l) {
                if (l == null) return;
                pushFix(l);
                stopFix();
            }

            @Override
            public void onStatusChanged(String p, int s, Bundle b) {
            }

            @Override
            public void onProviderEnabled(String p) {
            }

            @Override
            public void onProviderDisabled(String p) {
            }
        };
        boolean any = false;
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, locListener, Looper.getMainLooper());
            any = true;
        } catch (Throwable ignored) {
        }
        try {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 0L, 0f, locListener, Looper.getMainLooper());
            any = true;
        } catch (Throwable ignored) {
        }
        if (!any) {
            locating = false;
            locListener = null;
            if (best == null) js("window.setMyPosFailed('无法注册定位监听（检查定位开关）')");
            return;
        }
        locTimeout = new Runnable() {
            @Override
            public void run() {
                if (!locating) return;
                stopFix();
                js("window.setMyPosFailed('12 秒内没取到定位（室内或定位已关）')");
            }
        };
        ui.postDelayed(locTimeout, LOC_TIMEOUT_MS);
    }

    private void stopFix() {
        locating = false;
        if (locTimeout != null) {
            ui.removeCallbacks(locTimeout);
            locTimeout = null;
        }
        if (lm != null && locListener != null) {
            try {
                lm.removeUpdates(locListener);
            } catch (Throwable ignored) {
            }
        }
        locListener = null;
    }

    private void pushFix(Location l) {
        js(String.format(Locale.US, "window.setMyPos(%.7f, %.7f, %.1f, false);",
                l.getLatitude(), l.getLongitude(), (double) Math.max(3f, l.getAccuracy())));
    }

    private void js(final String code) {
        if (web == null) return;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    web.evaluateJavascript(code, null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static boolean valid(double lat, double lng) {
        return !Double.isNaN(lat) && !Double.isNaN(lng)
                && Math.abs(lat) <= 90.0 && Math.abs(lng) <= 180.0
                && !(Math.abs(lat) < 1e-9 && Math.abs(lng) < 1e-9);
    }
}
