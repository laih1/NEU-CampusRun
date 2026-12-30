package com.yg.campusrun;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 主界面 v2.0：
 * - 操场位置：只保留自动匹配与已保存操场列表任选开跑，支持命名、改名、删除
 * - 点位过滤：首页按 浑南 / 五四 / 五五 分类勾选，自动同步网页
 * - 跑步设置：仅保留配速与目标距离，实时给出预估用时与预计完成时刻，支持开关自动跳转网页版
 * - 逆时针跑动，后台运行完成后发高优先级通知提醒；开启自动跳转时在网页点击开始乐跑才正式起跑
 */
public class MainActivity extends Activity {

    // 暖灰极简 + 塑胶跑道陶红 Design System (Track Clay)
    private static final int C_BG = 0xFFF6F5F1;
    private static final int C_SURFACE = 0xFFFFFFFF;
    private static final int C_DIALOG = 0xFFFFFFFF;
    private static final int C_DOCK = 0xFFFFFFFF;
    private static final int C_DIV = 0xFFE8E4DC;
    private static final int C_BORDER = 0xFFDDD8CE;
    private static final int C_INPUT = 0xFFEFECE6;
    private static final int C_CHIP = 0xFFEFECE6;
    private static final int C_MAIN = 0xFFC84B31;
    private static final int C_MAIN_BG = 0xFFFBF0EC;
    private static final int C_MAIN_BORDER = 0xFFE6B3A6;
    private static final int C_MAIN_DEEP = 0xFF9F3520;
    private static final int C_GREEN = 0xFF2A6F4E;
    private static final int C_GREEN_BG = 0xFFECF5F0;
    private static final int C_WARN = 0xFF9A5B13;
    private static final int C_WARN_BG = 0xFFFDF4E7;
    private static final int C_ERR = 0xFFC93B3B;
    private static final int C_ERR_BG = 0xFFFCEFEF;
    private static final int C_ERR_BORDER = 0xFFE8A8A8;
    private static final int C_TEXT = 0xFF18181B;
    private static final int C_SUB = 0xFF66625B;

    private static final int MP = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WC = ViewGroup.LayoutParams.WRAP_CONTENT;

    private static final int REQ_PERM = 0x1001;
    private static final int REQ_MAP = 0x2A01;
    private static final int POLL_MS = 600;
    private static final int MAX_PLAYGROUNDS = 20;

    // 东大三跑区摄像头配置
    private static final String[] ZONE_NAMES = new String[]{"浑南", "五四", "五五"};
    private static final String[][] ZONE_CAM_IDS = new String[][]{
            {"4", "5", "6", "7"},
            {"1", "2", "3", "8"},
            {"9", "10", "11", "12"}
    };
    private static final String[][] ZONE_CAM_LABELS = new String[][]{
            {"体育场南", "体育场东", "体育场北", "体育场东北"},
            {"田径场西", "田径场东南", "田径场东北", "田径场东"},
            {"五五北", "五五东北", "五五东南", "五五南"}
    };

    // SharedPreferences
    private static final String PREFS = "campusrun_prefs";
    private static final String K_LAT = "lat";
    private static final String K_LNG = "lng";
    private static final String K_STRAIGHT = "straight";
    private static final String K_RADIUS = "radius";
    private static final String K_HEADING = "heading";
    private static final String K_ACTIVE_SPOT_ID = "active_spot_id";
    private static final String K_SPEED_MS = "speed_ms";
    private static final String K_PACE_MIN = "pace_min";
    private static final String K_PACE_SEC = "pace_sec";
    private static final String K_DIST_KM = "dist_km";
    private static final String K_AUTO_JUMP = "auto_jump_web";
    private static final String K_ASKED_START_SETUP = "asked_start_setup_v20b";
    private static final String K_WEB_TRIGGER = "web_trigger_start";
    private static final String K_REMEMBER_LOGIN = "remember_login";
    private static final String K_HAS_SAVED = "has_saved_playground";
    private static final String K_MAP_ZOOM = "map_zoom";
    private static final String K_MATCH_INFO = "last_match_info";
    private static final String K_HISTORY = "saved_playgrounds";
    private static final String K_RF_EXCLUDE = "rf_exclude";
    private static final String K_RF_OFF = "rf_off";
    private static final String K_GUIDE_SHOWN = "first_guide_shown_v21";

    private static final String MOCK_OP = "android:mock_location";

    // ---------------- 控件 ----------------
    private LinearLayout homePage, settingsPage;
    private TrackView trackView;
    private TextView tvSummary, tvEnvPill, tvSettingsEnvBadge;

    // 操场卡片
    private LinearLayout spotBody, spotListBox;
    private Button btnPickMap;

    // 点位过滤折叠卡片
    private TextView tvRfToggle;
    private LinearLayout rfBody, rfCamGrid;
    private boolean rfExpanded = false;
    private int rfZoneIdx = 0;
    private Button tabZone0, tabZone1, tabZone2, btnRfClear, btnRfSwitch;

    // 跑步设置折叠卡片
    private TextView tvSetToggle, tvEta;
    private LinearLayout setBody;
    private boolean setExpanded = true;
    private EditText etPaceMin, etPaceSec, etDistance;
    private Button btnSp1, btnSp2, btnSp3;
    private Button btnDist1, btnDist2, btnDist3, btnDist5, btnDistFree;

    // 独立设置页控件
    private TextView tvAutoJumpBtn, tvWebTriggerBtn, tvRememberLoginBtn, tvClearLoginBtn, tvCheckUpdateBtn;

    // 底部固定两栏
    private Button btnStart, btnOpenWeb;

    // ---------------- 状态数据 ----------------
    private double curLat = 39.9042;
    private double curLng = 116.4074;
    private double curStraight = 84.39;
    private double curRadius = 36.8;
    private double curHeading = 0.0;
    private long activeSpotId = 0L;
    private double curSpeedMs = 2.56;
    private boolean autoJumpWeb = true;
    private boolean webTriggerStart = true;
    private boolean rememberLogin = true;
    private final Set<String> excludedCams = new HashSet<String>();
    private boolean rfOff = false;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences sp;
    private TrackPath previewTrack;
    private boolean uiReady = false;
    private boolean suppressWatch = false;
    private boolean polling = false;
    private boolean lastRunState = false;
    private boolean runUiInited = false;
    private UpdateManager.UpdateInfo pendingUpdateInfo = null;
    private boolean hasSavedPlayground = false;
    private double savedMapZoom = 17.6;
    private String lastMatchInfo = "";

    private final Runnable autoSaveTask = new Runnable() {
        @Override
        public void run() {
            saveParams();
        }
    };

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            refreshStatus();
            refreshRunUi();
            if (polling) ui.postDelayed(this, POLL_MS);
        }
    };

    // ================================================================
    // 生命周期
    // ================================================================

    @Override
    protected void onCreate(Bundle save) {
        super.onCreate(save);
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                getWindow().setStatusBarColor(C_BG);
                getWindow().setNavigationBarColor(C_DOCK);
                if (Build.VERSION.SDK_INT >= 23) {
                    int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                    if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                    getWindow().getDecorView().setSystemUiVisibility(flags);
                }
            } catch (Throwable ignored) {
            }
        }
        sp = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        buildUi();
        loadParams();
        uiReady = true;
        refreshPlaygroundList();
        refreshRfUi();
        refreshAppSettingsUi();
        refreshPreview();
        refreshStatus();
        refreshRunUi();

        if (!sp.getBoolean(K_GUIDE_SHOWN, false)) {
            showRiskThenGuideDialogs(true);
        } else if (!hasFineLocation()) {
            requestNeededPermissions();
        }
        // 启动后静默检查新版本（12 小时内最多检查一次）
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (!isFinishing()) checkForUpdate(true);
            }
        }, 1600L);
    }

    @Override
    protected void onResume() {
        super.onResume();
        polling = true;
        ui.removeCallbacks(poll);
        ui.post(poll);
        refreshStatus();
    }

    @Override
    protected void onPause() {
        super.onPause();
        polling = false;
        ui.removeCallbacks(poll);
        ui.removeCallbacks(autoSaveTask);
        saveParams();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        polling = false;
        ui.removeCallbacks(poll);
        ui.removeCallbacks(autoSaveTask);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERM) refreshStatus();
    }

    @Override
    public void onBackPressed() {
        if (settingsPage != null && settingsPage.getVisibility() == View.VISIBLE) {
            closeSettingsPage();
            return;
        }
        super.onBackPressed();
    }

    private void openSettingsPage() {
        if (homePage != null) homePage.setVisibility(View.GONE);
        if (settingsPage != null) settingsPage.setVisibility(View.VISIBLE);
        refreshStatus();
        refreshAppSettingsUi();
    }

    private void closeSettingsPage() {
        if (settingsPage != null) settingsPage.setVisibility(View.GONE);
        if (homePage != null) homePage.setVisibility(View.VISIBLE);
        refreshStatus();
    }

    // ================================================================
    // UI 辅助与美观弹窗
    // ================================================================

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private float dpf(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private GradientDrawable round(int fill, float radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dpf(radiusDp));
        return g;
    }

    private GradientDrawable roundStroke(int fill, float radiusDp, int strokeColor) {
        GradientDrawable g = round(fill, radiusDp);
        g.setStroke(Math.max(1, dp(1f)), strokeColor);
        return g;
    }

    private Drawable ripple(Drawable content) {
        if (Build.VERSION.SDK_INT >= 21) {
            return new RippleDrawable(ColorStateList.valueOf(0x1A18181B), content, null);
        }
        return content;
    }

    private TextView text(String s, float sizeSp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout hrow() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setLayoutParams(new LinearLayout.LayoutParams(MP, WC));
        return r;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(roundStroke(C_SURFACE, 18f, C_DIV));
        c.setPadding(dp(15), dp(14), dp(15), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MP, WC);
        lp.topMargin = dp(10);
        c.setLayoutParams(lp);
        return c;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(C_DIV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MP, dp(1));
        lp.topMargin = dp(12);
        lp.bottomMargin = dp(12);
        d.setLayoutParams(lp);
        return d;
    }

    private EditText inlineNum(String value, boolean decimal, int widthDp) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextSize(16.5f);
        e.setTypeface(Typeface.DEFAULT_BOLD);
        e.setTextColor(C_TEXT);
        e.setGravity(Gravity.CENTER);
        int type = InputType.TYPE_CLASS_NUMBER;
        if (decimal) type |= InputType.TYPE_NUMBER_FLAG_DECIMAL;
        e.setInputType(type);
        e.setSingleLine(true);
        e.setBackground(roundStroke(C_INPUT, 10f, C_DIV));
        e.setPadding(dp(8), dp(7), dp(8), dp(7));
        e.setLayoutParams(new LinearLayout.LayoutParams(dp(widthDp), WC));
        return e;
    }

    private Button chipBtn(String label, boolean accent) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextSize(12.5f);
        b.setTypeface(accent ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setTextColor(accent ? 0xFFFFFFFF : C_TEXT);
        b.setBackground(ripple(accent ? round(C_MAIN, 12f) : round(C_CHIP, 10f)));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), dp(9), dp(8), dp(9));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        return b;
    }

    private void stylePresetChip(Button b, boolean selected) {
        if (b == null) return;
        b.setBackground(ripple(selected ? roundStroke(C_MAIN_BG, 10f, C_MAIN_BORDER) : round(C_CHIP, 10f)));
        b.setTextColor(selected ? C_MAIN_DEEP : C_TEXT);
        b.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setSelected(selected);
    }

    private void addChips(LinearLayout row, View... views) {
        int gap = dp(7);
        for (int i = 0; i < views.length; i++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WC, 1f);
            if (i > 0) lp.leftMargin = gap;
            row.addView(views[i], lp);
        }
    }

    private void showStyledDialog(String title, String message, String posLabel, String negLabel,
                                  boolean cancelable, final Runnable onPos) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        box.addView(text(title, 17f, C_TEXT, true));

        ScrollView sv = new ScrollView(this);
        TextView tvM = text(message, 13.5f, C_SUB, false);
        tvM.setLineSpacing(dp(3), 1f);
        Linkify.addLinks(tvM, Linkify.WEB_URLS);
        tvM.setLinkTextColor(C_MAIN);
        tvM.setMovementMethod(LinkMovementMethod.getInstance());
        sv.addView(tvM);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(MP, WC);
        svLp.topMargin = dp(12);
        svLp.bottomMargin = dp(18);
        box.addView(sv, svLp);

        LinearLayout btnRow = hrow();
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(cancelable).create();
        if (negLabel != null) {
            Button bNeg = chipBtn(negLabel, false);
            bNeg.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                }
            });
            LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            nLp.rightMargin = dp(10);
            btnRow.addView(bNeg, nLp);
        }
        Button bPos = chipBtn(posLabel, true);
        bPos.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (onPos != null) onPos.run();
            }
        });
        btnRow.addView(bPos, new LinearLayout.LayoutParams(0, dp(42), 1f));
        box.addView(btnRow);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private interface OnListClick {
        void onPick(int idx);
    }

    private void showStyledListDialog(String title, String[] items, final OnListClick cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(18), dp(18), dp(18), dp(14));

        TextView tvT = text(title, 16.5f, C_TEXT, true);
        tvT.setPadding(dp(2), 0, 0, dp(8));
        box.addView(tvT);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).create();
        for (int i = 0; i < items.length; i++) {
            final int idx = i;
            TextView row = text(items[i], 14f, C_TEXT, false);
            row.setBackground(round(C_CHIP, 12f));
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MP, WC);
            lp.topMargin = dp(8);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dlg.dismiss();
                    if (cb != null) cb.onPick(idx);
                }
            });
            box.addView(row, lp);
        }
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private interface OnNameConfirm {
        void onName(String name);
    }

    private void showNameDialog(String title, String subInfo, String initName,
                                String defHint, final OnNameConfirm cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        box.addView(text(title, 17f, C_TEXT, true));
        if (subInfo != null && subInfo.length() > 0) {
            TextView sub = text(subInfo, 12.5f, C_MAIN, false);
            sub.setPadding(0, dp(5), 0, 0);
            box.addView(sub);
        }

        final EditText et = new EditText(this);
        et.setText(initName == null ? "" : initName);
        et.setHint(defHint);
        et.setHintTextColor(C_SUB);
        et.setTextColor(C_TEXT);
        et.setTextSize(15f);
        et.setSingleLine(true);
        et.setBackground(roundStroke(C_INPUT, 12f, C_BORDER));
        et.setPadding(dp(14), dp(11), dp(14), dp(11));
        LinearLayout.LayoutParams eLp = new LinearLayout.LayoutParams(MP, WC);
        eLp.topMargin = dp(14);
        eLp.bottomMargin = dp(16);
        box.addView(et, eLp);

        LinearLayout btnRow = hrow();
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(false).create();

        Button bDef = chipBtn("使用默认", false);
        bDef.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (cb != null) cb.onName("");
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp1.rightMargin = dp(10);
        btnRow.addView(bDef, lp1);

        Button bSave = chipBtn("保存名称", true);
        bSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (cb != null) cb.onName(et.getText().toString().trim());
            }
        });
        btnRow.addView(bSave, new LinearLayout.LayoutParams(0, dp(42), 1f));
        box.addView(btnRow);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    // ================================================================
    // 主界面布局构建
    // ================================================================

    private void exportPlaygroundsDialog() {
        JSONArray arr = readPlaygrounds();
        if (arr.length() == 0) {
            toast("当前还没有保存任何操场");
            return;
        }
        StringBuilder sb = new StringBuilder();
        sb.append("[\n");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            if (i > 0) sb.append(",\n");
            String nm = o.optString("name", "操场" + (i + 1)).replace("\"", "");
            sb.append(String.format(Locale.US,
                    "  {\"name\":\"%s\",\"lat\":%.6f,\"lng\":%.6f,\"heading\":%.2f,\"straight\":%.2f,\"radius\":%.2f}",
                    nm,
                    Double.valueOf(o.optDouble("lat", 0)),
                    Double.valueOf(o.optDouble("lng", 0)),
                    Double.valueOf(o.optDouble("heading", 0)),
                    Double.valueOf(o.optDouble("straight", 84.39)),
                    Double.valueOf(o.optDouble("radius", 36.8))));
        }
        sb.append("\n]");
        final String exported = sb.toString();

        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("campusrun_spots", exported));
                toast("已复制 " + arr.length() + " 个操场坐标到剪贴板");
            }
        } catch (Throwable ignored) {
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(18), dp(18), dp(18), dp(14));

        box.addView(text("已导出操场坐标", 16.5f, C_TEXT, true));
        TextView sub = text("已自动复制到剪贴板，直接粘贴发送即可", 12f, C_MAIN, false);
        sub.setPadding(0, dp(4), 0, dp(10));
        box.addView(sub);

        ScrollView sv = new ScrollView(this);
        TextView tv = text(exported, 11.5f, C_SUB, false);
        tv.setTextIsSelectable(true);
        tv.setBackground(round(C_INPUT, 10f));
        tv.setPadding(dp(10), dp(10), dp(10), dp(10));
        sv.addView(tv, new ScrollView.LayoutParams(MP, WC));
        box.addView(sv, new LinearLayout.LayoutParams(MP, dp(200)));

        LinearLayout row = hrow();
        row.setPadding(0, dp(12), 0, 0);
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).create();

        Button bCopy = chipBtn("再次复制", true);
        bCopy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) {
                        cm.setPrimaryClip(ClipData.newPlainText("campusrun_spots", exported));
                        toast("已复制到剪贴板");
                    }
                } catch (Throwable ignored) {
                }
            }
        });
        LinearLayout.LayoutParams l1 = new LinearLayout.LayoutParams(0, dp(40), 1f);
        l1.rightMargin = dp(8);
        row.addView(bCopy, l1);

        Button bClose = chipBtn("关闭", false);
        bClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        row.addView(bClose, new LinearLayout.LayoutParams(0, dp(40), 1f));
        box.addView(row);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private void buildUi() {
        FrameLayout rootStack = new FrameLayout(this);
        rootStack.setBackgroundColor(C_BG);

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(C_BG);
        homePage = outer;

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        sv.setFillViewport(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(10), dp(16), dp(16));
        sv.addView(content, new ScrollView.LayoutParams(MP, WC));

        // 顶部品牌栏（极简标题 + 独立设置页入口）
        LinearLayout brandBar = hrow();
        brandBar.setPadding(dp(4), dp(4), dp(2), dp(8));
        brandBar.addView(text("CampusRun", 22f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));

        tvEnvPill = text("设置", 13f, C_TEXT, true);
        tvEnvPill.setBackground(ripple(roundStroke(C_SURFACE, 99f, C_BORDER)));
        tvEnvPill.setPadding(dp(14), dp(7), dp(14), dp(7));
        tvEnvPill.setContentDescription("打开设置与环境检测");
        brandBar.addView(tvEnvPill);
        content.addView(brandBar);

        // 1. 跑道预览卡片
        LinearLayout previewCard = card();
        previewCard.setPadding(dp(12), dp(10), dp(12), dp(12));
        trackView = new TrackView(this);
        previewCard.addView(trackView, new LinearLayout.LayoutParams(MP, dp(136)));

        tvSummary = text("2.00 km · 6'20\"/km · 约 12:40", 13.5f, C_TEXT, true);
        tvSummary.setGravity(Gravity.CENTER);
        tvSummary.setBackground(round(C_INPUT, 10f));
        tvSummary.setPadding(dp(10), dp(7), dp(10), dp(7));
        LinearLayout.LayoutParams sumLp = new LinearLayout.LayoutParams(MP, WC);
        sumLp.topMargin = dp(6);
        previewCard.addView(tvSummary, sumLp);
        content.addView(previewCard);

        // 2. 操场位置卡片（单行横排选择）
        LinearLayout spotCard = card();
        spotCard.addView(text("操场位置", 14.5f, C_TEXT, true));

        spotBody = new LinearLayout(this);
        spotBody.setOrientation(LinearLayout.VERTICAL);
        spotBody.setPadding(0, dp(10), 0, 0);

        spotListBox = new LinearLayout(this);
        spotListBox.setOrientation(LinearLayout.VERTICAL);
        spotBody.addView(spotListBox, new LinearLayout.LayoutParams(MP, WC));

        btnPickMap = chipBtn("新增操场 · 地图选点并自动匹配", true);
        btnPickMap.setTextSize(13.5f);
        if (BuildFlags.DEV_MODE) {
            LinearLayout.LayoutParams pmLp = new LinearLayout.LayoutParams(MP, dp(42));
            pmLp.topMargin = dp(8);
            spotBody.addView(btnPickMap, pmLp);

            Button btnExportSpots = chipBtn("导出已保存操场坐标", false);
            btnExportSpots.setTextSize(13f);
            LinearLayout.LayoutParams exLp = new LinearLayout.LayoutParams(MP, dp(38));
            exLp.topMargin = dp(8);
            btnExportSpots.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    exportPlaygroundsDialog();
                }
            });
            spotBody.addView(btnExportSpots, exLp);
        }

        spotCard.addView(spotBody);
        content.addView(spotCard);

        // 4. 点位过滤卡片（浑南 / 五四 / 五五）
        LinearLayout rfCard = card();
        LinearLayout rfHead = hrow();
        rfHead.addView(text("点位过滤", 14.5f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        tvRfToggle = text("已排除 0 个 · 展开 ▾", 12f, C_SUB, false);
        rfHead.addView(tvRfToggle);
        rfCard.addView(rfHead);

        rfBody = new LinearLayout(this);
        rfBody.setOrientation(LinearLayout.VERTICAL);
        rfBody.setPadding(0, dp(10), 0, 0);
        rfBody.setVisibility(View.GONE);

        LinearLayout zoneSeg = hrow();
        zoneSeg.setBackground(round(C_INPUT, 11f));
        zoneSeg.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabZone0 = chipBtn("浑南", false);
        tabZone1 = chipBtn("五四", false);
        tabZone2 = chipBtn("五五", false);
        addChips(zoneSeg, tabZone0, tabZone1, tabZone2);
        rfBody.addView(zoneSeg);

        rfCamGrid = new LinearLayout(this);
        rfCamGrid.setOrientation(LinearLayout.VERTICAL);
        rfCamGrid.setPadding(0, dp(8), 0, 0);
        rfBody.addView(rfCamGrid);

        TextView tvRfHint = text("勾选的摄像头将被排除 · 每跑区至少留 2 个", 11.5f, C_SUB, false);
        tvRfHint.setPadding(0, dp(8), 0, 0);
        rfBody.addView(tvRfHint);

        LinearLayout rfActs = hrow();
        rfActs.setPadding(0, dp(8), 0, 0);
        btnRfClear = chipBtn("清空排除", false);
        btnRfSwitch = chipBtn("暂停过滤", false);
        addChips(rfActs, btnRfClear, btnRfSwitch);
        rfBody.addView(rfActs);

        rfCard.addView(rfBody);
        content.addView(rfCard);

        rfHead.setContentDescription("展开或收起点位过滤");
        rfHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rfExpanded = !rfExpanded;
                rfBody.setVisibility(rfExpanded ? View.VISIBLE : View.GONE);
                updateRfHeader();
            }
        });

        // 5. 跑步设置卡片（仅配速 + 距离 + 预估完成时间 + 自动跳转网页开关）
        LinearLayout setCard = card();
        LinearLayout setHead = hrow();
        setHead.addView(text("跑步设置", 14.5f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        tvSetToggle = text("自动保存 · 收起 ▴", 12f, C_SUB, false);
        setHead.addView(tvSetToggle);
        setCard.addView(setHead);

        setBody = new LinearLayout(this);
        setBody.setOrientation(LinearLayout.VERTICAL);
        setBody.setPadding(0, dp(10), 0, 0);

        // 配速输入
        LinearLayout paceRow = hrow();
        paceRow.addView(text("配速", 14.5f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        etPaceMin = inlineNum("6", false, 56);
        etPaceSec = inlineNum("30", false, 56);
        paceRow.addView(etPaceMin);
        paceRow.addView(text(" 分 ", 13.5f, C_SUB, false));
        paceRow.addView(etPaceSec);
        paceRow.addView(text(" 秒 /km", 13.5f, C_SUB, false));
        setBody.addView(paceRow);

        LinearLayout spChips = hrow();
        spChips.setPadding(0, dp(9), 0, 0);
        btnSp1 = chipBtn("慢跑 7'30\"", false);
        btnSp2 = chipBtn("正常 6'20\"", false);
        btnSp3 = chipBtn("快跑 5'15\"", false);
        addChips(spChips, btnSp1, btnSp2, btnSp3);
        setBody.addView(spChips);

        setBody.addView(divider());

        // 目标距离
        LinearLayout distRow = hrow();
        distRow.addView(text("跑步距离", 14.5f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        etDistance = inlineNum("2.0", true, 78);
        distRow.addView(etDistance);
        distRow.addView(text(" km", 14f, C_SUB, false));
        setBody.addView(distRow);

        LinearLayout distChips = hrow();
        distChips.setPadding(0, dp(9), 0, 0);
        btnDist1 = chipBtn("1km", false);
        btnDist2 = chipBtn("2km", false);
        btnDist3 = chipBtn("3km", false);
        btnDist5 = chipBtn("5km", false);
        btnDistFree = chipBtn("不限", false);
        addChips(distChips, btnDist1, btnDist2, btnDist3, btnDist5, btnDistFree);
        setBody.addView(distChips);

        // 预估完成时间卡片条
        tvEta = text("预估用时 13:00 · 预计 19:45 完成", 12.5f, C_MAIN, true);
        tvEta.setBackground(round(C_INPUT, 10f));
        tvEta.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams etaLp = new LinearLayout.LayoutParams(MP, WC);
        etaLp.topMargin = dp(10);
        setBody.addView(tvEta, etaLp);

        setCard.addView(setBody);
        content.addView(setCard);

        setHead.setContentDescription("展开或收起跑步设置");
        setHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setExpanded = !setExpanded;
                setBody.setVisibility(setExpanded ? View.VISIBLE : View.GONE);
                tvSetToggle.setText(setExpanded ? "自动保存 · 收起 ▴" : "展开 ▾");
            }
        });

        outer.addView(sv, new LinearLayout.LayoutParams(MP, 0, 1f));

        // ---- 底部单行精简操作栏 ----
        View dockLine = new View(this);
        dockLine.setBackgroundColor(C_DIV);
        outer.addView(dockLine, new LinearLayout.LayoutParams(MP, dp(1)));

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.HORIZONTAL);
        dock.setGravity(Gravity.CENTER_VERTICAL);
        dock.setBackgroundColor(C_DOCK);
        dock.setPadding(dp(16), dp(10), dp(16), dp(14));

        btnStart = new Button(this);
        btnStart.setText("开始乐跑");
        btnStart.setAllCaps(false);
        btnStart.setTextSize(15.5f);
        btnStart.setTypeface(Typeface.DEFAULT_BOLD);
        btnStart.setTextColor(0xFFFFFFFF);
        btnStart.setBackground(ripple(round(C_MAIN, 99f)));
        if (Build.VERSION.SDK_INT >= 21) btnStart.setStateListAnimator(null);
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(0, dp(48), 1.9f);
        startLp.rightMargin = dp(10);
        dock.addView(btnStart, startLp);

        btnOpenWeb = new Button(this);
        btnOpenWeb.setText("乐跑网页");
        btnOpenWeb.setAllCaps(false);
        btnOpenWeb.setTextSize(14f);
        btnOpenWeb.setTypeface(Typeface.DEFAULT_BOLD);
        btnOpenWeb.setTextColor(C_TEXT);
        btnOpenWeb.setBackground(ripple(roundStroke(C_INPUT, 99f, C_BORDER)));
        btnOpenWeb.setContentDescription("打开东大乐跑网页");
        if (Build.VERSION.SDK_INT >= 21) btnOpenWeb.setStateListAnimator(null);
        dock.addView(btnOpenWeb, new LinearLayout.LayoutParams(0, dp(48), 1f));

        outer.addView(dock, new LinearLayout.LayoutParams(MP, WC));

        // ---- 独立「设置」页面（合并环境检测 + 应用设置 + 帮助与关于） ----
        settingsPage = buildSettingsPage();
        settingsPage.setVisibility(View.GONE);

        rootStack.addView(outer, new FrameLayout.LayoutParams(MP, MP));
        rootStack.addView(settingsPage, new FrameLayout.LayoutParams(MP, MP));
        setContentView(rootStack);
        bindActions();
    }

    private LinearLayout buildSettingsPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(C_BG);

        // 顶部返回栏
        LinearLayout topBar = hrow();
        topBar.setBackgroundColor(C_SURFACE);
        topBar.setPadding(dp(12), dp(12), dp(16), dp(12));
        TextView btnBackHome = text("‹ 返回", 14.5f, C_MAIN, true);
        btnBackHome.setPadding(dp(6), dp(4), dp(12), dp(4));
        btnBackHome.setContentDescription("返回首页");
        btnBackHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSettingsPage();
            }
        });
        topBar.addView(btnBackHome);
        TextView tvTitle = text("设置", 17f, C_TEXT, true);
        tvTitle.setGravity(Gravity.CENTER);
        topBar.addView(tvTitle, new LinearLayout.LayoutParams(0, WC, 1f));
        View rightPad = new View(this);
        topBar.addView(rightPad, new LinearLayout.LayoutParams(dp(48), dp(1)));
        page.addView(topBar);

        View topDiv = new View(this);
        topDiv.setBackgroundColor(C_DIV);
        page.addView(topDiv, new LinearLayout.LayoutParams(MP, dp(1)));

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(6), dp(16), dp(24));
        sv.addView(content, new ScrollView.LayoutParams(MP, WC));

        // 卡片 1：环境检测（独立弹窗入口）
        LinearLayout envCard = card();
        LinearLayout envRow = hrow();
        envRow.setBackground(ripple(round(C_SURFACE, 10f)));
        envRow.setPadding(dp(2), dp(4), dp(2), dp(4));
        LinearLayout envCol = new LinearLayout(this);
        envCol.setOrientation(LinearLayout.VERTICAL);
        envCol.addView(text("环境检测", 15f, C_TEXT, true));
        TextView envSub = text("定位权限、模拟位置应用与电池白名单检查", 12f, C_SUB, false);
        envSub.setPadding(0, dp(3), 0, 0);
        envCol.addView(envSub);
        envRow.addView(envCol, new LinearLayout.LayoutParams(0, WC, 1f));

        tvSettingsEnvBadge = text("● 就绪", 12f, C_GREEN, true);
        tvSettingsEnvBadge.setBackground(round(C_GREEN_BG, 99f));
        tvSettingsEnvBadge.setPadding(dp(10), dp(5), dp(10), dp(5));
        envRow.addView(tvSettingsEnvBadge);

        TextView envArrow = text(" ›", 18f, C_SUB, false);
        envRow.addView(envArrow);
        envRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEnvDialog();
            }
        });
        envCard.addView(envRow);
        content.addView(envCard);

        // 卡片 2：运行偏好
        LinearLayout appCard = card();
        TextView tvPrefTitle = text("运行偏好", 14.5f, C_TEXT, true);
        tvPrefTitle.setPadding(0, 0, 0, dp(10));
        appCard.addView(tvPrefTitle);

        // 选项 1：开始乐跑自动跳转网页
        LinearLayout jumpRow = hrow();
        jumpRow.setBackground(ripple(round(C_SURFACE, 10f)));
        jumpRow.setPadding(dp(2), dp(4), dp(2), dp(4));
        LinearLayout jumpCol = new LinearLayout(this);
        jumpCol.setOrientation(LinearLayout.VERTICAL);
        jumpCol.addView(text("开始乐跑自动跳转网页", 13.5f, C_TEXT, false));
        TextView jumpSub = text("点击底部开始乐跑时自动打开东大乐跑网页", 11.5f, C_SUB, false);
        jumpSub.setPadding(0, dp(2), 0, 0);
        jumpCol.addView(jumpSub);
        jumpRow.addView(jumpCol, new LinearLayout.LayoutParams(0, WC, 1f));
        tvAutoJumpBtn = text("已开启", 12f, C_MAIN_DEEP, true);
        tvAutoJumpBtn.setBackground(round(C_MAIN_BG, 99f));
        tvAutoJumpBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        jumpRow.addView(tvAutoJumpBtn);
        jumpRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoJumpWeb = !autoJumpWeb;
                refreshAppSettingsUi();
                saveImmediate();
            }
        });
        appCard.addView(jumpRow);

        appCard.addView(divider());

        // 选项 2：网页开始乐跑作为启动项
        LinearLayout trigRow = hrow();
        trigRow.setBackground(ripple(round(C_SURFACE, 10f)));
        trigRow.setPadding(dp(2), dp(4), dp(2), dp(4));
        LinearLayout trigCol = new LinearLayout(this);
        trigCol.setOrientation(LinearLayout.VERTICAL);
        trigCol.addView(text("网页开始乐跑作为起跑触发", 13.5f, C_TEXT, false));
        TextView trigSub = text("开启后先在操场待命，点网页开始乐跑才起跑", 11.5f, C_SUB, false);
        trigSub.setPadding(0, dp(2), 0, 0);
        trigCol.addView(trigSub);
        trigRow.addView(trigCol, new LinearLayout.LayoutParams(0, WC, 1f));
        tvWebTriggerBtn = text("已开启", 12f, C_MAIN_DEEP, true);
        tvWebTriggerBtn.setBackground(round(C_MAIN_BG, 99f));
        tvWebTriggerBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        trigRow.addView(tvWebTriggerBtn);
        trigRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                webTriggerStart = !webTriggerStart;
                refreshAppSettingsUi();
                saveImmediate();
            }
        });
        appCard.addView(trigRow);

        appCard.addView(divider());

        // 选项 3：记住登录（本机加密自动填充）
        LinearLayout loginRow = hrow();
        loginRow.setBackground(ripple(round(C_SURFACE, 10f)));
        loginRow.setPadding(dp(2), dp(4), dp(2), dp(4));
        LinearLayout loginCol = new LinearLayout(this);
        loginCol.setOrientation(LinearLayout.VERTICAL);
        loginCol.addView(text("记住登录状态（本机加密）", 13.5f, C_TEXT, false));
        TextView loginSub = text("登录一次后自动加密保存于本机密钥库，会话过期自动填充", 11.5f, C_SUB, false);
        loginSub.setPadding(0, dp(2), 0, 0);
        loginCol.addView(loginSub);
        loginRow.addView(loginCol, new LinearLayout.LayoutParams(0, WC, 1f));
        tvRememberLoginBtn = text("已开启", 12f, C_MAIN_DEEP, true);
        tvRememberLoginBtn.setBackground(round(C_MAIN_BG, 99f));
        tvRememberLoginBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        loginRow.addView(tvRememberLoginBtn);
        loginRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rememberLogin = !rememberLogin;
                if (!rememberLogin) CredentialVault.clear(MainActivity.this);
                refreshAppSettingsUi();
                saveImmediate();
                toast(rememberLogin ? "已开启记住登录（仅本机密钥库加密保存）" : "已关闭记住登录并清除本机凭据");
            }
        });
        appCard.addView(loginRow);

        LinearLayout loginActRow = hrow();
        loginActRow.setPadding(0, dp(12), 0, 0);
        tvClearLoginBtn = text("清除已保存登录", 12.5f, C_SUB, true);
        tvClearLoginBtn.setBackground(ripple(round(C_CHIP, 10f)));
        tvClearLoginBtn.setGravity(Gravity.CENTER);
        tvClearLoginBtn.setPadding(dp(10), dp(10), dp(10), dp(10));
        loginActRow.addView(tvClearLoginBtn, new LinearLayout.LayoutParams(MP, WC));
        appCard.addView(loginActRow);
        content.addView(appCard);

        // 卡片 3：帮助与关于
        LinearLayout aboutCard = card();
        TextView tvAboutTitle = text("帮助与关于", 14.5f, C_TEXT, true);
        tvAboutTitle.setPadding(0, 0, 0, dp(10));
        aboutCard.addView(tvAboutTitle);

        tvCheckUpdateBtn = text("检查自动更新 · 当前 v" + UpdateManager.getCurrentVersionName(this), 13.5f, C_TEXT, false);
        tvCheckUpdateBtn.setBackground(ripple(round(C_INPUT, 10f)));
        tvCheckUpdateBtn.setPadding(dp(12), dp(11), dp(12), dp(11));
        aboutCard.addView(tvCheckUpdateBtn, new LinearLayout.LayoutParams(MP, WC));

        TextView btnGuide = text("使用须知与教程", 13.5f, C_TEXT, false);
        btnGuide.setBackground(ripple(round(C_INPUT, 10f)));
        btnGuide.setPadding(dp(12), dp(11), dp(12), dp(11));
        btnGuide.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showRiskThenGuideDialogs();
            }
        });
        LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(MP, WC);
        gLp.topMargin = dp(8);
        aboutCard.addView(btnGuide, gLp);

        TextView btnRepo = text("开源仓库 · GitHub Releases", 13.5f, C_SUB, false);
        btnRepo.setBackground(ripple(round(C_INPUT, 10f)));
        btnRepo.setPadding(dp(12), dp(11), dp(12), dp(11));
        btnRepo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateManager.openInBrowser(MainActivity.this, UpdateManager.REPO_RELEASES);
            }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(MP, WC);
        rLp.topMargin = dp(8);
        aboutCard.addView(btnRepo, rLp);

        content.addView(aboutCard);
        page.addView(sv, new LinearLayout.LayoutParams(MP, 0, 1f));
        return page;
    }

    private void bindActions() {
        tvEnvPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openSettingsPage();
            }
        });
        btnPickMap.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openMapPicker();
            }
        });

        tabZone0.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rfZoneIdx = 0;
                refreshRfUi();
            }
        });
        tabZone1.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rfZoneIdx = 1;
                refreshRfUi();
            }
        });
        tabZone2.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rfZoneIdx = 2;
                refreshRfUi();
            }
        });
        btnRfClear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                excludedCams.clear();
                saveRfConfig();
                refreshRfUi();
                toast("已清空排除点位");
            }
        });
        btnRfSwitch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rfOff = !rfOff;
                saveRfConfig();
                refreshRfUi();
                toast(rfOff ? "已暂停点位过滤" : "已恢复点位过滤");
            }
        });

        View.OnClickListener quickPace = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (v == btnSp1) curSpeedMs = 1000.0 / 450.0;
                else if (v == btnSp2) curSpeedMs = 1000.0 / 380.0;
                else curSpeedMs = 1000.0 / 315.0;
                syncPaceInputsFromMs();
                refreshPreview();
                saveImmediate();
            }
        };
        btnSp1.setOnClickListener(quickPace);
        btnSp2.setOnClickListener(quickPace);
        btnSp3.setOnClickListener(quickPace);

        View.OnClickListener quickDist = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String val = "0";
                if (v == btnDist1) val = "1.0";
                else if (v == btnDist2) val = "2.0";
                else if (v == btnDist3) val = "3.0";
                else if (v == btnDist5) val = "5.0";
                suppressWatch = true;
                etDistance.setText(val);
                etDistance.setSelection(etDistance.getText().length());
                suppressWatch = false;
                refreshPreview();
                saveImmediate();
            }
        };
        btnDist1.setOnClickListener(quickDist);
        btnDist2.setOnClickListener(quickDist);
        btnDist3.setOnClickListener(quickDist);
        btnDist5.setOnClickListener(quickDist);
        btnDistFree.setOnClickListener(quickDist);

        tvAutoJumpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                autoJumpWeb = !autoJumpWeb;
                refreshAppSettingsUi();
                saveImmediate();
            }
        });

        tvWebTriggerBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                webTriggerStart = !webTriggerStart;
                refreshAppSettingsUi();
                saveImmediate();
            }
        });

        tvRememberLoginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                rememberLogin = !rememberLogin;
                if (!rememberLogin) CredentialVault.clear(MainActivity.this);
                refreshAppSettingsUi();
                saveImmediate();
                toast(rememberLogin ? "已开启记住登录（仅本机密钥库加密保存）" : "已关闭记住登录并清除本机凭据");
            }
        });

        tvClearLoginBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                CredentialVault.clear(MainActivity.this);
                refreshAppSettingsUi();
                toast("已清除本机保存的登录信息");
            }
        });

        tvCheckUpdateBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pendingUpdateInfo != null) {
                    showUpdateDialog(pendingUpdateInfo);
                } else {
                    toast("正在检查新版本…");
                    checkForUpdate(false);
                }
            }
        });

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MockRunService.running) stopRun();
                else startRunAction();
            }
        });

        btnOpenWeb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (MockRunService.running) {
                    openNeuBrowser();
                } else {
                    showStyledDialog(
                            "未启动模拟",
                            "当前尚未启动模拟跑动，是否确定直接打开东大乐跑网页？",
                            "确定打开",
                            "取消",
                            true,
                            new Runnable() {
                                @Override
                                public void run() {
                                    openNeuBrowser();
                                }
                            });
                }
            }
        });

        TextWatcher w = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (uiReady && !suppressWatch) {
                    readPaceFromInputs();
                    refreshPreview();
                    scheduleAutoSave();
                }
            }
        };
        etPaceMin.addTextChangedListener(w);
        etPaceSec.addTextChangedListener(w);
        etDistance.addTextChangedListener(w);
    }

    private void refreshAppSettingsUi() {
        if (tvAutoJumpBtn != null) {
            tvAutoJumpBtn.setText(autoJumpWeb ? "已开启" : "已关闭");
            tvAutoJumpBtn.setTextColor(autoJumpWeb ? C_MAIN_DEEP : C_SUB);
            tvAutoJumpBtn.setBackground(round(autoJumpWeb ? C_MAIN_BG : C_CHIP, 99f));
            tvAutoJumpBtn.setContentDescription("开始乐跑自动跳转网页：" + (autoJumpWeb ? "已开启" : "已关闭"));
        }
        if (tvWebTriggerBtn != null) {
            tvWebTriggerBtn.setText(webTriggerStart ? "已开启" : "已关闭");
            tvWebTriggerBtn.setTextColor(webTriggerStart ? C_MAIN_DEEP : C_SUB);
            tvWebTriggerBtn.setBackground(round(webTriggerStart ? C_MAIN_BG : C_CHIP, 99f));
            tvWebTriggerBtn.setContentDescription("网页开始乐跑作为起跑触发：" + (webTriggerStart ? "已开启" : "已关闭"));
        }
        if (tvRememberLoginBtn != null) {
            tvRememberLoginBtn.setText(rememberLogin ? "已开启" : "已关闭");
            tvRememberLoginBtn.setTextColor(rememberLogin ? C_MAIN_DEEP : C_SUB);
            tvRememberLoginBtn.setBackground(round(rememberLogin ? C_MAIN_BG : C_CHIP, 99f));
            tvRememberLoginBtn.setContentDescription("记住登录状态：" + (rememberLogin ? "已开启" : "已关闭"));
        }
        if (tvClearLoginBtn != null) {
            boolean saved = CredentialVault.hasSaved(this);
            tvClearLoginBtn.setText(saved ? "清除已记住登录" : "暂无已记住登录");
            tvClearLoginBtn.setTextColor(saved ? C_ERR : C_SUB);
            tvClearLoginBtn.setBackground(ripple(round(saved ? C_ERR_BG : C_CHIP, 10f)));
        }
    }

    // ================================================================
    // 操场列表管理（命名 / 任选开跑 / 改名 / 删除）
    // ================================================================

    private JSONArray readPlaygrounds() {
        try {
            return new JSONArray(sp.getString(K_HISTORY, "[]"));
        } catch (Throwable e) {
            return new JSONArray();
        }
    }

    private void writePlaygrounds(JSONArray arr) {
        sp.edit().putString(K_HISTORY, arr.toString()).apply();
    }

    private void refreshPlaygroundList() {
        if (spotListBox == null) return;
        spotListBox.removeAllViews();
        final JSONArray arr = readPlaygrounds();

        if (arr.length() == 0) {
            TextView empty = text("尚未保存操场 · 点下方按钮选点并自动匹配大小", 12.5f, C_WARN, false);
            empty.setBackground(round(C_INPUT, 10f));
            empty.setPadding(dp(12), dp(11), dp(12), dp(11));
            spotListBox.addView(empty, new LinearLayout.LayoutParams(MP, WC));
            return;
        }

        if (!BuildFlags.DEV_MODE && arr.length() <= 4) {
            LinearLayout row = hrow();
            for (int i = 0; i < arr.length(); i++) {
                final int idx = i;
                final JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                long id = o.optLong("id", o.optLong("time", i + 1));
                boolean isActive = (activeSpotId != 0 && id == activeSpotId)
                        || (activeSpotId == 0 && i == 0 && hasSavedPlayground);
                String name = o.optString("name", "");
                if (name == null || name.trim().length() == 0) name = "操场" + (i + 1);
                if (id == 1001L && "浑南田径场".equals(name)) name = "浑南";

                Button b = new Button(this);
                b.setAllCaps(false);
                b.setText(isActive ? ("✓ " + name) : name);
                b.setTextSize(14f);
                b.setTypeface(isActive ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
                b.setTextColor(isActive ? C_MAIN_DEEP : C_TEXT);
                b.setBackground(ripple(isActive
                        ? roundStroke(C_MAIN_BG, 12f, C_MAIN_BORDER)
                        : round(C_INPUT, 12f)));
                b.setGravity(Gravity.CENTER);
                b.setPadding(dp(8), dp(12), dp(8), dp(12));
                b.setMinHeight(0);
                b.setMinimumHeight(0);
                if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        selectPlaygroundAt(idx);
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, WC, 1f);
                if (i > 0) lp.leftMargin = dp(8);
                row.addView(b, lp);
            }
            spotListBox.addView(row);
            return;
        }

        for (int i = 0; i < arr.length(); i++) {
            final int idx = i;
            final JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long id = o.optLong("id", o.optLong("time", i + 1));
            boolean isActive = (activeSpotId != 0 && id == activeSpotId)
                    || (activeSpotId == 0 && i == 0 && hasSavedPlayground);

            String name = o.optString("name", "");
            if (name == null || name.trim().length() == 0) {
                name = "操场" + (i + 1);
            }
            if (id == 1001L && "浑南田径场".equals(name)) name = "浑南";

            LinearLayout row = hrow();
            row.setBackground(ripple(isActive
                    ? roundStroke(C_MAIN_BG, 14f, C_MAIN_BORDER)
                    : round(C_INPUT, 14f)));
            row.setPadding(dp(14), dp(12), dp(14), dp(12));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(MP, WC);
            if (i > 0) rLp.topMargin = dp(8);

            row.addView(text(name, 15f, isActive ? C_MAIN_DEEP : C_TEXT, true),
                    new LinearLayout.LayoutParams(0, WC, 1f));

            TextView dot = text(isActive ? "已选 ✓" : "选择", 12f, isActive ? 0xFFFFFFFF : C_SUB, true);
            dot.setBackground(round(isActive ? C_MAIN : C_SURFACE, 99f));
            dot.setPadding(dp(11), dp(5), dp(11), dp(5));
            row.addView(dot);

            if (BuildFlags.DEV_MODE) {
                TextView btnRename = text("改名", 11.5f, C_SUB, false);
                btnRename.setBackground(round(C_CHIP, 8f));
                btnRename.setPadding(dp(8), dp(5), dp(8), dp(5));
                btnRename.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        renamePlayground(idx);
                    }
                });
                LinearLayout.LayoutParams rnLp = new LinearLayout.LayoutParams(WC, WC);
                rnLp.rightMargin = dp(6);
                row.addView(btnRename, rnLp);

                TextView btnDel = text("删", 11.5f, C_ERR, false);
                btnDel.setBackground(round(C_ERR_BG, 8f));
                btnDel.setPadding(dp(8), dp(5), dp(8), dp(5));
                btnDel.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        confirmDeletePlayground(idx);
                    }
                });
                row.addView(btnDel);
            }

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectPlaygroundAt(idx);
                }
            });

            spotListBox.addView(row, rLp);
        }
    }

    private void selectPlaygroundAt(int idx) {
        JSONArray arr = readPlaygrounds();
        JSONObject o = arr.optJSONObject(idx);
        if (o == null) return;
        activeSpotId = o.optLong("id", o.optLong("time", idx + 1));
        curLat = o.optDouble("lat", 39.9042);
        curLng = o.optDouble("lng", 116.4074);
        curHeading = TrackPath.mod(o.optDouble("heading", 0), 360.0);
        curStraight = o.optDouble("straight", 84.39);
        curRadius = o.optDouble("radius", 36.8);
        savedMapZoom = o.optDouble("zoom", 17.6);
        lastMatchInfo = o.optString("info", "");
        hasSavedPlayground = true;
        saveImmediate();
        refreshPreview();
        refreshPlaygroundList();
        String nm = o.optString("name", "");
        toast("已切换操场 · " + (nm.length() > 0 ? nm : "默认操场"));
    }

    private void addNamedPlayground(String name, double lat, double lng, double heading,
                                    double straight, double radius, double zoom, String info) {
        long now = System.currentTimeMillis();
        double perim = 2.0 * straight + 2.0 * Math.PI * radius;
        String finalName = (name != null && name.trim().length() > 0)
                ? name.trim()
                : ("默认操场 " + Math.round(perim) + "m");
        try {
            JSONArray oldArr = readPlaygrounds();
            JSONArray newArr = new JSONArray();
            JSONObject cur = new JSONObject();
            cur.put("id", now);
            cur.put("name", finalName);
            cur.put("lat", lat);
            cur.put("lng", lng);
            cur.put("heading", heading);
            cur.put("straight", straight);
            cur.put("radius", radius);
            cur.put("zoom", zoom);
            cur.put("info", info == null ? "" : info);
            cur.put("time", now);
            newArr.put(cur);

            for (int i = 0; i < oldArr.length() && newArr.length() < MAX_PLAYGROUNDS; i++) {
                JSONObject o = oldArr.optJSONObject(i);
                if (o != null) newArr.put(o);
            }
            writePlaygrounds(newArr);
        } catch (Throwable ignored) {
        }

        activeSpotId = now;
        curLat = lat;
        curLng = lng;
        curHeading = TrackPath.mod(heading, 360.0);
        curStraight = straight >= 10 ? straight : 84.39;
        curRadius = radius >= 8 ? radius : 36.8;
        hasSavedPlayground = true;
        if (zoom >= 3 && zoom <= 18.8) savedMapZoom = zoom;
        lastMatchInfo = info == null ? "" : info;

        saveImmediate();
        refreshPreview();
        refreshPlaygroundList();
        toast("已保存操场 · " + finalName);
    }

    private void renamePlayground(final int idx) {
        final JSONArray arr = readPlaygrounds();
        final JSONObject o = arr.optJSONObject(idx);
        if (o == null) return;
        showNameDialog("重命名操场", null, o.optString("name", ""), "留空使用默认名称", new OnNameConfirm() {
            @Override
            public void onName(String name) {
                try {
                    double st = o.optDouble("straight", 84.39);
                    double rd = o.optDouble("radius", 36.8);
                    double perim = 2.0 * st + 2.0 * Math.PI * rd;
                    String fn = (name != null && name.length() > 0) ? name : ("默认操场 " + Math.round(perim) + "m");
                    o.put("name", fn);
                    writePlaygrounds(arr);
                    refreshPlaygroundList();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void confirmDeletePlayground(final int idx) {
        final JSONArray arr = readPlaygrounds();
        JSONObject o = arr.optJSONObject(idx);
        if (o == null) return;
        String nm = o.optString("name", "该操场");
        showStyledDialog("删除操场", "确定删除 " + nm + " 吗？", "确定删除", "取消", true, new Runnable() {
            @Override
            public void run() {
                JSONArray next = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    if (i != idx) {
                        JSONObject item = arr.optJSONObject(i);
                        if (item != null) next.put(item);
                    }
                }
                writePlaygrounds(next);
                if (next.length() > 0) {
                    selectPlaygroundAt(0);
                } else {
                    activeSpotId = 0L;
                    hasSavedPlayground = false;
                    saveImmediate();
                    refreshPlaygroundList();
                }
            }
        });
    }

    // ================================================================
    // 首页集成点位过滤（浑南 / 五四 / 五五）
    // ================================================================

    private void refreshRfUi() {
        styleTab(tabZone0, rfZoneIdx == 0);
        styleTab(tabZone1, rfZoneIdx == 1);
        styleTab(tabZone2, rfZoneIdx == 2);

        rfCamGrid.removeAllViews();
        final String[] ids = ZONE_CAM_IDS[rfZoneIdx];
        final String[] labels = ZONE_CAM_LABELS[rfZoneIdx];

        for (int r = 0; r < ids.length; r += 2) {
            LinearLayout row = hrow();
            if (r > 0) row.setPadding(0, dp(7), 0, 0);
            View b1 = makeCamToggle(ids[r], labels[r], ids);
            LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, WC, 1f);
            lp1.rightMargin = dp(7);
            row.addView(b1, lp1);
            if (r + 1 < ids.length) {
                View b2 = makeCamToggle(ids[r + 1], labels[r + 1], ids);
                row.addView(b2, new LinearLayout.LayoutParams(0, WC, 1f));
            }
            rfCamGrid.addView(row);
        }

        btnRfSwitch.setText(rfOff ? "恢复过滤" : "暂停过滤");
        btnRfSwitch.setTextColor(rfOff ? C_MAIN : C_WARN);
        updateRfHeader();
    }

    private void styleTab(Button b, boolean active) {
        b.setBackground(active ? round(C_MAIN, 9f) : round(0x00000000, 9f));
        b.setTextColor(active ? 0xFFFFFFFF : C_SUB);
        b.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private Button makeCamToggle(final String camId, final String camLabel, final String[] zoneIds) {
        final boolean excluded = excludedCams.contains(camId);
        Button b = new Button(this);
        b.setAllCaps(false);
        b.setText(excluded ? ("✕ " + camLabel) : camLabel);
        b.setTextSize(13f);
        b.setTypeface(excluded ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        b.setTextColor(rfOff ? C_SUB : (excluded ? C_ERR : C_TEXT));
        b.setBackground(ripple(excluded
                ? roundStroke(C_ERR_BG, 10f, C_ERR_BORDER)
                : round(C_CHIP, 10f)));
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);

        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (rfOff) {
                    toast("点位过滤已暂停，请先点恢复过滤");
                    return;
                }
                if (excluded) {
                    excludedCams.remove(camId);
                } else {
                    int inZoneExcluded = 0;
                    for (int i = 0; i < zoneIds.length; i++) {
                        if (excludedCams.contains(zoneIds[i])) inZoneExcluded++;
                    }
                    if (zoneIds.length - (inZoneExcluded + 1) < 2) {
                        toast(ZONE_NAMES[rfZoneIdx] + "至少保留 2 个可用点位");
                        return;
                    }
                    excludedCams.add(camId);
                }
                saveRfConfig();
                refreshRfUi();
            }
        });
        return b;
    }

    private void updateRfHeader() {
        if (tvRfToggle == null) return;
        String arrow = rfExpanded ? "收起 ▴" : "展开 ▾";
        if (rfOff) {
            tvRfToggle.setText("已暂停 · " + arrow);
            tvRfToggle.setTextColor(C_WARN);
        } else {
            tvRfToggle.setText("已排除 " + excludedCams.size() + " 个 · " + arrow);
            tvRfToggle.setTextColor(excludedCams.isEmpty() ? C_SUB : C_MAIN);
        }
    }

    private void saveRfConfig() {
        StringBuilder sb = new StringBuilder();
        for (String id : excludedCams) {
            if (sb.length() > 0) sb.append(',');
            sb.append(id);
        }
        String csv = sb.length() > 0 ? sb.toString() : "0";
        sp.edit()
                .putString(K_RF_EXCLUDE, csv)
                .putBoolean(K_RF_OFF, rfOff)
                .apply();
    }

    // ================================================================
    // 配速与参数读写
    // ================================================================

    private void syncPaceInputsFromMs() {
        double v = curSpeedMs;
        if (v < 0.5) v = 2.56;
        suppressWatch = true;
        double secPerKm = 1000.0 / v;
        int m = (int) (secPerKm / 60.0);
        int s = (int) Math.round(secPerKm - m * 60.0);
        if (s == 60) { m++; s = 0; }
        etPaceMin.setText(String.valueOf(m));
        etPaceSec.setText(String.format(Locale.US, "%02d", s));
        suppressWatch = false;
    }

    private void readPaceFromInputs() {
        int m = (int) Math.max(0, Math.round(readD(etPaceMin, 6)));
        int s = (int) Math.max(0, Math.round(readD(etPaceSec, 30)));
        double sec = m * 60.0 + s;
        curSpeedMs = sec >= 30.0 ? (1000.0 / sec) : 0.0;
    }

    private void scheduleAutoSave() {
        ui.removeCallbacks(autoSaveTask);
        ui.postDelayed(autoSaveTask, 220L);
    }

    private void saveImmediate() {
        ui.removeCallbacks(autoSaveTask);
        saveParams();
    }

    private double readD(EditText e, double def) {
        if (e == null) return def;
        String s = e.getText().toString().trim();
        if (s.length() == 0) return def;
        try {
            double v = Double.parseDouble(s);
            return (Double.isNaN(v) || Double.isInfinite(v)) ? def : v;
        } catch (Throwable t) {
            return def;
        }
    }

    private double parseSpDouble(String key, double def) {
        String s = sp.getString(key, null);
        if (s == null || s.trim().length() == 0) return def;
        try {
            double v = Double.parseDouble(s.trim());
            return (Double.isNaN(v) || Double.isInfinite(v)) ? def : v;
        } catch (Throwable t) {
            return def;
        }
    }

    private void loadParams() {
        suppressWatch = true;
        curLat = parseSpDouble(K_LAT, 39.9042);
        curLng = parseSpDouble(K_LNG, 116.4074);
        curStraight = parseSpDouble(K_STRAIGHT, 84.39);
        curRadius = parseSpDouble(K_RADIUS, 36.8);
        curHeading = TrackPath.mod(parseSpDouble(K_HEADING, 0.0), 360.0);
        if (curStraight < 10 || curStraight > 220) curStraight = 84.39;
        if (curRadius < 8 || curRadius > 90) curRadius = 36.8;
        activeSpotId = sp.getLong(K_ACTIVE_SPOT_ID, 0L);

        double ms = parseSpDouble(K_SPEED_MS, -1);
        if (ms <= 0.2 || ms > 10.0) {
            String pm = sp.getString(K_PACE_MIN, null);
            String ps = sp.getString(K_PACE_SEC, null);
            if (pm != null && ps != null) {
                try {
                    double sec = Double.parseDouble(pm) * 60.0 + Double.parseDouble(ps);
                    if (sec >= 60.0) ms = 1000.0 / sec;
                } catch (Throwable ignored) {
                }
            }
        }
        if (ms <= 0.2 || ms > 10.0) ms = 1000.0 / 390.0;
        curSpeedMs = ms;
        syncPaceInputsFromMs();

        etDistance.setText(sp.getString(K_DIST_KM, "2.0"));
        autoJumpWeb = sp.getBoolean(K_AUTO_JUMP, true);
        webTriggerStart = sp.getBoolean(K_WEB_TRIGGER, true);
        rememberLogin = sp.getBoolean(K_REMEMBER_LOGIN, true);
        hasSavedPlayground = sp.getBoolean(K_HAS_SAVED, false);
        seedBuiltinPlaygroundsIfNeeded();
        savedMapZoom = sp.getFloat(K_MAP_ZOOM, 17.6f);
        lastMatchInfo = sp.getString(K_MATCH_INFO, "");

        excludedCams.clear();
        rfOff = sp.getBoolean(K_RF_OFF, false);
        String rawEx = sp.getString(K_RF_EXCLUDE, "0");
        if (rawEx != null && !"0".equals(rawEx.trim())) {
            String[] ps = rawEx.split(",");
            for (int i = 0; i < ps.length; i++) {
                String t = ps[i].trim();
                if (t.matches("\\d+") && !"0".equals(t)) excludedCams.add(t);
            }
        }
        suppressWatch = false;
    }

    private void seedBuiltinPlaygroundsIfNeeded() {
        JSONArray existing = readPlaygrounds();
        if (sp.getBoolean("seeded_neu_v22_sat", false) && existing.length() > 0) {
            boolean renamed = false;
            for (int i = 0; i < existing.length(); i++) {
                JSONObject o = existing.optJSONObject(i);
                if (o != null && o.optLong("id", 0L) == 1001L && "浑南田径场".equals(o.optString("name", ""))) {
                    try {
                        o.put("name", "浑南");
                        renamed = true;
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (renamed) writePlaygrounds(existing);
            return;
        }
        try {
            // 全新卫星图 z=18 精校东大三大操场坐标（中道中心线）
            JSONArray arr = new JSONArray();
            arr.put(makeSpotJson(1001L, "浑南", 41.651258, 123.413925, 0.20, 85.00, 41.00));
            arr.put(makeSpotJson(1002L, "五五", 41.762906, 123.407957, 3.57, 86.00, 40.50));
            arr.put(makeSpotJson(1003L, "五四", 41.765288, 123.417234, 3.72, 87.50, 40.80));
            // 保留用户自定义的额外操场
            for (int i = 0; i < existing.length(); i++) {
                JSONObject o = existing.optJSONObject(i);
                if (o == null) continue;
                long id = o.optLong("id", 0L);
                if (id != 1001L && id != 1002L && id != 1003L) {
                    arr.put(o);
                }
            }
            writePlaygrounds(arr);

            // 若当前选中内置操场则同步更新其坐标
            long targetId = activeSpotId;
            if (targetId != 1001L && targetId != 1002L && targetId != 1003L) targetId = 1001L;
            JSONObject cur = arr.optJSONObject(0);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o != null && o.optLong("id", 0L) == targetId) {
                    cur = o;
                    break;
                }
            }
            curLat = cur.optDouble("lat", 41.651258);
            curLng = cur.optDouble("lng", 123.413925);
            curHeading = cur.optDouble("heading", 0.20);
            curStraight = cur.optDouble("straight", 85.00);
            curRadius = cur.optDouble("radius", 41.00);
            activeSpotId = cur.optLong("id", 1001L);
            hasSavedPlayground = true;
            sp.edit()
                    .putBoolean("seeded_neu_v22_sat", true)
                    .putBoolean(K_HAS_SAVED, true)
                    .putLong(K_ACTIVE_SPOT_ID, activeSpotId)
                    .putString(K_LAT, String.format(Locale.US, "%.6f", curLat))
                    .putString(K_LNG, String.format(Locale.US, "%.6f", curLng))
                    .putString(K_HEADING, String.format(Locale.US, "%.2f", curHeading))
                    .putString(K_STRAIGHT, String.format(Locale.US, "%.2f", curStraight))
                    .putString(K_RADIUS, String.format(Locale.US, "%.2f", curRadius))
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    private JSONObject makeSpotJson(long id, String name, double lat, double lng,
                                    double heading, double straight, double radius) throws Exception {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("time", id);
        o.put("name", name);
        o.put("lat", lat);
        o.put("lng", lng);
        o.put("heading", heading);
        o.put("straight", straight);
        o.put("radius", radius);
        return o;
    }

    private void saveParams() {
        if (sp == null || etDistance == null) return;
        sp.edit()
                .putString(K_LAT, String.format(Locale.US, "%.6f", curLat))
                .putString(K_LNG, String.format(Locale.US, "%.6f", curLng))
                .putString(K_STRAIGHT, String.format(Locale.US, "%.2f", curStraight))
                .putString(K_RADIUS, String.format(Locale.US, "%.2f", curRadius))
                .putString(K_HEADING, String.format(Locale.US, "%.2f", curHeading))
                .putLong(K_ACTIVE_SPOT_ID, activeSpotId)
                .putString(K_SPEED_MS, String.format(Locale.US, "%.4f", curSpeedMs))
                .putString(K_PACE_MIN, etPaceMin.getText().toString().trim())
                .putString(K_PACE_SEC, etPaceSec.getText().toString().trim())
                .putString(K_DIST_KM, etDistance.getText().toString().trim())
                .putBoolean(K_AUTO_JUMP, autoJumpWeb)
                .putBoolean(K_WEB_TRIGGER, webTriggerStart)
                .putBoolean(K_REMEMBER_LOGIN, rememberLogin)
                .putBoolean(K_HAS_SAVED, hasSavedPlayground)
                .putFloat(K_MAP_ZOOM, (float) savedMapZoom)
                .putString(K_MATCH_INFO, lastMatchInfo)
                .apply();
    }

    // ================================================================
    // 首次打开：合并为一页清晰的风险与使用说明（无多道弹窗连环阻塞）
    // ================================================================

    private void showRiskThenGuideDialogs() {
        showRiskThenGuideDialogs(false);
    }

    private void showRiskThenGuideDialogs(boolean requireCountdown) {
        String combinedMsg = "【风控与安全】\n"
                + "• 任何模拟定位或网页注入都无法保证绝对不被检测，风控策略可能随时热更新或静默上报，请合理合规使用并自行评估风险。\n"
                + "• 本应用不读取或上传校园网账号密码，登录态仅保存在本机应用私有目录。\n\n"
                + "【快速上手】\n"
                + "1. 点右上角「设置 → 环境检测」完成定位/通知授权、开启开发者选项「模拟位置信息应用」与电池白名单。\n"
                + "2. 选择操场、配速与距离（点位过滤每区至少保留 2 个摄像头）。\n"
                + "3. 点底部「开始乐跑」后进入乐跑地图页，点网页绿色开始按钮才正式起跑。\n\n"
                + "开源仓库：https://github.com/laih1/NEU-CampusRun";

        if (!requireCountdown) {
            showStyledDialog("使用前须知与快速上手", combinedMsg, "我已知晓，开始使用", null, true, new Runnable() {
                @Override
                public void run() {
                    sp.edit().putBoolean(K_GUIDE_SHOWN, true).apply();
                    if (!hasFineLocation()) requestNeededPermissions();
                }
            });
            return;
        }

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        box.addView(text("使用前须知与快速上手", 17f, C_TEXT, true));

        ScrollView sv = new ScrollView(this);
        TextView tvM = text(combinedMsg, 13.5f, C_SUB, false);
        tvM.setLineSpacing(dp(3), 1f);
        Linkify.addLinks(tvM, Linkify.WEB_URLS);
        tvM.setLinkTextColor(C_MAIN);
        tvM.setMovementMethod(LinkMovementMethod.getInstance());
        sv.addView(tvM);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(MP, WC);
        svLp.topMargin = dp(12);
        svLp.bottomMargin = dp(18);
        box.addView(sv, svLp);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(false).create();
        final Button bPos = chipBtn("请仔细阅读 · 3 秒后可继续", false);
        bPos.setEnabled(false);
        bPos.setTextColor(C_SUB);
        bPos.setBackground(round(C_CHIP, 12f));
        bPos.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                sp.edit().putBoolean(K_GUIDE_SHOWN, true).apply();
                if (!hasFineLocation()) requestNeededPermissions();
            }
        });
        box.addView(bPos, new LinearLayout.LayoutParams(MP, dp(44)));

        final int[] left = new int[]{3};
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || !dlg.isShowing()) return;
                left[0]--;
                if (left[0] <= 0) {
                    bPos.setEnabled(true);
                    bPos.setText("我已知晓，开始使用");
                    bPos.setTypeface(Typeface.DEFAULT_BOLD);
                    bPos.setTextColor(0xFFFFFFFF);
                    bPos.setBackground(ripple(round(C_MAIN, 12f)));
                } else {
                    bPos.setText("请仔细阅读 · " + left[0] + " 秒后可继续");
                    ui.postDelayed(this, 1000L);
                }
            }
        };

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        ui.postDelayed(tick, 1000L);
    }

    // ================================================================
    // 预览与预估完成时间刷新
    // ================================================================

    private void refreshPreview() {
        if (!uiReady) return;
        previewTrack = new TrackPath(curLat, curLng, curHeading, curStraight, curRadius);
        if (trackView != null) trackView.setTrack(previewTrack);
        refreshPresetHighlights();
        updateEtaAndSummary();
    }

    private void refreshPresetHighlights() {
        double secPerKm = curSpeedMs > 0.1 ? (1000.0 / curSpeedMs) : -1;
        stylePresetChip(btnSp1, Math.abs(secPerKm - 450.0) <= 1.5);
        stylePresetChip(btnSp2, Math.abs(secPerKm - 380.0) <= 1.5);
        stylePresetChip(btnSp3, Math.abs(secPerKm - 315.0) <= 1.5);

        double distKm = readD(etDistance, -1.0);
        stylePresetChip(btnDist1, Math.abs(distKm - 1.0) < 0.01);
        stylePresetChip(btnDist2, Math.abs(distKm - 2.0) < 0.01);
        stylePresetChip(btnDist3, Math.abs(distKm - 3.0) < 0.01);
        stylePresetChip(btnDist5, Math.abs(distKm - 5.0) < 0.01);
        stylePresetChip(btnDistFree, distKm >= 0.0 && distKm <= 0.01);
    }

    private void updateEtaAndSummary() {
        double distKm = readD(etDistance, 0.0);
        int secPart = (int) Math.round(readD(etPaceSec, 0));
        boolean secInvalid = secPart < 0 || secPart >= 60;
        boolean paceInvalid = !secInvalid && (curSpeedMs < 0.55 || curSpeedMs > 8.5);
        boolean distInvalid = distKm < 0.0 || distKm > 100.0;

        if (etPaceSec != null) {
            etPaceSec.setBackground(roundStroke(secInvalid ? C_ERR_BG : C_INPUT, 10f, secInvalid ? C_ERR : C_DIV));
        }
        if (etPaceMin != null) {
            etPaceMin.setBackground(roundStroke(paceInvalid ? C_ERR_BG : C_INPUT, 10f, paceInvalid ? C_ERR : C_DIV));
        }
        if (etDistance != null) {
            etDistance.setBackground(roundStroke(distInvalid ? C_ERR_BG : C_INPUT, 10f, distInvalid ? C_ERR : C_DIV));
        }

        String paceStr = (!secInvalid && curSpeedMs > 0.2) ? (MockRunService.pace(curSpeedMs) + "/km") : "--";

        if (tvEta != null) {
            if (secInvalid) {
                tvEta.setText("配速的秒数请填写 0 到 59");
                tvEta.setTextColor(C_ERR);
                tvEta.setBackground(round(C_ERR_BG, 10f));
            } else if (paceInvalid) {
                tvEta.setText("配速建议设置在 2'00\" 到 20'00\" 之间");
                tvEta.setTextColor(C_ERR);
                tvEta.setBackground(round(C_ERR_BG, 10f));
            } else if (distInvalid) {
                tvEta.setText("跑步距离建议填写 0 到 100 km");
                tvEta.setTextColor(C_ERR);
                tvEta.setBackground(round(C_ERR_BG, 10f));
            } else if (distKm > 0.01 && curSpeedMs > 0.2) {
                long durMs = (long) (distKm * 1000.0 / curSpeedMs * 1000.0);
                String endClock = new SimpleDateFormat("HH:mm", Locale.US)
                        .format(new Date(System.currentTimeMillis() + durMs));
                tvEta.setText("预估用时 " + hms(durMs) + " · 预计 " + endClock + " 完成");
                tvEta.setTextColor(C_MAIN_DEEP);
                tvEta.setBackground(round(C_MAIN_BG, 10f));
            } else {
                tvEta.setText("不限距离 · 需手动停止");
                tvEta.setTextColor(C_SUB);
                tvEta.setBackground(round(C_INPUT, 10f));
            }
        }

        if (tvSummary != null) {
            if (MockRunService.running) {
                if (MockRunService.sStandby) {
                    tvSummary.setText("已定位到操场起点 · 等网页点击开始乐跑");
                    tvSummary.setTextColor(C_WARN);
                    tvSummary.setBackground(round(C_WARN_BG, 10f));
                } else {
                    String dStr = MockRunService.sTargetDist > 0.5
                            ? (MockRunService.fmtKm(MockRunService.sDistance) + "/" + MockRunService.fmtKm(MockRunService.sTargetDist) + " km")
                            : (MockRunService.fmtKm(MockRunService.sDistance) + " km");
                    tvSummary.setText(dStr + " · " + MockRunService.pace(MockRunService.sSpeed)
                            + "/km · " + hms(MockRunService.sElapsedMs));
                    tvSummary.setTextColor(C_MAIN_DEEP);
                    tvSummary.setBackground(round(C_MAIN_BG, 10f));
                }
            } else {
                if (!distInvalid && distKm > 0.01 && !secInvalid && !paceInvalid && curSpeedMs > 0.2) {
                    long durMs = (long) (distKm * 1000.0 / curSpeedMs * 1000.0);
                    tvSummary.setText(String.format(Locale.US, "%.2f km · %s · 约 %s",
                            distKm, paceStr, hms(durMs)));
                } else {
                    tvSummary.setText("不限距离 · " + paceStr);
                }
                tvSummary.setTextColor(C_SUB);
                tvSummary.setBackground(round(C_INPUT, 10f));
            }
            if (trackView != null) {
                trackView.setContentDescription("跑道预览：" + tvSummary.getText());
            }
        }
    }

    private double perimeterOf() {
        if (previewTrack != null) {
            double p = previewTrack.perimeter();
            if (p > 50) return p;
        }
        return 400.0;
    }

    // ================================================================
    // 权限与环境菜单
    // ================================================================

    private boolean hasFineLocation() {
        try {
            return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void requestNeededPermissions() {
        ArrayList<String> need = new ArrayList<String>();
        if (!hasFineLocation()) need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != PackageManager.PERMISSION_GRANTED) {
                    need.add("android.permission.POST_NOTIFICATIONS");
                }
            } catch (Throwable ignored) {
            }
        }
        if (need.isEmpty()) return;
        try {
            requestPermissions(need.toArray(new String[need.size()]), REQ_PERM);
        } catch (Throwable ignored) {
        }
    }

    private boolean mockAllowed() {
        try {
            AppOpsManager aom = (AppOpsManager) getSystemService(Context.APP_OPS_SERVICE);
            if (aom == null) return false;
            int mode = Build.VERSION.SDK_INT >= 29
                    ? aom.unsafeCheckOpNoThrow(MOCK_OP, Process.myUid(), getPackageName())
                    : aom.checkOpNoThrow(MOCK_OP, Process.myUid(), getPackageName());
            return mode == AppOpsManager.MODE_ALLOWED;
        } catch (Throwable t) {
            return false;
        }
    }

    private void refreshStatus() {
        boolean locOk = hasFineLocation();
        boolean mockOk = mockAllowed();
        boolean ready = locOk && mockOk;
        if (tvEnvPill != null) {
            boolean hasUpd = pendingUpdateInfo != null;
            if (ready && !hasUpd) {
                tvEnvPill.setText("设置");
                tvEnvPill.setTextColor(C_TEXT);
                tvEnvPill.setBackground(ripple(roundStroke(C_SURFACE, 99f, C_BORDER)));
            } else {
                tvEnvPill.setText(hasUpd && ready ? "● 设置 · 新版" : "● 设置");
                tvEnvPill.setTextColor(C_MAIN_DEEP);
                tvEnvPill.setBackground(ripple(roundStroke(C_MAIN_BG, 99f, C_MAIN_BORDER)));
            }
        }
        refreshUpdateRowUi();
        if (tvSettingsEnvBadge != null) {
            if (ready) {
                tvSettingsEnvBadge.setText("● 已就绪");
                tvSettingsEnvBadge.setTextColor(C_GREEN);
                tvSettingsEnvBadge.setBackground(round(C_GREEN_BG, 99f));
            } else {
                tvSettingsEnvBadge.setText("● 需授权");
                tvSettingsEnvBadge.setTextColor(C_MAIN_DEEP);
                tvSettingsEnvBadge.setBackground(round(C_MAIN_BG, 99f));
            }
        }
        updateEtaAndSummary();
    }

    private void showEnvDialog() {
        String loc = hasFineLocation() ? "定位权限 · 已授予 ✓" : "定位权限 · 未授予，点此授权";
        String mock = mockAllowed() ? "模拟位置应用 · 已授权 ✓" : "模拟位置应用 · 未授权，去开发者选项";
        String[] items = new String[]{
                loc,
                mock,
                "电池优化白名单 · 后台运行必开"
        };
        showStyledListDialog("环境检测", items, new OnListClick() {
            @Override
            public void onPick(int which) {
                if (which == 0) requestNeededPermissions();
                else if (which == 1) openDevSettings();
                else if (which == 2) openBatterySettings();
            }
        });
    }

    private void refreshUpdateRowUi() {
        if (tvCheckUpdateBtn == null) return;
        if (pendingUpdateInfo != null) {
            tvCheckUpdateBtn.setText("发现新版本 v" + pendingUpdateInfo.versionName + " · 点击立即更新");
            tvCheckUpdateBtn.setTextColor(C_MAIN_DEEP);
            tvCheckUpdateBtn.setTypeface(Typeface.DEFAULT_BOLD);
            tvCheckUpdateBtn.setBackground(ripple(roundStroke(C_MAIN_BG, 10f, C_MAIN_BORDER)));
        } else {
            tvCheckUpdateBtn.setText("检查自动更新 · 当前 v" + UpdateManager.getCurrentVersionName(this));
            tvCheckUpdateBtn.setTextColor(C_TEXT);
            tvCheckUpdateBtn.setTypeface(Typeface.DEFAULT);
            tvCheckUpdateBtn.setBackground(ripple(round(C_INPUT, 10f)));
        }
    }

    private void checkForUpdate(final boolean silent) {
        UpdateManager.check(this, silent, new UpdateManager.CheckCallback() {
            @Override
            public void onResult(boolean hasUpdate, UpdateManager.UpdateInfo info, String errorMsg) {
                if (isFinishing()) return;
                if (errorMsg != null) {
                    if (!silent) toast(errorMsg);
                    return;
                }
                if (hasUpdate && info != null) {
                    pendingUpdateInfo = info;
                    refreshStatus();
                    showUpdateDialog(info);
                } else {
                    pendingUpdateInfo = null;
                    refreshStatus();
                    if (!silent) {
                        toast("当前已是最新版本 v" + UpdateManager.getCurrentVersionName(MainActivity.this));
                    }
                }
            }
        });
    }

    private void showUpdateDialog(final UpdateManager.UpdateInfo info) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 22f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        LinearLayout head = hrow();
        head.addView(text("发现新版本 v" + info.versionName, 18f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        TextView badge = text("NEW", 11f, C_MAIN, true);
        badge.setBackground(round(C_MAIN_BG, 99f));
        badge.setPadding(dp(9), dp(3), dp(9), dp(3));
        head.addView(badge);
        box.addView(head);

        TextView curInfo = text("当前版本 v" + UpdateManager.getCurrentVersionName(this), 12f, C_SUB, false);
        curInfo.setPadding(0, dp(4), 0, dp(10));
        box.addView(curInfo);

        ScrollView sv = new ScrollView(this);
        TextView tvNotes = text(info.releaseNotes, 13.5f, C_SUB, false);
        tvNotes.setLineSpacing(dp(3), 1f);
        sv.addView(tvNotes);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(MP, WC);
        svLp.bottomMargin = dp(14);
        box.addView(sv, svLp);

        final TextView tvProg = text("", 12f, C_MAIN_DEEP, true);
        tvProg.setVisibility(View.GONE);
        tvProg.setPadding(0, 0, 0, dp(10));
        box.addView(tvProg);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(true).create();

        // 方式 1：应用内直接下载并拉起安装
        final Button bInApp = chipBtn("应用内下载并安装（推荐）", true);
        bInApp.setBackground(round(C_MAIN, 99f));
        bInApp.setTextSize(14f);
        bInApp.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                bInApp.setEnabled(false);
                bInApp.setText("正在下载安装包…");
                tvProg.setVisibility(View.VISIBLE);
                tvProg.setText("正在连接国内加速镜像…");
                UpdateManager.downloadApkInApp(MainActivity.this, info, new UpdateManager.DownloadCallback() {
                    @Override
                    public void onProgress(int percent, long downloadedBytes, long totalBytes) {
                        if (!dlg.isShowing()) return;
                        String mb = String.format(Locale.US, "%.1f MB", downloadedBytes / (1024.0 * 1024.0));
                        tvProg.setText(percent >= 0 ? ("下载进度 " + percent + "% (" + mb + ")") : ("已下载 " + mb));
                    }

                    @Override
                    public void onComplete(java.io.File apkFile) {
                        if (!dlg.isShowing()) return;
                        tvProg.setText("下载完成，正在拉起系统安装器…");
                        bInApp.setEnabled(true);
                        bInApp.setText("重新安装");
                        boolean ok = UpdateManager.installApk(MainActivity.this, apkFile);
                        if (!ok) {
                            toast("请先允许本应用「安装未知应用」，授权后再次点击安装");
                        }
                    }

                    @Override
                    public void onError(String msg) {
                        if (!dlg.isShowing()) return;
                        tvProg.setTextColor(C_ERR);
                        tvProg.setText("应用内下载失败：" + msg + "，可改用下方浏览器下载");
                        bInApp.setEnabled(true);
                        bInApp.setText("重试应用内下载");
                    }
                });
            }
        });
        box.addView(bInApp, new LinearLayout.LayoutParams(MP, dp(44)));

        // 方式 2：跳转系统浏览器 / 国内镜像下载
        Button bBrowser = chipBtn("浏览器 / 镜像加速下载", false);
        bBrowser.setBackground(ripple(roundStroke(C_INPUT, 99f, C_BORDER)));
        bBrowser.setTextColor(C_TEXT);
        bBrowser.setTypeface(Typeface.DEFAULT_BOLD);
        bBrowser.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                String target = (info.mirrorApkUrl != null && info.mirrorApkUrl.length() > 0)
                        ? info.mirrorApkUrl : info.releasePageUrl;
                UpdateManager.openInBrowser(MainActivity.this, target);
            }
        });
        LinearLayout.LayoutParams brLp = new LinearLayout.LayoutParams(MP, dp(42));
        brLp.topMargin = dp(8);
        box.addView(bBrowser, brLp);

        LinearLayout subRow = hrow();
        subRow.setPadding(0, dp(8), 0, 0);
        Button bIgnore = chipBtn("忽略此版本", false);
        bIgnore.setTextColor(C_SUB);
        bIgnore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UpdateManager.ignoreVersion(MainActivity.this, info.versionName);
                dlg.dismiss();
            }
        });
        Button bLater = chipBtn("稍后再说", false);
        bLater.setTextColor(C_SUB);
        bLater.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        addChips(subRow, bIgnore, bLater);
        box.addView(subRow);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private void refreshRunUi() {
        boolean running = MockRunService.running;
        if (btnStart != null && (running != lastRunState || !runUiInited)) {
            btnStart.setText(running ? "停止模拟" : "开始乐跑");
            btnStart.setBackground(ripple(round(running ? C_ERR : C_MAIN, 99f)));
            btnStart.setTextColor(0xFFFFFFFF);
        }
        if (trackView != null) {
            if (running && !MockRunService.sStandby) {
                double p = perimeterOf();
                if (!lastRunState || !runUiInited) trackView.setAnimating(false);
                trackView.setProgress((float) (MockRunService.sDistance / p), MockRunService.sLapsDone);
            } else if (!runUiInited || lastRunState) {
                trackView.setAnimating(true);
            }
        }
        lastRunState = running;
        runUiInited = true;
    }

    private static String hms(long ms) {
        if (ms < 0) ms = 0;
        long s = ms / 1000L;
        long h = s / 3600L;
        long m = (s % 3600L) / 60L;
        long sec = s % 60L;
        if (h > 0) return String.format(Locale.US, "%d:%02d:%02d", Long.valueOf(h), Long.valueOf(m), Long.valueOf(sec));
        return String.format(Locale.US, "%02d:%02d", Long.valueOf(m), Long.valueOf(sec));
    }

    // ================================================================
    // 启停模拟与内置浏览器
    // ================================================================

    private boolean validateParams() {
        readPaceFromInputs();
        int secPart = (int) Math.round(readD(etPaceSec, 0));
        if (secPart < 0 || secPart >= 60) {
            toast("配速的秒数请填写 0 到 59");
            return false;
        }
        if (curSpeedMs < 0.55 || curSpeedMs > 8.5) {
            toast("配速建议在 2 分到 20 分之间");
            return false;
        }
        double distKm = readD(etDistance, 0.0);
        if (distKm < 0 || distKm > 100.0) {
            toast("跑步距离建议 0 到 100 km");
            return false;
        }
        return true;
    }

    private void startRunAction() {
        if (!hasSavedPlayground || readPlaygrounds().length() == 0) {
            showStyledDialog(
                    "请先设置操场",
                    "当前尚未设置操场位置，请先通过地图选点并自动匹配操场，保存后再开始乐跑。",
                    "去选操场",
                    "取消",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            openMapPicker();
                        }
                    });
            return;
        }
        if (!hasFineLocation()) {
            toast("请先授予定位权限");
            requestNeededPermissions();
            return;
        }
        if (!mockAllowed()) {
            showStyledDialog(
                    "需要模拟位置授权",
                    "请到 设置 → 开发者选项 → 选择模拟位置信息应用，选中校园乐跑助手。",
                    "去设置",
                    "取消",
                    true,
                    new Runnable() {
                        @Override
                        public void run() {
                            openDevSettings();
                        }
                    });
            return;
        }
        if (!validateParams()) return;
        executeStartRun();
    }

    private void executeStartRun() {
        double distKm = Math.max(0.0, readD(etDistance, 0.0));
        boolean standby = webTriggerStart;

        Intent i = new Intent(this, MockRunService.class);
        i.setAction(MockRunService.ACTION_START);
        i.putExtra(MockRunService.EXTRA_LAT, curLat);
        i.putExtra(MockRunService.EXTRA_LNG, curLng);
        i.putExtra(MockRunService.EXTRA_HEADING, curHeading);
        i.putExtra(MockRunService.EXTRA_STRAIGHT, curStraight);
        i.putExtra(MockRunService.EXTRA_RADIUS, curRadius);
        i.putExtra(MockRunService.EXTRA_SPEED, curSpeedMs);
        i.putExtra(MockRunService.EXTRA_TARGET_DIST, distKm * 1000.0);
        i.putExtra(MockRunService.EXTRA_LAPS, 0);
        i.putExtra(MockRunService.EXTRA_START_D, -1.0d);
        i.putExtra(MockRunService.EXTRA_INTERVAL, 1200);
        i.putExtra(MockRunService.EXTRA_JITTER, true);
        i.putExtra(MockRunService.EXTRA_STANDBY, standby);
        saveImmediate();
        try {
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i);
            else startService(i);
        } catch (Throwable t) {
            toast("启动失败：" + t.getMessage());
            return;
        }
        ui.removeCallbacks(poll);
        ui.postDelayed(poll, POLL_MS);
        if (autoJumpWeb) {
            toast(standby ? "已将位置改到操场起点 · 请在网页点击开始乐跑" : "已开始模拟 · 正在打开东大乐跑");
            openNeuBrowser();
        } else {
            toast(standby ? "已将位置改到操场起点" : "已开始后台逆时针模拟跑动");
        }
    }

    private void stopRun() {
        Intent i = new Intent(this, MockRunService.class);
        i.setAction(MockRunService.ACTION_STOP);
        try {
            startService(i);
        } catch (Throwable t) {
            toast("停止失败：" + t.getMessage());
        }
        toast("已停止模拟跑动");
    }

    private void openNeuBrowser() {
        try {
            Intent i = new Intent(this, NeuBrowserActivity.class);
            startActivity(i);
            overridePendingTransition(0, 0);
        } catch (Throwable e) {
            toast("内置浏览器打开失败：" + e.getMessage());
        }
    }

    private void openDevSettings() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    private void openBatterySettings() {
        if (Build.VERSION.SDK_INT < 23) return;
        try {
            Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
            i.setData(Uri.parse("package:" + getPackageName()));
            startActivity(i);
        } catch (Throwable t) {
            try {
                startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
            } catch (Throwable ignored) {
            }
        }
    }

    // ================================================================
    // 地图选点与识别后命名
    // ================================================================

    private void openMapPicker() {
        try {
            Intent i = new Intent(this, MapPickerActivity.class);
            i.putExtra(MapPickerActivity.EXTRA_LAT, curLat);
            i.putExtra(MapPickerActivity.EXTRA_LNG, curLng);
            i.putExtra(MapPickerActivity.EXTRA_HEADING, curHeading);
            i.putExtra(MapPickerActivity.EXTRA_STRAIGHT, curStraight);
            i.putExtra(MapPickerActivity.EXTRA_RADIUS, curRadius);
            i.putExtra(MapPickerActivity.EXTRA_ZOOM, savedMapZoom);
            i.putExtra(MapPickerActivity.EXTRA_HAS_SAVED, hasSavedPlayground);
            startActivityForResult(i, REQ_MAP);
            overridePendingTransition(0, 0);
        } catch (Throwable e) {
            toast("地图页启动失败：" + e.getMessage());
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_MAP || res != RESULT_OK || data == null) return;

        final double lat = data.getDoubleExtra(MapPickerActivity.EXTRA_LAT, Double.NaN);
        final double lng = data.getDoubleExtra(MapPickerActivity.EXTRA_LNG, Double.NaN);
        if (Double.isNaN(lat) || Double.isNaN(lng)
                || Math.abs(lat) > 90 || Math.abs(lng) > 180) {
            return;
        }
        final double heading = TrackPath.mod(data.getDoubleExtra(MapPickerActivity.EXTRA_HEADING, 0), 360.0);
        final double straight = data.getDoubleExtra(MapPickerActivity.EXTRA_STRAIGHT, 84.39);
        final double radius = data.getDoubleExtra(MapPickerActivity.EXTRA_RADIUS, 36.8);
        final double zoom = data.getDoubleExtra(MapPickerActivity.EXTRA_ZOOM, 17.6);
        final String matchInfo = data.getStringExtra(MapPickerActivity.EXTRA_MATCH_INFO);

        double perim = 2.0 * straight + 2.0 * Math.PI * radius;
        String sub = String.format(Locale.US, "周长 %dm · 方向 %.0f°", Math.round(perim), heading);
        if (matchInfo != null && matchInfo.length() > 0) sub += " · " + matchInfo;

        showNameDialog("为新操场命名", sub, "", "例如 浑南田径场，留空使用默认", new OnNameConfirm() {
            @Override
            public void onName(String name) {
                addNamedPlayground(name, lat, lng, heading, straight, radius, zoom, matchInfo);
            }
        });
    }

    private void toast(String s) {
        try {
            Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
        } catch (Throwable ignored) {
        }
    }
}
