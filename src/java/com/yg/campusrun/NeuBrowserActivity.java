package com.yg.campusrun;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.Locale;

/**
 * 内置东大校园乐跑浏览器：
 * - 自动同步首页点位过滤配置并隐藏网页内点位按钮
 * - 监听网页内「开始乐跑」按钮，点击后才从操场待命状态正式开始模拟跑动
 * - 后台运行保活 + 跑完自动发高优先级通知提醒
 * - 缩小态为 Gemini 圆形图标，展开态透明底
 */
public class NeuBrowserActivity extends Activity {

    private static final String TAG = "NeuBrowser";
    private static final String PREFS = "campusrun_prefs";
    private static final String K_LAST_RUN_URL = "last_neu_run_url";
    private static final String K_LAST_RUN_URL_WEBVPN = "last_neu_run_url_webvpn";
    private static final String K_LAST_RUN_URL_CAMPUS = "last_neu_run_url_campus";
    private static final String K_LAST_ROUTE_CAMPUS = "last_route_campus";
    private static final String K_RF_EXCLUDE = "rf_exclude";
    private static final String K_RF_OFF = "rf_off";
    private static final String K_REMEMBER_LOGIN = "remember_login";
    private static final String MOCK_OP = "android:mock_location";

    public static final String URL_WEBVPN = "https://webvpn.neu.edu.cn/";
    public static final String URL_DIRECT = "https://portal.neu.edu.cn";

    private static final int REQ_CAM = 0x3C01;

    private static final int C_BAR = 0xFFFFFFFF;
    private static final int C_DIALOG = 0xFFFFFFFF;
    private static final int C_BORDER = 0xFFDDD8CE;
    private static final int C_INPUT = 0xFFEFECE6;
    private static final int C_MAIN = 0xFFC84B31;
    private static final int C_MAIN_BG = 0xFFFBF0EC;
    private static final int C_MAIN_DEEP = 0xFF9F3520;
    private static final int C_GREEN = 0xFF2A6F4E;
    private static final int C_GREEN_BG = 0xFFECF5F0;
    private static final int C_WARN = 0xFF9A5B13;
    private static final int C_WARN_BG = 0xFFFDF4E7;
    private static final int C_ERR = 0xFFC93B3B;
    private static final int C_ERR_BG = 0xFFFCEFEF;
    private static final int C_TEXT = 0xFF18181B;
    private static final int C_SUB = 0xFF66625B;

    private WebView web;
    private ProgressBar progressBar;
    private LinearLayout hintBanner;
    private TextView tvHintBanner;
    private TextView btnBack;
    private TextView tvRunPill;
    private ImageView ivFab;
    private LinearLayout floatPanel;
    private TextView tvFloatStat;
    private Button btnFloatToggle;
    private Button btnFloatCheckIn;
    private FrameLayout floatContainer;
    private View floatDismissMask;

    private SharedPreferences sp;
    private PermissionRequest pendingWebPerm;
    private PowerManager.WakeLock wakeLock;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean polling = false;
    private boolean floatOpen = false;
    private int savedBallLeft = -1;
    private int savedBallTop = -1;
    private int lastUiMode = -1; // 0=idle 1=standby 2=moving
    private String lastDistText = "";
    private long lastAutoJumpMs = 0L;
    private int autoJumpCount = 0;
    private boolean didNetworkFallback = false;
    private long lastAutoLoginMs = 0L;
    private String lastInjectedUrl = "";
    private long lastInjectedAt = 0L;

    private final Runnable pollRun = new Runnable() {
        @Override
        public void run() {
            updateRunStatusUi();
            if (polling) ui.postDelayed(this, 1200L);
        }
    };

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(C_BAR);
            getWindow().setNavigationBarColor(C_BAR);
            if (Build.VERSION.SDK_INT >= 23) {
                int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                getWindow().getDecorView().setSystemUiVisibility(flags);
            }
        }

        sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        acquireWakeLock();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(C_BAR);

        // ---- 顶部导航栏 ----
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(C_BAR);
        bar.setPadding(dp(8), dp(6), dp(10), dp(6));

        TextView btnHome = barBtn("‹ 首页", C_MAIN, 13.5f);
        btnHome.setTypeface(Typeface.DEFAULT_BOLD);
        btnHome.setContentDescription("返回首页");
        btnHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 保持浏览器实例存活，避免切换首页后丢失 WebView 会话与登录态
                try {
                    Intent home = new Intent(NeuBrowserActivity.this, MainActivity.class);
                    home.addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT | Intent.FLAG_ACTIVITY_SINGLE_TOP);
                    startActivity(home);
                    overridePendingTransition(0, 0);
                } catch (Throwable ignored) {
                    finish();
                }
            }
        });

        btnBack = barBtn("←", C_BORDER, 17f);
        btnBack.setContentDescription("网页后退");
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null && web.canGoBack()) web.goBack();
                else Toast.makeText(NeuBrowserActivity.this, "已是网页第一页", Toast.LENGTH_SHORT).show();
            }
        });

        TextView btnReload = barBtn("↻", C_TEXT, 16f);
        btnReload.setContentDescription("刷新网页");
        btnReload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null) web.reload();
            }
        });

        TextView btnRoute = barBtn("入口 ▾", C_SUB, 12.5f);
        btnRoute.setContentDescription("切换东大乐跑入口");
        btnRoute.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRouteDialog();
            }
        });

        View spacer = new View(this);

        tvRunPill = new TextView(this);
        tvRunPill.setTextSize(12f);
        tvRunPill.setTypeface(Typeface.DEFAULT_BOLD);
        tvRunPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        tvRunPill.setContentDescription("运行状态，点击展开悬浮控制");
        tvRunPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFloatPanel();
            }
        });

        bar.addView(btnHome);
        bar.addView(btnBack);
        bar.addView(btnReload);
        bar.addView(btnRoute);
        bar.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        bar.addView(tvRunPill);
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));

        // ---- 非阻塞首次引导提示条 ----
        hintBanner = new LinearLayout(this);
        hintBanner.setOrientation(LinearLayout.HORIZONTAL);
        hintBanner.setGravity(Gravity.CENTER_VERTICAL);
        hintBanner.setBackgroundColor(C_MAIN_BG);
        hintBanner.setPadding(dp(12), dp(8), dp(10), dp(8));
        hintBanner.setVisibility(View.GONE);

        tvHintBanner = new TextView(this);
        tvHintBanner.setTextSize(12f);
        tvHintBanner.setTextColor(C_MAIN_DEEP);
        tvHintBanner.setLineSpacing(dp(2), 1f);
        hintBanner.addView(tvHintBanner, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView btnDismissHint = new TextView(this);
        btnDismissHint.setText("知道了");
        btnDismissHint.setTextSize(12f);
        btnDismissHint.setTypeface(Typeface.DEFAULT_BOLD);
        btnDismissHint.setTextColor(0xFFFFFFFF);
        btnDismissHint.setBackground(round(C_MAIN, 99f));
        btnDismissHint.setPadding(dp(10), dp(4), dp(10), dp(4));
        btnDismissHint.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hintBanner.setVisibility(View.GONE);
            }
        });
        LinearLayout.LayoutParams dhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dhLp.leftMargin = dp(8);
        hintBanner.addView(btnDismissHint, dhLp);
        root.addView(hintBanner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---- WebView + 进度条覆盖层 + 悬浮控制层 ----
        FrameLayout contentFrame = new FrameLayout(this);
        try {
            web = new WebView(this);
            // 使用默认 LAYER_TYPE_NONE，交给 Chromium 原生 GPU 合成器直接渲染，避免二次离屏缓冲造成地图卡顿
            setupWebView(web);
            contentFrame.addView(web, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            // 按上次成功网络智能选择入口（校园网直连 / 校外 WebVPN），不通则自动切换回退
            final boolean preferCampus = sp.getBoolean(K_LAST_ROUTE_CAMPUS, false);
            String target = getSavedRunUrl(preferCampus);
            if (target != null) {
                web.loadUrl(target);
            } else {
                web.loadUrl(preferCampus ? URL_DIRECT : URL_WEBVPN);
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) showNoSavedUrlNoticeDialog(preferCampus);
                    }
                }, 260L);
            }
        } catch (Throwable e) {
            Log.e(TAG, "WebView init failed", e);
            TextView err = new TextView(this);
            err.setText("内置浏览器初始化失败：" + e.getMessage());
            err.setTextColor(C_TEXT);
            err.setPadding(dp(20), dp(40), dp(20), dp(20));
            contentFrame.addView(err);
        }

        progressBar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams pbLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(2));
        pbLp.gravity = Gravity.TOP;
        contentFrame.addView(progressBar, pbLp);

        buildFloatingTool(contentFrame);
        root.addView(contentFrame, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(root);
        updateRunStatusUi();
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CampusRun::browser");
                wakeLock.setReferenceCounted(false);
                wakeLock.acquire(4 * 60 * 60 * 1000L);
            }
        } catch (Throwable ignored) {
        }
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------- 页内可拖动悬浮控制工具（图标缩小态 + 透明展开底） ----------------

    private void buildFloatingTool(final FrameLayout parent) {
        parent.setClipChildren(false);
        floatContainer = new FrameLayout(this);
        floatContainer.setClipChildren(false);
        floatContainer.setClipToPadding(false);
        FrameLayout.LayoutParams cLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cLp.gravity = Gravity.TOP | Gravity.START;
        cLp.leftMargin = dp(12);
        cLp.topMargin = dp(170);

        ivFab = new ImageView(this);
        int resId = getResources().getIdentifier("ic_float_ctrl", "drawable", getPackageName());
        if (resId == 0) resId = getResources().getIdentifier("ic_launcher", "drawable", getPackageName());
        if (resId != 0) ivFab.setImageResource(resId);
        ivFab.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ivFab.setContentDescription("悬浮控制球，点击展开跑步控制面板");
        ivFab.setClickable(true);
        ivFab.setFocusable(true);
        ivFab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFloatPanel();
            }
        });
        if (Build.VERSION.SDK_INT >= 21) {
            ivFab.setElevation(dp(4));
            ivFab.setOutlineProvider(new ViewOutlineProvider() {
                @Override
                public void getOutline(View view, Outline outline) {
                    int inset = dp(2);
                    outline.setOval(inset, inset, Math.max(inset + 1, view.getWidth() - inset),
                            Math.max(inset + 1, view.getHeight() - inset));
                }
            });
            ivFab.setClipToOutline(false);
        }

        ivFab.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private int startL, startT;
            private boolean moved;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) floatContainer.getLayoutParams();
                int act = e.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startL = lp.leftMargin;
                    startT = lp.topMargin;
                    moved = false;
                    return true;
                } else if (act == MotionEvent.ACTION_MOVE) {
                    float dx = e.getRawX() - downX;
                    float dy = e.getRawY() - downY;
                    if (Math.hypot(dx, dy) > dp(6)) moved = true;
                    if (moved) {
                        int maxL = Math.max(0, parent.getWidth() - floatContainer.getWidth());
                        int maxT = Math.max(0, parent.getHeight() - floatContainer.getHeight());
                        lp.leftMargin = Math.max(0, Math.min(maxL, Math.round(startL + dx)));
                        lp.topMargin = Math.max(0, Math.min(maxT, Math.round(startT + dy)));
                        floatContainer.setLayoutParams(lp);
                    }
                    return true;
                } else if (act == MotionEvent.ACTION_UP) {
                    if (!moved) v.performClick();
                    return true;
                }
                return false;
            }
        });

        // 展开态：高对比半透明浅色悬浮卡片，确保在卫星/亮色地图上清晰可读
        floatPanel = new LinearLayout(this);
        floatPanel.setOrientation(LinearLayout.VERTICAL);
        floatPanel.setBackground(roundStroke(0xF5FFFFFF, 16f, C_BORDER));
        floatPanel.setPadding(dp(10), dp(10), dp(10), dp(10));
        if (Build.VERSION.SDK_INT >= 21) floatPanel.setElevation(dp(10));
        floatPanel.setVisibility(View.GONE);

        tvFloatStat = new TextView(this);
        tvFloatStat.setText("未启动模拟");
        tvFloatStat.setTextSize(12f);
        tvFloatStat.setTypeface(Typeface.DEFAULT_BOLD);
        tvFloatStat.setTextColor(C_TEXT);
        tvFloatStat.setBackground(round(C_INPUT, 10f));
        tvFloatStat.setPadding(dp(10), dp(6), dp(10), dp(6));
        tvFloatStat.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(dp(168), ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.bottomMargin = dp(8);
        floatPanel.addView(tvFloatStat, stLp);

        btnFloatToggle = floatBtn("立即开跑", true);
        btnFloatToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MockRunService.running && !MockRunService.sStandby) {
                    pauseMockFromBrowser();
                } else {
                    beginMovingNow();
                }
            }
        });
        floatPanel.addView(btnFloatToggle, new LinearLayout.LayoutParams(dp(168), dp(36)));

        Button btnAdd500 = floatBtn("+500m", false);
        btnAdd500.setTextColor(C_MAIN_DEEP);
        btnAdd500.setBackground(roundStroke(C_MAIN_BG, 10f, 0xFFE6B3A6));
        btnAdd500.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                add500mFromBrowser();
            }
        });
        LinearLayout.LayoutParams a5Lp = new LinearLayout.LayoutParams(dp(168), dp(34));
        a5Lp.topMargin = dp(6);
        floatPanel.addView(btnAdd500, a5Lp);

        btnFloatCheckIn = floatBtn("扫脸打卡", false);
        btnFloatCheckIn.setTextColor(C_GREEN);
        btnFloatCheckIn.setBackground(round(C_GREEN_BG, 10f));
        btnFloatCheckIn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleCheckInFromBrowser();
            }
        });
        LinearLayout.LayoutParams ckLp = new LinearLayout.LayoutParams(dp(168), dp(34));
        ckLp.topMargin = dp(6);
        floatPanel.addView(btnFloatCheckIn, ckLp);

        LinearLayout subRow = new LinearLayout(this);
        subRow.setOrientation(LinearLayout.HORIZONTAL);
        subRow.setPadding(0, dp(6), 0, 0);
        Button btnStop = floatBtn("停止", false);
        btnStop.setTextColor(C_ERR);
        btnStop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopMockFromBrowser(true);
                toggleFloatPanel();
            }
        });
        Button btnRef = floatBtn("刷新", false);
        btnRef.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null) web.reload();
                toggleFloatPanel();
            }
        });
        Button btnClose = floatBtn("收起", false);
        btnClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleFloatPanel();
            }
        });
        LinearLayout.LayoutParams lp0 = new LinearLayout.LayoutParams(0, dp(32), 1f);
        lp0.rightMargin = dp(5);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, dp(32), 1f);
        lp1.rightMargin = dp(5);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, dp(32), 1f);
        subRow.addView(btnStop, lp0);
        subRow.addView(btnRef, lp1);
        subRow.addView(btnClose, lp2);
        floatPanel.addView(subRow, new LinearLayout.LayoutParams(dp(168), ViewGroup.LayoutParams.WRAP_CONTENT));

        floatDismissMask = new View(this);
        floatDismissMask.setBackgroundColor(Color.TRANSPARENT);
        floatDismissMask.setVisibility(View.GONE);
        floatDismissMask.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (floatOpen) toggleFloatPanel();
            }
        });
        parent.addView(floatDismissMask, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        floatContainer.addView(ivFab, new FrameLayout.LayoutParams(dp(46), dp(46)));
        floatContainer.addView(floatPanel);
        parent.addView(floatContainer, cLp);
    }

    private void toggleFloatPanel() {
        floatOpen = !floatOpen;
        if (floatDismissMask != null) floatDismissMask.setVisibility(floatOpen ? View.VISIBLE : View.GONE);
        if (floatContainer != null && floatContainer.getParent() instanceof View) {
            final View parent = (View) floatContainer.getParent();
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) floatContainer.getLayoutParams();
            if (floatOpen) {
                savedBallLeft = lp.leftMargin;
                savedBallTop = lp.topMargin;
                // 展开前先按面板真实宽度（168dp 内容 + 左右各 10dp 内边距）钳制位置，避免被右边缘压扁测量
                int targetW = dp(188);
                int targetH = dp(248);
                int pw = parent.getWidth();
                int ph = parent.getHeight();
                if (pw > 0) {
                    int maxL = Math.max(dp(8), pw - targetW - dp(8));
                    lp.leftMargin = Math.max(dp(8), Math.min(maxL, lp.leftMargin));
                }
                if (ph > 0) {
                    int maxT = Math.max(dp(8), ph - targetH - dp(8));
                    lp.topMargin = Math.max(dp(8), Math.min(maxT, lp.topMargin));
                }
                floatContainer.setLayoutParams(lp);
            } else if (savedBallLeft >= 0 && savedBallTop >= 0) {
                int ballSize = dp(46);
                int pw = parent.getWidth();
                int ph = parent.getHeight();
                int maxL = pw > 0 ? Math.max(0, pw - ballSize) : savedBallLeft;
                int maxT = ph > 0 ? Math.max(0, ph - ballSize) : savedBallTop;
                lp.leftMargin = Math.max(0, Math.min(maxL, savedBallLeft));
                lp.topMargin = Math.max(0, Math.min(maxT, savedBallTop));
                floatContainer.setLayoutParams(lp);
            }
        }
        if (ivFab != null) ivFab.setVisibility(floatOpen ? View.GONE : View.VISIBLE);
        if (floatPanel != null) floatPanel.setVisibility(floatOpen ? View.VISIBLE : View.GONE);
        if (floatOpen && floatContainer != null && floatContainer.getParent() instanceof View) {
            final View parent = (View) floatContainer.getParent();
            floatContainer.post(new Runnable() {
                @Override
                public void run() {
                    if (!floatOpen || floatContainer == null) return;
                    FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) floatContainer.getLayoutParams();
                    int panelW = Math.max(dp(188), floatPanel != null ? floatPanel.getWidth() : 0);
                    int panelH = Math.max(dp(220), floatPanel != null ? floatPanel.getHeight() : 0);
                    int maxL = Math.max(dp(8), parent.getWidth() - panelW - dp(8));
                    int maxT = Math.max(dp(8), parent.getHeight() - panelH - dp(8));
                    int newL = Math.max(dp(8), Math.min(maxL, lp.leftMargin));
                    int newT = Math.max(dp(8), Math.min(maxT, lp.topMargin));
                    if (newL != lp.leftMargin || newT != lp.topMargin) {
                        lp.leftMargin = newL;
                        lp.topMargin = newT;
                        floatContainer.setLayoutParams(lp);
                    }
                }
            });
        }
        lastUiMode = -1;
        updateRunStatusUi();
    }

    /** 网页点击「开始乐跑」或悬浮窗点「立即开跑」时正式开始移动。 */
    private void beginMovingNow() {
        if (MockRunService.running && MockRunService.sStandby) {
            Intent go = new Intent(this, MockRunService.class);
            go.setAction(MockRunService.ACTION_BEGIN_MOVE);
            try {
                startService(go);
                Toast.makeText(this, "已开始逆时针模拟跑动", Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {
            }
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    lastUiMode = -1;
                    updateRunStatusUi();
                }
            }, 300L);
            return;
        }
        if (MockRunService.running) return;

        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "请先返回首页授予定位权限", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            AppOpsManager aom = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            int mode = aom == null ? AppOpsManager.MODE_ERRORED
                    : (Build.VERSION.SDK_INT >= 29
                    ? aom.unsafeCheckOpNoThrow(MOCK_OP, Process.myUid(), getPackageName())
                    : aom.checkOpNoThrow(MOCK_OP, Process.myUid(), getPackageName()));
            if (mode != AppOpsManager.MODE_ALLOWED) {
                Toast.makeText(this, "请先在开发者选项授权模拟位置", Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Throwable ignored) {
        }

        double lat = parseSp("lat", 39.9042);
        double lng = parseSp("lng", 116.4074);
        double heading = parseSp("heading", 0.0);
        double straight = parseSp("straight", 84.39);
        double radius = parseSp("radius", 36.8);
        double speedMs = parseSp("speed_ms", 2.56);
        double distKm = Math.max(0.0, parseSp("dist_km", 2.0));
        if (speedMs < 0.55 || speedMs > 8.5) speedMs = 2.56;

        Intent i = new Intent(this, MockRunService.class);
        i.setAction(MockRunService.ACTION_START);
        i.putExtra(MockRunService.EXTRA_LAT, lat);
        i.putExtra(MockRunService.EXTRA_LNG, lng);
        i.putExtra(MockRunService.EXTRA_HEADING, heading);
        i.putExtra(MockRunService.EXTRA_STRAIGHT, straight);
        i.putExtra(MockRunService.EXTRA_RADIUS, radius);
        i.putExtra(MockRunService.EXTRA_SPEED, speedMs);
        i.putExtra(MockRunService.EXTRA_TARGET_DIST, distKm * 1000.0);
        i.putExtra(MockRunService.EXTRA_LAPS, 0);
        i.putExtra(MockRunService.EXTRA_START_D, -1.0d);
        i.putExtra(MockRunService.EXTRA_INTERVAL, 1200);
        i.putExtra(MockRunService.EXTRA_JITTER, true);
        i.putExtra(MockRunService.EXTRA_STANDBY, false);
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
            Toast.makeText(this, "已开始逆时针模拟跑动", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "启动失败：" + t.getMessage(), Toast.LENGTH_SHORT).show();
        }
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                lastUiMode = -1;
                updateRunStatusUi();
            }
        }, 400L);
    }

    private void add500mFromBrowser() {
        if (MockRunService.running) {
            Intent add = new Intent(this, MockRunService.class);
            add.setAction(MockRunService.ACTION_ADD_DIST);
            add.putExtra(MockRunService.EXTRA_DELTA_M, 500.0d);
            try {
                startService(add);
            } catch (Throwable ignored) {
            }
            double nextTarget = MockRunService.sTargetDist <= 0.5
                    ? (MockRunService.sDistance + 500.0)
                    : (MockRunService.sTargetDist + 500.0);
            Toast.makeText(this, "已加跑 500m · 新目标 " + MockRunService.fmtKm(nextTarget) + " km", Toast.LENGTH_SHORT).show();
        } else {
            double curKm = Math.max(0.0, parseSp("dist_km", 2.0));
            double nextKm = Math.round((curKm + 0.5) * 10.0) / 10.0;
            sp.edit().putString("dist_km", String.format(Locale.US, "%.1f", Double.valueOf(nextKm))).apply();
            Toast.makeText(this, "目标距离已 +500m · 当前 " + String.format(Locale.US, "%.1f km", Double.valueOf(nextKm)), Toast.LENGTH_SHORT).show();
        }
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                lastUiMode = -1;
                updateRunStatusUi();
            }
        }, 300L);
    }

    private void pauseMockFromBrowser() {
        Intent pause = new Intent(this, MockRunService.class);
        pause.setAction(MockRunService.ACTION_PAUSE);
        try {
            startService(pause);
        } catch (Throwable ignored) {
        }
        Toast.makeText(this, "已原地暂停 · 再次开启将从当前位置继续", Toast.LENGTH_SHORT).show();
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                lastUiMode = -1;
                updateRunStatusUi();
            }
        }, 300L);
    }

    private void stopMockFromBrowser(boolean resetProgress) {
        Intent stop = new Intent(this, MockRunService.class);
        stop.setAction(MockRunService.ACTION_STOP);
        stop.putExtra(MockRunService.EXTRA_RESET, resetProgress);
        try {
            startService(stop);
        } catch (Throwable ignored) {
        }
        Toast.makeText(this, resetProgress ? "已结束模拟跑动" : "已停止模拟跑动", Toast.LENGTH_SHORT).show();
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                lastUiMode = -1;
                updateRunStatusUi();
            }
        }, 300L);
    }

    private double parseSp(String k, double def) {
        String s = sp.getString(k, null);
        if (s == null || s.trim().length() == 0) return def;
        try {
            double v = Double.parseDouble(s.trim());
            return (Double.isNaN(v) || Double.isInfinite(v)) ? def : v;
        } catch (Throwable t) {
            return def;
        }
    }

    /** 网页按钮桥接：受应用设置「网页开始乐跑作为起跑触发」控制，且仅在可信 *.neu.edu.cn 乐跑页生效。 */
    private class WebRunBridge {
        @JavascriptInterface
        public void onWebStartRun() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!sp.getBoolean("web_trigger_start", true)) return;
                    if (web != null && isTrustedNeuHost(web.getUrl())) {
                        beginMovingNow();
                    }
                }
            });
        }

        @JavascriptInterface
        public void onWebPauseRun() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!sp.getBoolean("web_trigger_start", true)) return;
                    if (web != null && isTrustedNeuHost(web.getUrl()) && MockRunService.running && !MockRunService.sStandby) {
                        pauseMockFromBrowser();
                    }
                }
            });
        }

        @JavascriptInterface
        public void onWebStopRun() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!sp.getBoolean("web_trigger_start", true)) return;
                    if (web != null && isTrustedNeuHost(web.getUrl()) && MockRunService.running) {
                        pauseMockFromBrowser();
                        Toast.makeText(NeuBrowserActivity.this, "已锁定在结束位置 · 手动点停止模拟才释放定位", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }

        @JavascriptInterface
        public void onSaveLogin(final String user, final String pass) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (!sp.getBoolean(K_REMEMBER_LOGIN, true)) return;
                    if (web == null || !isNeuLoginUrl(web.getUrl())) return;
                    if (CredentialVault.save(NeuBrowserActivity.this, user, pass)) {
                        Toast.makeText(NeuBrowserActivity.this, "已在本机加密记住登录，下次自动填充", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        }
    }

    // ---------------- WebView 配置与自动钩子 ----------------

    @SuppressWarnings("deprecation")
    private void setupWebView(WebView w) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setGeolocationEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setSupportMultipleWindows(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setRenderPriority(WebSettings.RenderPriority.HIGH);

        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setSavePassword(false);
        s.setSaveFormData(true);
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                w.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_YES);
            } catch (Throwable ignored) {
            }
        }
        if (Build.VERSION.SDK_INT >= 21) {
            s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }

        try {
            String ua = s.getUserAgentString();
            if (ua != null) {
                s.setUserAgentString(ua.replace("; wv)", ")").replace("Version/4.0 ", ""));
            }
        } catch (Throwable ignored) {
        }

        try {
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            if (Build.VERSION.SDK_INT >= 21) {
                cm.setAcceptThirdPartyCookies(w, true);
            }
        } catch (Throwable ignored) {
        }

        w.addJavascriptInterface(new WebRunBridge(), "NeuBridge");

        w.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String u = request.getUrl() != null ? request.getUrl().toString() : "";
                return handleUrl(u);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                return handleUrl(url);
            }

            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                super.onPageStarted(view, url, favicon);
                lastInjectedUrl = "";
                rememberIfRunPage(url);
                injectRunFilterAndHooks(view, url);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                super.onPageCommitVisible(view, url);
                injectRunFilterAndHooks(view, url);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                updateBackBtnUi();
                rememberIfRunPage(url);
                injectRunFilterAndHooks(view, url);
                injectAutoLoginHelper(view, url);
                tryAutoNavigateToCampusRun(view, url);
                try {
                    if (Build.VERSION.SDK_INT >= 21) CookieManager.getInstance().flush();
                } catch (Throwable ignored) {
                }
            }

            @Override
            public void doUpdateVisitedHistory(WebView view, String url, boolean isReload) {
                super.doUpdateVisitedHistory(view, url, isReload);
                updateBackBtnUi();
                rememberIfRunPage(url);
                injectRunFilterAndHooks(view, url);
                tryAutoNavigateToCampusRun(view, url);
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, android.webkit.WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (Build.VERSION.SDK_INT >= 23 && request != null && request.isForMainFrame()) {
                    String failedUrl = request.getUrl() != null ? request.getUrl().toString() : "";
                    handleMainFrameLoadError(view, failedUrl);
                }
            }

            @SuppressWarnings("deprecation")
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                super.onReceivedError(view, errorCode, description, failingUrl);
                if (Build.VERSION.SDK_INT < 23) {
                    handleMainFrameLoadError(view, failingUrl);
                }
            }
        });

        w.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (progressBar == null) return;
                if (newProgress >= 100) {
                    progressBar.setVisibility(View.GONE);
                } else {
                    progressBar.setVisibility(View.VISIBLE);
                    progressBar.setProgress(newProgress);
                }
            }

            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, isTrustedNeuHost(origin), false);
            }

            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                if (Build.VERSION.SDK_INT < 21 || request == null) return;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Uri origin = request.getOrigin();
                        if (origin == null || !isTrustedNeuHost(origin.toString())) {
                            try {
                                request.deny();
                            } catch (Throwable ignored) {
                            }
                            return;
                        }
                        String[] res = request.getResources();
                        boolean needCam = false;
                        for (int i = 0; i < res.length; i++) {
                            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res[i])) {
                                needCam = true;
                            }
                        }
                        if (needCam && checkSelfPermission(Manifest.permission.CAMERA)
                                != PackageManager.PERMISSION_GRANTED) {
                            pendingWebPerm = request;
                            try {
                                requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
                            } catch (Throwable e) {
                                request.deny();
                            }
                        } else {
                            try {
                                request.grant(res);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                });
            }
        });
    }

    private void updateBackBtnUi() {
        if (btnBack != null && web != null) {
            btnBack.setTextColor(web.canGoBack() ? C_TEXT : C_BORDER);
        }
    }

    private void handleMainFrameLoadError(WebView view, String failedUrl) {
        if (view == null || didNetworkFallback || failedUrl == null) return;
        String lower = failedUrl.toLowerCase(Locale.US);
        // 若校园网直连不可达（例如切到校外流量/Wi-Fi），自动回退到校外 WebVPN
        if (!lower.contains("webvpn.neu.edu.cn") && (lower.contains("portal.neu.edu.cn") || lower.contains("tybzhtypt.neu.edu.cn"))) {
            didNetworkFallback = true;
            sp.edit().putBoolean(K_LAST_ROUTE_CAMPUS, false).apply();
            String savedVpn = getSavedRunUrl(false);
            Toast.makeText(this, "当前不在校园网 · 已自动切换校外 WebVPN", Toast.LENGTH_SHORT).show();
            view.loadUrl(savedVpn != null ? savedVpn : URL_WEBVPN);
            if (savedVpn == null) showNoSavedUrlNoticeDialog(false);
        }
    }

    private void tryAutoNavigateToCampusRun(WebView view, String url) {
        if (view == null || !isTrustedNeuHost(url)) return;
        String lower = url.toLowerCase(Locale.US);
        if (lower.contains("bdlp_h5_fitness_test") || lower.contains("tybzhtypt")) {
            // 已成功到达乐跑页：自动收起首次引导条并重置跳转计数
            autoJumpCount = 0;
            didNetworkFallback = false;
            if (hintBanner != null && hintBanner.getVisibility() == View.VISIBLE) {
                hintBanner.setVisibility(View.GONE);
            }
            return;
        }
        if (lower.contains("login") || lower.contains("pass.neu") || lower.contains("authserver")) return;

        // 1. 校园网环境下打开 WebVPN 会显示「校园网用户无需使用WebVPN」，自动切到校园网入口并记住校园网偏好
        if (lower.contains("webvpn.neu.edu.cn")) {
            final String savedCampus = getSavedRunUrl(true);
            final String campusTarget = (savedCampus != null) ? savedCampus : URL_DIRECT;
            String checkCampusJs = "(function(){"
                    + "var t=(document.body&&document.body.innerText)||'';"
                    + "if(t.indexOf('无需使用WebVPN')>=0||t.indexOf('仅用于我校师生在校外登录')>=0){"
                    + "  location.replace('" + campusTarget + "');"
                    + "  return 'CAMPUS_REDIRECT';"
                    + "}"
                    + "return 'OK';"
                    + "})();";
            if (Build.VERSION.SDK_INT >= 19) {
                view.evaluateJavascript(checkCampusJs, new android.webkit.ValueCallback<String>() {
                    @Override
                    public void onReceiveValue(String value) {
                        if (value != null && value.contains("CAMPUS_REDIRECT")) {
                            sp.edit().putBoolean(K_LAST_ROUTE_CAMPUS, true).apply();
                            Toast.makeText(NeuBrowserActivity.this,
                                    savedCampus != null ? "检测到校园网 · 正在直达校园乐跑" : "检测到校园网 · 已自动切换一号通门户",
                                    Toast.LENGTH_SHORT).show();
                            if (savedCampus == null && !isFinishing()) {
                                showNoSavedUrlNoticeDialog(true);
                            }
                        }
                    }
                });
            }
            // 登录后回到 WebVPN 门户页：若有已记住的 WebVPN 乐跑入口且未超过 2 次，自动直达
            String savedVpn = getSavedRunUrl(false);
            if (savedVpn != null && autoJumpCount < 2 && (lower.contains("webvpn.neu.edu.cn/m/portal")
                    || lower.contains("webvpn.neu.edu.cn/portal")
                    || lower.endsWith("webvpn.neu.edu.cn/")
                    || lower.endsWith("webvpn.neu.edu.cn"))) {
                long now = System.currentTimeMillis();
                if (now - lastAutoJumpMs > 4000L) {
                    lastAutoJumpMs = now;
                    autoJumpCount++;
                    Toast.makeText(this, "登录成功 · 正在直达校园乐跑", Toast.LENGTH_SHORT).show();
                    view.loadUrl(savedVpn);
                }
            }
            return;
        }

        // 2. 校园网一号通登录完成后回到 portal.neu.edu.cn：若有已记住的校园网乐跑入口，自动直达
        if (lower.contains("portal.neu.edu.cn") && autoJumpCount < 2) {
            String savedCampus = getSavedRunUrl(true);
            if (savedCampus != null) {
                long now = System.currentTimeMillis();
                if (now - lastAutoJumpMs > 4000L) {
                    lastAutoJumpMs = now;
                    autoJumpCount++;
                    Toast.makeText(this, "登录成功 · 正在直达校园乐跑", Toast.LENGTH_SHORT).show();
                    view.loadUrl(savedCampus);
                }
            }
        }
    }

    private String getSavedRunUrl(boolean isCampus) {
        String key = isCampus ? K_LAST_RUN_URL_CAMPUS : K_LAST_RUN_URL_WEBVPN;
        String u = sp.getString(key, null);
        if (u != null && isTrustedNeuHost(u) && (u.contains("bdlp_h5_fitness_test") || u.contains("tybzhtypt"))) {
            return u;
        }
        String legacy = sp.getString(K_LAST_RUN_URL, null);
        if (legacy != null && isTrustedNeuHost(legacy) && (legacy.contains("bdlp_h5_fitness_test") || legacy.contains("tybzhtypt"))) {
            boolean legIsVpn = legacy.toLowerCase(Locale.US).contains("webvpn.neu.edu.cn");
            if (isCampus != legIsVpn) return legacy;
        }
        return null;
    }

    private static boolean isTrustedNeuHost(String url) {
        if (url == null || url.length() == 0) return false;
        try {
            Uri u = Uri.parse(url);
            String scheme = u.getScheme();
            String host = u.getHost();
            if (scheme == null || host == null) return false;
            if (!"https".equalsIgnoreCase(scheme)) return false;
            String h = host.toLowerCase(Locale.US);
            return "neu.edu.cn".equals(h) || h.endsWith(".neu.edu.cn");
        } catch (Throwable e) {
            return false;
        }
    }

    private boolean handleUrl(String url) {
        if (url == null || url.length() == 0) return true;
        return !url.toLowerCase(Locale.US).startsWith("https://");
    }

    private void rememberIfRunPage(String url) {
        if (!isTrustedNeuHost(url)) return;
        if (url.contains("bdlp_h5_fitness_test") || url.contains("tybzhtypt.neu.edu.cn")) {
            boolean isVpn = url.toLowerCase(Locale.US).contains("webvpn.neu.edu.cn");
            // 优先保存干净的入口地址，避免把跑步结算页/子路由覆盖为下次启动页
            String key = isVpn ? K_LAST_RUN_URL_WEBVPN : K_LAST_RUN_URL_CAMPUS;
            String existing = sp.getString(key, null);
            boolean isDeepSubRoute = url.contains("#/") && !url.endsWith("#/") && !url.contains("#/home") && !url.contains("#/index");
            SharedPreferences.Editor ed = sp.edit().putBoolean(K_LAST_ROUTE_CAMPUS, !isVpn);
            if (existing == null || !isDeepSubRoute) {
                ed.putString(K_LAST_RUN_URL, url).putString(key, url);
            }
            ed.apply();
        }
    }

    private static boolean isNeuLoginUrl(String url) {
        if (!isTrustedNeuHost(url)) return false;
        String lower = url.toLowerCase(Locale.US);
        return lower.contains("pass.neu.edu.cn")
                || lower.contains("authserver")
                || lower.contains("/login")
                || lower.contains("webvpn.neu.edu.cn/users/sign_in");
    }

    private static String jsEscape(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("'", "\\'")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "");
    }

    /**
     * 在可信的东大统一身份认证/WebVPN 登录页：
     * 1. 监听用户提交登录表单，将账号密码加密存入本机 Keystore；
     * 2. 若本机已有已保存凭据且未在冷却期内，自动填充并（无验证码时）提交登录。
     */
    private void injectAutoLoginHelper(WebView view, String url) {
        if (view == null || !isNeuLoginUrl(url)) return;
        if (!sp.getBoolean(K_REMEMBER_LOGIN, true)) return;

        String[] creds = CredentialVault.load(this);
        boolean canAutoFill = false;
        String uEsc = "", pEsc = "";
        if (creds != null) {
            uEsc = jsEscape(creds[0]);
            pEsc = jsEscape(creds[1]);
            long now = SystemClock.elapsedRealtime();
            if (now - lastAutoLoginMs > 15000L) {
                canAutoFill = true;
                lastAutoLoginMs = now;
            }
        }

        String js = "(function(){"
                + "var findInputs=function(){"
                + "  var p=document.querySelector('#pd,input[name=\"password\"],input[type=\"password\"]');"
                + "  var u=document.querySelector('#un,input[name=\"username\"],input[name=\"user\"],input[type=\"text\"]');"
                + "  return [u,p];"
                + "};"
                + "var saveNow=function(){"
                + "  var ip=findInputs(); var u=ip[0], p=ip[1];"
                + "  if(u&&p&&u.value&&p.value){try{NeuBridge.onSaveLogin(u.value,p.value);}catch(e){}}"
                + "};"
                + "if(!window.__CR_LOGIN_HOOK__){window.__CR_LOGIN_HOOK__=1;"
                + "  document.addEventListener('submit',saveNow,true);"
                + "  document.addEventListener('click',function(e){"
                + "    var el=e.target; for(var i=0;i<4&&el;i++,el=el.parentElement){"
                + "      var id=(el.id||'').toLowerCase(), tx=(el.innerText||el.value||'').trim();"
                + "      if(id==='index_login_btn'||el.type==='submit'||tx==='登录'||tx==='登 录'||tx==='Sign in'){saveNow();break;}"
                + "    }"
                + "  },true);"
                + "}"
                + (canAutoFill ? (
                "var setVal=function(el,v){"
                + "  if(!el)return;"
                + "  var d=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value');"
                + "  if(d&&d.set)d.set.call(el,v); else el.value=v;"
                + "  el.dispatchEvent(new Event('input',{bubbles:true}));"
                + "  el.dispatchEvent(new Event('change',{bubbles:true}));"
                + "};"
                + "setTimeout(function(){"
                + "  var ip=findInputs(); var u=ip[0], p=ip[1];"
                + "  if(!u||!p) return;"
                + "  setVal(u,'" + uEsc + "'); setVal(p,'" + pEsc + "');"
                + "  var cap=document.querySelector('input[name*=\"code\" i],input[id*=\"code\" i],input[placeholder*=\"验证\"],#captcha,.captcha');"
                + "  var capVis=false; if(cap&&cap.getBoundingClientRect){var r=cap.getBoundingClientRect(); if(r.width>10&&r.height>10) capVis=true;}"
                + "  if(capVis) return;"
                + "  var btn=document.querySelector('#index_login_btn,button[type=\"submit\"],input[type=\"submit\"],.login-btn,.btn-login');"
                + "  if(btn){try{btn.click();}catch(e){}}"
                + "},450);") : "")
                + "})();";
        try {
            if (Build.VERSION.SDK_INT >= 19) view.evaluateJavascript(js, null);
        } catch (Throwable ignored) {
        }
    }

    private String targetZoneKeyword() {
        double lat = parseSp("lat", 41.651258);
        double lng = parseSp("lng", 123.413925);
        double dHn = (lat - 41.651258) * (lat - 41.651258) + (lng - 123.413925) * (lng - 123.413925);
        double d55 = (lat - 41.762906) * (lat - 41.762906) + (lng - 123.407957) * (lng - 123.407957);
        double d54 = (lat - 41.765288) * (lat - 41.765288) + (lng - 123.417234) * (lng - 123.417234);
        double best = Math.min(dHn, Math.min(d55, d54));
        if (best > 0.001) return "";
        if (best == dHn) return "浑南";
        if (best == d55) return "五五";
        return "五四";
    }

    private void injectRunFilterAndHooks(WebView view, String url) {
        if (view == null || !isTrustedNeuHost(url)) return;
        if (url.contains("bdlp_h5_fitness_test") || url.contains("tybzhtypt")) {
            long nowMs = SystemClock.elapsedRealtime();
            if (url.equals(lastInjectedUrl) && nowMs - lastInjectedAt < 1500L) return;
            lastInjectedUrl = url;
            lastInjectedAt = nowMs;

            String ex = sp.getString(K_RF_EXCLUDE, "0");
            if (ex == null || ex.trim().length() == 0) ex = "0";
            String safeEx = ex.replaceAll("[^0-9,]", "");
            if (safeEx.length() == 0) safeEx = "0";
            String offVal = sp.getBoolean(K_RF_OFF, false) ? "1" : "0";

            // 1. 网页按钮监听（开始/暂停/继续/结束）
            // 2. 地图单指拖动解锁 + 拖动期间防自动回中 + 关闭重型惯性动画提升帧率
            // 3. 精简版点位过滤引擎（去除旧 UI 与高频全树扫描，仅 ~1.5KB）
            String coreJs = "(function(){"
                    + "try{localStorage.setItem('runfilter.exclude','" + safeEx + "');"
                    + "localStorage.setItem('runfilter.off','" + offVal + "');}catch(e){}"
                    + "window.__CR_EX__='" + safeEx + "'==='0'?[]:'" + safeEx + "'.split(',');"
                    + "window.__CR_OFF__='" + offVal + "'==='1';"
                    + "if(!window.__CR_CORE__){window.__CR_CORE__=1;"
                    + "  document.addEventListener('click',function(e){"
                    + "    var bodyTxt=(document.body&&document.body.innerText)||'';"
                    + "    var isPage2=(bodyTxt.indexOf('平均配速')>=0&&(bodyTxt.indexOf('公里数')>=0||bodyTxt.indexOf('用时')>=0))||bodyTxt.indexOf('定向打卡')>=0||!!document.querySelector('.amap-container,.amap-maps');"
                    + "    if(!isPage2) return;"
                    + "    var el=e.target;"
                    + "    for(var i=0;i<5&&el;i++){"
                    + "      var t=(el.innerText||'').trim();"
                    + "      if(t==='开始乐跑'||t==='开始跑步'||t==='开始自由跑'||t==='继续'||t==='继续跑步'||t==='继续乐跑'){try{NeuBridge.onWebStartRun();}catch(err){}return;}"
                    + "      if(t==='暂停'||t==='暂停跑步'||t==='暂停乐跑'){try{NeuBridge.onWebPauseRun();}catch(err){}return;}"
                    + "      if(t==='结束跑步'||t==='结束乐跑'){try{NeuBridge.onWebStopRun();}catch(err){}return;}"
                    + "      el=el.parentElement;"
                    + "    }"
                    + "  },true);"
                    + "  try{"
                    + "    var st=document.createElement('style');"
                    + "    st.textContent='.amap-container,.amap-maps,.amap-layer,.BMap_mask,.mapboxgl-canvas,canvas{touch-action:none!important;-webkit-user-select:none!important;}';"
                    + "    (document.head||document.documentElement).appendChild(st);"
                    + "  }catch(e){}"
                    + "  window.__crMapUserUntil=0;"
                    + "  var markTouch=function(ev){"
                    + "    var el=ev.target;"
                    + "    for(var k=0;k<4&&el;k++,el=el.parentElement){"
                    + "      var cn=String(el.className||'');"
                    + "      if(el.tagName==='CANVAS'||cn.indexOf('amap')>=0||cn.indexOf('map')>=0||cn.indexOf('BMap')>=0){"
                    + "        window.__crMapUserUntil=Date.now()+5000; break;"
                    + "      }"
                    + "    }"
                    + "  };"
                    + "  document.addEventListener('touchstart',markTouch,{passive:true,capture:true});"
                    + "  document.addEventListener('touchmove',markTouch,{passive:true,capture:true});"
                    + "  document.addEventListener('touchend',markTouch,{passive:true,capture:true});"
                    + "  function patchMaps(){"
                    + "    try{"
                    + "      if(window.AMap&&AMap.Map&&AMap.Map.prototype&&!AMap.Map.prototype.__crPatched){"
                    + "        AMap.Map.prototype.__crPatched=1;"
                    + "        var oSC=AMap.Map.prototype.setCenter, oPT=AMap.Map.prototype.panTo;"
                    + "        if(oSC){AMap.Map.prototype.setCenter=function(){if(Date.now()<window.__crMapUserUntil)return this;return oSC.apply(this,arguments);};}"
                    + "        if(oPT){AMap.Map.prototype.panTo=function(){if(Date.now()<window.__crMapUserUntil)return this;return oPT.apply(this,arguments);};}"
                    + "      }"
                    + "      var els=document.querySelectorAll('.amap-container');"
                    + "      for(var i=0;i<els.length;i++){"
                    + "        var m=els[i].__amap__||els[i].amap;"
                    + "        if(m&&m.setStatus){m.setStatus({dragEnable:true,touchZoom:true,jogEnable:false,animateEnable:false});}"
                    + "      }"
                    + "    }catch(e){}"
                    + "  }"
                    + "  setTimeout(patchMaps,800); setTimeout(patchMaps,2500); setTimeout(patchMaps,5000);"
                    + "  window.__CR_SYNC_ZONE__=function(kw){"
                    + "    if(!kw||window.__CR_ZONE_DONE__===kw||window.__CR_ZONE_BUSY__) return;"
                    + "    window.__CR_ZONE_BUSY__=1;"
                    + "    function isVis(el){if(!el||!el.getBoundingClientRect)return false;var r=el.getBoundingClientRect();return r.width>=8&&r.height>=8;}"
                    + "    function tap(el){if(!el)return;try{el.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));}catch(e){}try{el.click();}catch(e){}}"
                    + "    var tries=0;"
                    + "    function run(){"
                    + "      if(window.__CR_ZONE_DONE__===kw){window.__CR_ZONE_BUSY__=0;return;}"
                    + "      tries++;"
                    + "      var bt=(document.body&&document.body.innerText)||'';"
                    + "      if(bt.indexOf('平均配速')>=0&&(bt.indexOf('公里数')>=0||bt.indexOf('累计里程')>=0)){window.__CR_ZONE_BUSY__=0;return;}"
                    + "      var lbl=null, lLen=999, els=document.querySelectorAll('div,li,a,section,p,span');"
                    + "      for(var i=0;i<els.length;i++){"
                    + "        var el=els[i]; if(!isVis(el)) continue;"
                    + "        var tx=(el.innerText||'').replace(/\\s+/g,'');"
                    + "        if(tx.indexOf('当前跑区')>=0&&tx.length<lLen){lbl=el;lLen=tx.length;}"
                    + "      }"
                    + "      if(!lbl){if(tries<20){setTimeout(run,600);}else{window.__CR_ZONE_BUSY__=0;}return;}"
                    + "      var row=lbl;"
                    + "      for(var up=0;up<4&&row.parentElement;up++){"
                    + "        var ct0=(row.innerText||'').replace(/\\s+/g,'');"
                    + "        if(ct0.length>6&&ct0.length<48) break;"
                    + "        var pt0=(row.parentElement.innerText||'').replace(/\\s+/g,'');"
                    + "        if(pt0.length>=48) break;"
                    + "        row=row.parentElement;"
                    + "      }"
                    + "      var rtx=(row.innerText||'').replace(/\\s+/g,'');"
                    + "      if(rtx.indexOf(kw)>=0){window.__CR_ZONE_DONE__=kw;window.__CR_ZONE_BUSY__=0;return;}"
                    + "      window.__CR_ZONE_DONE__=kw;"
                    + "      tap(row); if(row!==lbl) tap(lbl);"
                    + "      var pTries=0;"
                    + "      function pick(){"
                    + "        pTries++;"
                    + "        var best=null, bestLen=999, list=document.querySelectorAll('div,li,span,button,p,label,a');"
                    + "        for(var j=0;j<list.length;j++){"
                    + "          var c=list[j]; if(!isVis(c)) continue;"
                    + "          if(row.contains&&row.contains(c)) continue;"
                    + "          var ct=(c.innerText||'').replace(/\\s+/g,'');"
                    + "          if(!ct||ct.length>26||ct.indexOf('当前跑区')>=0) continue;"
                    + "          if(ct.indexOf(kw)>=0&&ct.length<=bestLen){best=c;bestLen=ct.length;}"
                    + "        }"
                    + "        if(best){"
                    + "          tap(best); if(best.parentElement) tap(best.parentElement);"
                    + "          var doOk=function(){"
                    + "            var bs=document.querySelectorAll('button,div,span,a');"
                    + "            for(var k=0;k<bs.length;k++){"
                    + "              var b=bs[k]; if(!isVis(b)) continue;"
                    + "              var bt2=(b.innerText||'').replace(/\\s+/g,'');"
                    + "              if(bt2==='确定'||bt2==='确认'||bt2==='完成'||bt2==='保存'){tap(b);return true;}"
                    + "            }"
                    + "            return false;"
                    + "          };"
                    + "          setTimeout(function(){if(!doOk())setTimeout(doOk,350);window.__CR_ZONE_BUSY__=0;},250);"
                    + "          return;"
                    + "        }"
                    + "        if(pTries<16){setTimeout(pick,280);}else{window.__CR_ZONE_BUSY__=0;}"
                    + "      }"
                    + "      setTimeout(pick,320);"
                    + "    }"
                    + "    setTimeout(run,500);"
                    + "  };"
                    + "  function deepF(o,d,b){"
                    + "    if(!o||typeof o!=='object'||d>7||b[0]++>900)return o;"
                    + "    if(Array.isArray(o)){"
                    + "      for(var i=o.length-1;i>=0;i--){"
                    + "        var it=o[i];"
                    + "        if(it&&typeof it==='object'&&it.vena_point_id!=null&&window.__CR_EX__.indexOf(String(Number(it.vena_point_id)))>=0){o.splice(i,1);continue;}"
                    + "        deepF(it,d+1,b);"
                    + "      }"
                    + "      return o;"
                    + "    }"
                    + "    for(var k in o){"
                    + "      if(k==='__ob__')continue;"
                    + "      var v; try{v=o[k];}catch(e){continue;}"
                    + "      if(v&&typeof v==='object')deepF(v,d+1,b);"
                    + "      else if(typeof v==='string'&&v.length>40&&v.indexOf('vena_point_id')>=0){try{var sub=origJP(v);deepF(sub,d+1,b);o[k]=JSON.stringify(sub);}catch(e){}}"
                    + "    }"
                    + "    return o;"
                    + "  }"
                    + "  var origJP=JSON.parse;"
                    + "  JSON.parse=function(t,r){"
                    + "    var res=origJP.apply(this,arguments);"
                    + "    if(!r&&!window.__CR_OFF__&&window.__CR_EX__.length&&typeof t==='string'&&t.indexOf('vena_point_id')>=0){"
                    + "      try{deepF(res,0,[0]);}catch(e){}"
                    + "    }"
                    + "    return res;"
                    + "  };"
                    + "  try{"
                    + "    if(!window.__CR_OFF__&&window.__CR_EX__.length){"
                    + "      for(var li=0;li<localStorage.length;li++){"
                    + "        var lk=localStorage.key(li), lv=localStorage.getItem(lk);"
                    + "        if(lk&&lk.indexOf('runfilter')!==0&&lv&&lv.indexOf('vena_point_id')>=0){"
                    + "          try{var lo=origJP(lv);deepF(lo,0,[0]);localStorage.setItem(lk,JSON.stringify(lo));}catch(e){}"
                    + "        }"
                    + "      }"
                    + "    }"
                    + "  }catch(e){}"
                    + "}"
                    + "if(window.__CR_SYNC_ZONE__) window.__CR_SYNC_ZONE__('" + targetZoneKeyword() + "');"
                    + "})();";
            try {
                view.evaluateJavascript(coreJs, null);
            } catch (Throwable e) {
                Log.w(TAG, "inject failed: " + e.getMessage());
            }
        }
    }

    private void showNetworkChoiceDialog() {
        if (web == null || isFinishing()) return;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(0xFFFFFFFF, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(18));

        TextView title = new TextView(this);
        title.setText("选择当前网络环境");
        title.setTextSize(17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(C_TEXT);
        box.addView(title);

        TextView msg = new TextView(this);
        msg.setText("请选择你当前是否连接校园网，应用将直接打开对应入口。首次进入门户登录后，点击一号通内校园乐跑即可。");
        msg.setTextSize(13.5f);
        msg.setTextColor(C_SUB);
        msg.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(10);
        mLp.bottomMargin = dp(16);
        box.addView(msg, mLp);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setView(box)
                .setCancelable(false)
                .create();
        activeNoticeDlg = dlg;

        Button btnOff = new Button(this);
        btnOff.setText("校外网 · WebVPN · 推荐");
        btnOff.setAllCaps(false);
        btnOff.setTextSize(14f);
        btnOff.setTypeface(Typeface.DEFAULT_BOLD);
        btnOff.setTextColor(0xFFFFFFFF);
        btnOff.setBackground(round(C_MAIN, 13f));
        if (Build.VERSION.SDK_INT >= 21) btnOff.setStateListAnimator(null);
        btnOff.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                String savedVpn = getSavedRunUrl(false);
                if (savedVpn != null) {
                    Toast.makeText(NeuBrowserActivity.this, "正在自动进入校园乐跑", Toast.LENGTH_SHORT).show();
                    if (web != null) web.loadUrl(savedVpn);
                } else {
                    if (web != null) web.loadUrl(URL_WEBVPN);
                    showNoSavedUrlNoticeDialog(false);
                }
            }
        });
        box.addView(btnOff, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));

        Button btnCampus = new Button(this);
        btnCampus.setText("校园网 · 一号通");
        btnCampus.setAllCaps(false);
        btnCampus.setTextSize(14f);
        btnCampus.setTypeface(Typeface.DEFAULT_BOLD);
        btnCampus.setTextColor(C_TEXT);
        btnCampus.setBackground(roundStroke(C_INPUT, 13f, C_BORDER));
        if (Build.VERSION.SDK_INT >= 21) btnCampus.setStateListAnimator(null);
        btnCampus.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                String savedCampus = getSavedRunUrl(true);
                if (savedCampus != null) {
                    Toast.makeText(NeuBrowserActivity.this, "正在自动进入校园乐跑", Toast.LENGTH_SHORT).show();
                    if (web != null) web.loadUrl(savedCampus);
                } else {
                    if (web != null) web.loadUrl(URL_DIRECT);
                    showNoSavedUrlNoticeDialog(true);
                }
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44));
        cLp.topMargin = dp(10);
        box.addView(btnCampus, cLp);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private AlertDialog activeNoticeDlg = null;

    private void showNoSavedUrlNoticeDialog(boolean isCampus) {
        if (hintBanner == null || tvHintBanner == null) return;
        tvHintBanner.setText(isCampus
                ? "首次校园网进入：登录一号通后在顶部搜索「校园乐跑」打开，之后会自动记住网址。"
                : "首次校外进入：登录 WebVPN → 进入「一号通门户」→ 顶部搜索「校园乐跑」打开，之后会自动记住网址。");
        hintBanner.setVisibility(View.VISIBLE);
    }

    private void showRouteDialog() {
        String[] items = new String[]{
                "直达上次乐跑页",
                "校外 WebVPN 入口",
                "校园网一号通入口",
                "用系统浏览器打开当前页",
                "重置已记住的乐跑网址",
                "清除网页登录态"
        };
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(18), dp(18), dp(18), dp(14));

        TextView title = new TextView(this);
        title.setText("东大乐跑入口");
        title.setTextSize(16.5f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(C_TEXT);
        title.setPadding(dp(2), 0, 0, dp(10));
        box.addView(title);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).create();
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView row = new TextView(this);
            row.setText(items[i]);
            row.setTextSize(14.5f);
            row.setTextColor(i == 5 ? C_ERR : (i == 0 ? C_MAIN_DEEP : C_TEXT));
            row.setBackground(round(i == 0 ? C_MAIN_BG : C_INPUT, 12f));
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = dp(8);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    if (web == null) return;
                    if (idx == 0) {
                        boolean preferCampus = sp.getBoolean(K_LAST_ROUTE_CAMPUS, false);
                        String u = getSavedRunUrl(preferCampus);
                        if (u == null) u = getSavedRunUrl(!preferCampus);
                        if (u != null) web.loadUrl(u);
                        else Toast.makeText(NeuBrowserActivity.this, "尚未记住乐跑网址，请先从门户进入一次", Toast.LENGTH_SHORT).show();
                    } else if (idx == 1) {
                        sp.edit().putBoolean(K_LAST_ROUTE_CAMPUS, false).apply();
                        didNetworkFallback = false;
                        web.loadUrl(URL_WEBVPN);
                    } else if (idx == 2) {
                        sp.edit().putBoolean(K_LAST_ROUTE_CAMPUS, true).apply();
                        didNetworkFallback = false;
                        web.loadUrl(URL_DIRECT);
                    } else if (idx == 3) {
                        String cur = web.getUrl();
                        if (cur == null || cur.length() == 0) cur = URL_WEBVPN;
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(cur)));
                        } catch (Throwable t) {
                            Toast.makeText(NeuBrowserActivity.this, "未找到可用的系统浏览器", Toast.LENGTH_SHORT).show();
                        }
                    } else if (idx == 4) {
                        sp.edit()
                                .remove(K_LAST_RUN_URL)
                                .remove(K_LAST_RUN_URL_WEBVPN)
                                .remove(K_LAST_RUN_URL_CAMPUS)
                                .apply();
                        web.loadUrl(URL_WEBVPN);
                    } else if (idx == 5) {
                        try {
                            CookieManager.getInstance().removeAllCookies(null);
                            CookieManager.getInstance().flush();
                        } catch (Throwable ignored) {
                        }
                        Toast.makeText(NeuBrowserActivity.this, "已清除网页登录态", Toast.LENGTH_SHORT).show();
                        web.loadUrl(URL_WEBVPN);
                    }
                }
            });
            box.addView(row, lp);
        }
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private void toggleCheckInFromBrowser() {
        if (!MockRunService.running) {
            Toast.makeText(this, "请先开始乐跑后再使用扫脸打卡", Toast.LENGTH_SHORT).show();
            return;
        }
        if (MockRunService.sCheckIn) {
            Intent i = new Intent(this, MockRunService.class);
            i.setAction(MockRunService.ACTION_CHECKIN_END);
            try { startService(i); } catch (Throwable ignored) {}
            Toast.makeText(this, "已结束打卡 · 从真实位置继续跑动", Toast.LENGTH_SHORT).show();
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    lastUiMode = -1;
                    updateRunStatusUi();
                }
            }, 200L);
        } else {
            showCheckInConfirmDialog();
        }
    }

    private void showCheckInConfirmDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(0xFFFFFFFF, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        TextView title = new TextView(this);
        title.setText("扫脸打卡提示");
        title.setTextSize(17f);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(C_TEXT);
        box.addView(title);

        TextView msg = new TextView(this);
        msg.setText("请确保自己在操场内，开启后将临时切换为真实定位用于扫脸打卡，打卡完成后请点击结束打卡继续跑动。");
        msg.setTextSize(13.5f);
        msg.setTextColor(C_SUB);
        msg.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mLp.topMargin = dp(10);
        mLp.bottomMargin = dp(16);
        box.addView(msg, mLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(true).create();

        Button btnCancel = new Button(this);
        btnCancel.setText("取消");
        btnCancel.setAllCaps(false);
        btnCancel.setTextSize(14f);
        btnCancel.setTextColor(C_TEXT);
        btnCancel.setBackground(round(C_INPUT, 12f));
        if (Build.VERSION.SDK_INT >= 21) btnCancel.setStateListAnimator(null);
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        cLp.rightMargin = dp(10);
        row.addView(btnCancel, cLp);

        Button btnOk = new Button(this);
        btnOk.setText("开启");
        btnOk.setAllCaps(false);
        btnOk.setTextSize(14f);
        btnOk.setTypeface(Typeface.DEFAULT_BOLD);
        btnOk.setTextColor(0xFFFFFFFF);
        btnOk.setBackground(round(C_MAIN, 12f));
        if (Build.VERSION.SDK_INT >= 21) btnOk.setStateListAnimator(null);
        btnOk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                Intent i = new Intent(NeuBrowserActivity.this, MockRunService.class);
                i.setAction(MockRunService.ACTION_CHECKIN_START);
                try { startService(i); } catch (Throwable ignored) {}
                Toast.makeText(NeuBrowserActivity.this, "已切换真实定位 · 扫脸后请点结束打卡", Toast.LENGTH_SHORT).show();
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        lastUiMode = -1;
                        updateRunStatusUi();
                    }
                }, 200L);
            }
        });
        row.addView(btnOk, new LinearLayout.LayoutParams(0, dp(42), 1f));
        box.addView(row);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private void updateRunStatusUi() {
        int mode = !MockRunService.running ? 0
                : (MockRunService.sCheckIn ? 3
                : (MockRunService.sGoalReached ? 4
                : (MockRunService.sStandby ? 1 : 2)));
        String dNow = (mode == 2 || mode == 4) ? MockRunService.fmtKm(MockRunService.sDistance) : "";
        boolean modeChanged = (mode != lastUiMode);
        boolean distChanged = !dNow.equals(lastDistText);
        if (!modeChanged && !distChanged && !floatOpen) return;

        lastUiMode = mode;
        lastDistText = dNow;

        if (tvRunPill != null) {
            if (mode == 2) {
                tvRunPill.setText("● " + dNow + "km");
                if (modeChanged) {
                    tvRunPill.setTextColor(0xFFFFFFFF);
                    tvRunPill.setBackground(pill(C_MAIN));
                }
            } else if (mode == 3 && modeChanged) {
                tvRunPill.setText("● 打卡中");
                tvRunPill.setTextColor(0xFFFFFFFF);
                tvRunPill.setBackground(pill(C_ERR));
            } else if (mode == 4 && modeChanged) {
                tvRunPill.setText("● 已达标");
                tvRunPill.setTextColor(0xFFFFFFFF);
                tvRunPill.setBackground(pill(C_MAIN));
            } else if (mode == 1 && modeChanged) {
                tvRunPill.setText("● 待命");
                tvRunPill.setTextColor(C_WARN);
                tvRunPill.setBackground(pill(C_WARN_BG));
            } else if (mode == 0 && modeChanged) {
                tvRunPill.setText("控制");
                tvRunPill.setTextColor(C_TEXT);
                tvRunPill.setBackground(pill(C_INPUT));
            }
        }
        if (floatOpen && tvFloatStat != null) {
            if (mode == 3) {
                tvFloatStat.setText("真实定位打卡中 · 扫完点结束");
                tvFloatStat.setTextColor(C_ERR);
            } else if (mode == 4) {
                tvFloatStat.setText("已达标 " + dNow + " km · 锁定终点");
                tvFloatStat.setTextColor(C_GREEN);
            } else if (mode == 2) {
                String dPart = MockRunService.sTargetDist > 0.5
                        ? (dNow + "/" + MockRunService.fmtKm(MockRunService.sTargetDist) + " km")
                        : (dNow + " km");
                tvFloatStat.setText(dPart + " · " + MockRunService.pace(MockRunService.sSpeed) + "/km");
                tvFloatStat.setTextColor(C_MAIN_DEEP);
            } else if (mode == 1) {
                tvFloatStat.setText(MockRunService.sDistance > 0.5
                        ? ("已暂停 · " + MockRunService.fmtKm(MockRunService.sDistance) + " km")
                        : "待命 · 点网页开始乐跑");
                tvFloatStat.setTextColor(C_WARN);
            } else {
                tvFloatStat.setText(MockRunService.sSavedDist > 0.5
                        ? ("已停 · " + MockRunService.fmtKm(MockRunService.sSavedDist) + " km")
                        : "未启动模拟");
                tvFloatStat.setTextColor(C_TEXT);
            }
        }
        if (modeChanged && btnFloatCheckIn != null) {
            if (mode == 3) {
                btnFloatCheckIn.setText("结束打卡");
                btnFloatCheckIn.setTextColor(0xFFFFFFFF);
                btnFloatCheckIn.setBackground(round(C_ERR, 10f));
            } else {
                btnFloatCheckIn.setText("扫脸打卡");
                btnFloatCheckIn.setTextColor(C_GREEN);
                btnFloatCheckIn.setBackground(round(C_GREEN_BG, 10f));
            }
        }
        if (modeChanged && btnFloatToggle != null) {
            if (mode == 2) {
                btnFloatToggle.setText("暂停模拟");
                btnFloatToggle.setTextColor(0xFFFFFFFF);
                btnFloatToggle.setBackground(round(C_ERR, 10f));
            } else if ((mode == 1 && MockRunService.sDistance > 0.5) || (mode == 0 && MockRunService.sSavedDist > 0.5)) {
                btnFloatToggle.setText("继续跑动");
                btnFloatToggle.setTextColor(0xFFFFFFFF);
                btnFloatToggle.setBackground(round(C_GREEN, 10f));
            } else {
                btnFloatToggle.setText("立即开跑");
                btnFloatToggle.setTextColor(0xFFFFFFFF);
                btnFloatToggle.setBackground(round(C_MAIN, 10f));
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req == REQ_CAM && pendingWebPerm != null) {
            PermissionRequest pr = pendingWebPerm;
            pendingWebPerm = null;
            boolean ok = res != null && res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
            try {
                if (ok) pr.grant(pr.getResources());
                else pr.deny();
            } catch (Throwable ignored) {
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) {
            try {
                web.resumeTimers();
            } catch (Throwable ignored) {
            }
        }
        polling = true;
        ui.removeCallbacks(pollRun);
        ui.post(pollRun);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (web != null) {
            try {
                web.resumeTimers();
            } catch (Throwable ignored) {
            }
        }
        polling = false;
        ui.removeCallbacks(pollRun);
        try {
            if (Build.VERSION.SDK_INT >= 21) CookieManager.getInstance().flush();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        polling = false;
        ui.removeCallbacks(pollRun);
        releaseWakeLock();
        if (web != null) {
            try {
                web.removeJavascriptInterface("NeuBridge");
                web.loadUrl("about:blank");
                web.destroy();
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    private String loadAssetText(String name) {
        try {
            InputStream is = getAssets().open(name);
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder(26000);
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
            }
            br.close();
            return sb.toString();
        } catch (Throwable e) {
            Log.e(TAG, "loadAssetText failed: " + name, e);
            return "";
        }
    }

    private TextView barBtn(String label, int color, float spSize) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextColor(color);
        t.setTextSize(spSize);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        return t;
    }

    private Button floatBtn(String label, boolean primary) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(primary ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setTextColor(primary ? 0xFFFFFFFF : C_TEXT);
        b.setBackground(primary ? round(C_MAIN, 10f) : roundStroke(C_INPUT, 9f, C_BORDER));
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        return b;
    }

    private GradientDrawable round(int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable roundStroke(int fill, float radiusDp, int stroke) {
        GradientDrawable g = round(fill, radiusDp);
        g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    private GradientDrawable pill(int color) {
        return round(color, 99f);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}
