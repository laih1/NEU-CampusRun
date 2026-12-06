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
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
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
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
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

    private static final int C_BG = 0xFFFFFFFF;
    private static final int C_SURFACE = 0xFFFFFFFF;
    private static final int C_DIALOG = 0xFFFFFFFF;
    private static final int C_DOCK = 0xFFFFFFFF;
    private static final int C_DIV = 0xFFEDF0F3;
    private static final int C_BORDER = 0xFFE6EAEF;
    private static final int C_INPUT = 0xFFF5F7FA;
    private static final int C_CHIP = 0xFFF2F5F8;
    private static final int C_MAIN = 0xFFEDBA37;
    private static final int C_MAIN_BG = 0xFFFFF5D6;
    private static final int C_ERR_BG = 0xFFFFE5E5;
    private static final int C_TEXT = 0xFF1F242D;
    private static final int C_SUB = 0xFF7A8494;
    private static final int C_WARN = 0xFF0EA5A4;
    private static final int C_ERR = 0xFFFE4A49;
    private static final int[] SPOT_CARD_COLORS = new int[]{0xFF4AD7D1, 0xFFEDBA37, 0xFFFE4A49};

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
    private static final String K_WEB_LITE = "web_lite_mode";
    private static final String K_HAS_SAVED = "has_saved_playground";
    private static final String K_MAP_ZOOM = "map_zoom";
    private static final String K_MATCH_INFO = "last_match_info";
    private static final String K_HISTORY = "saved_playgrounds";
    private static final String K_RF_EXCLUDE = "rf_exclude";
    private static final String K_RF_OFF = "rf_off";
    private static final String K_GUIDE_SHOWN = "first_guide_shown_v21";

    private static final String MOCK_OP = "android:mock_location";

    // ---------------- 控件 ----------------
    private TrackView trackView;
    private TextView tvSummary, tvEnvPill;

    // 操场折叠卡片
    private TextView tvSpotToggle;
    private LinearLayout spotBody, spotListBox;
    private boolean spotExpanded = true;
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

    // 应用设置折叠卡片
    private TextView tvAppToggle, tvAutoJumpBtn, tvWebTriggerBtn, tvWebLiteBtn;
    private LinearLayout appBody;
    private boolean appExpanded = false;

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
    private boolean webLiteMode = false;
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
            showRiskThenGuideDialogs();
        } else if (!hasFineLocation()) {
            requestNeededPermissions();
        }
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
        b.setBackground(accent ? round(C_MAIN, 12f) : round(C_CHIP, 10f));
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(8), dp(9), dp(8), dp(9));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        if (Build.VERSION.SDK_INT >= 21) b.setStateListAnimator(null);
        return b;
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
        TextView tvM = text(message, 13.5f, 0xFF3F4756, false);
        tvM.setLineSpacing(dp(3), 1f);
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

    private void showCountdownDialog(String title, String message, final String posLabel,
                                     final int waitSec, final Runnable onPos) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        box.addView(text(title, 17f, C_ERR, true));

        ScrollView sv = new ScrollView(this);
        TextView tvM = text(message, 13.5f, 0xFF3F4756, false);
        tvM.setLineSpacing(dp(3), 1f);
        sv.addView(tvM);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(MP, WC);
        svLp.topMargin = dp(12);
        svLp.bottomMargin = dp(18);
        box.addView(sv, svLp);

        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(false).create();
        final Button bPos = chipBtn("请仔细阅读 · " + waitSec + " 秒后可确定", false);
        bPos.setEnabled(false);
        bPos.setTextColor(C_SUB);
        bPos.setBackground(round(C_CHIP, 12f));
        bPos.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                if (onPos != null) onPos.run();
            }
        });
        box.addView(bPos, new LinearLayout.LayoutParams(MP, dp(44)));

        final int[] left = new int[]{Math.max(1, waitSec)};
        final Runnable tick = new Runnable() {
            @Override
            public void run() {
                if (!dlg.isShowing()) return;
                left[0]--;
                if (left[0] <= 0) {
                    bPos.setEnabled(true);
                    bPos.setText(posLabel);
                    bPos.setTypeface(Typeface.DEFAULT_BOLD);
                    bPos.setTextColor(0xFFFFFFFF);
                    bPos.setBackground(round(C_MAIN, 12f));
                } else {
                    bPos.setText("请仔细阅读 · " + left[0] + " 秒后可确定");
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
        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackgroundColor(C_BG);

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(C_BG);
        sv.setFillViewport(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(10), dp(16), dp(16));
        sv.addView(content, new ScrollView.LayoutParams(MP, WC));

        // 1. 跑道预览
        trackView = new TrackView(this);
        content.addView(trackView, new LinearLayout.LayoutParams(MP, dp(144)));

        // 2. 数据摘要 + 环境状态胶囊
        LinearLayout topStrip = hrow();
        topStrip.setPadding(dp(2), dp(2), dp(2), dp(4));
        tvSummary = text("2.00 km · 6'30\"/km · 约 13:00", 13f, C_SUB, false);
        topStrip.addView(tvSummary, new LinearLayout.LayoutParams(0, WC, 1f));

        tvEnvPill = text("● 就绪", 12f, C_MAIN, true);
        tvEnvPill.setBackground(round(C_MAIN_BG, 99f));
        tvEnvPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        topStrip.addView(tvEnvPill);
        content.addView(topStrip);

        // 3. 操场位置卡片（仅保留列表选择 + 自动匹配）
        LinearLayout spotCard = card();
        LinearLayout spotHead = hrow();
        spotHead.addView(text("操场位置", 14.5f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        tvSpotToggle = text("收起 ▴", 12f, C_SUB, false);
        spotHead.addView(tvSpotToggle);
        spotCard.addView(spotHead);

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

        spotHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                spotExpanded = !spotExpanded;
                spotBody.setVisibility(spotExpanded ? View.VISIBLE : View.GONE);
                tvSpotToggle.setText(spotExpanded ? "收起 ▴" : "展开 ▾");
            }
        });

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

        setHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setExpanded = !setExpanded;
                setBody.setVisibility(setExpanded ? View.VISIBLE : View.GONE);
                tvSetToggle.setText(setExpanded ? "自动保存 · 收起 ▴" : "展开 ▾");
            }
        });

        // 6. 应用设置卡片（可展开/收起）
        LinearLayout appCard = card();
        LinearLayout appHead = hrow();
        appHead.addView(text("应用设置", 14.5f, C_TEXT, true), new LinearLayout.LayoutParams(0, WC, 1f));
        tvAppToggle = text("展开 ▾", 12f, C_SUB, false);
        appHead.addView(tvAppToggle);
        appCard.addView(appHead);

        appBody = new LinearLayout(this);
        appBody.setOrientation(LinearLayout.VERTICAL);
        appBody.setPadding(0, dp(10), 0, 0);
        appBody.setVisibility(View.GONE);

        // 选项 1：开始乐跑自动跳转网页
        LinearLayout jumpRow = hrow();
        LinearLayout jumpCol = new LinearLayout(this);
        jumpCol.setOrientation(LinearLayout.VERTICAL);
        jumpCol.addView(text("开始乐跑自动跳转网页", 13.5f, C_TEXT, false));
        TextView jumpSub = text("点击底部开始乐跑时自动打开东大乐跑网页", 11.5f, C_SUB, false);
        jumpSub.setPadding(0, dp(2), 0, 0);
        jumpCol.addView(jumpSub);
        jumpRow.addView(jumpCol, new LinearLayout.LayoutParams(0, WC, 1f));
        tvAutoJumpBtn = text("已开启", 12f, C_MAIN, true);
        tvAutoJumpBtn.setBackground(round(C_MAIN_BG, 99f));
        tvAutoJumpBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        jumpRow.addView(tvAutoJumpBtn);
        appBody.addView(jumpRow);

        appBody.addView(divider());

        // 选项 2：网页开始乐跑作为启动项
        LinearLayout trigRow = hrow();
        LinearLayout trigCol = new LinearLayout(this);
        trigCol.setOrientation(LinearLayout.VERTICAL);
        trigCol.addView(text("网页开始乐跑作为起跑触发", 13.5f, C_TEXT, false));
        TextView trigSub = text("开启后先在操场待命，点网页开始乐跑才起跑", 11.5f, C_SUB, false);
        trigSub.setPadding(0, dp(2), 0, 0);
        trigCol.addView(trigSub);
        trigRow.addView(trigCol, new LinearLayout.LayoutParams(0, WC, 1f));
        tvWebTriggerBtn = text("已开启", 12f, C_MAIN, true);
        tvWebTriggerBtn.setBackground(round(C_MAIN_BG, 99f));
        tvWebTriggerBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        trigRow.addView(tvWebTriggerBtn);
        appBody.addView(trigRow);

        appBody.addView(divider());

        // 选项 3：网页流畅模式
        LinearLayout liteRow = hrow();
        LinearLayout liteCol = new LinearLayout(this);
        liteCol.setOrientation(LinearLayout.VERTICAL);
        liteCol.addView(text("网页流畅模式", 13.5f, C_TEXT, false));
        TextView liteSub = text("降低地图渲染倍率并关闭网页动画，减轻卡顿发热", 11.5f, C_SUB, false);
        liteSub.setPadding(0, dp(2), 0, 0);
        liteCol.addView(liteSub);
        liteRow.addView(liteCol, new LinearLayout.LayoutParams(0, WC, 1f));
        tvWebLiteBtn = text("已开启", 12f, C_MAIN, true);
        tvWebLiteBtn.setBackground(round(C_MAIN_BG, 99f));
        tvWebLiteBtn.setPadding(dp(12), dp(6), dp(12), dp(6));
        liteRow.addView(tvWebLiteBtn);
        appBody.addView(liteRow);

        appCard.addView(appBody);
        content.addView(appCard);

        appHead.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                appExpanded = !appExpanded;
                appBody.setVisibility(appExpanded ? View.VISIBLE : View.GONE);
                tvAppToggle.setText(appExpanded ? "收起 ▴" : "展开 ▾");
            }
        });

        outer.addView(sv, new LinearLayout.LayoutParams(MP, 0, 1f));

        // ---- 底部固定两栏 ----
        View dockLine = new View(this);
        dockLine.setBackgroundColor(C_DIV);
        outer.addView(dockLine, new LinearLayout.LayoutParams(MP, dp(1)));

        LinearLayout dock = new LinearLayout(this);
        dock.setOrientation(LinearLayout.VERTICAL);
        dock.setBackgroundColor(C_DOCK);
        dock.setPadding(dp(16), dp(10), dp(16), dp(14));

        btnStart = new Button(this);
        btnStart.setText("开始乐跑");
        btnStart.setAllCaps(false);
        btnStart.setTextSize(16.5f);
        btnStart.setTypeface(Typeface.DEFAULT_BOLD);
        btnStart.setTextColor(0xFFFFFFFF);
        btnStart.setBackground(round(C_MAIN, 14f));
        if (Build.VERSION.SDK_INT >= 21) btnStart.setStateListAnimator(null);
        dock.addView(btnStart, new LinearLayout.LayoutParams(MP, dp(50)));

        btnOpenWeb = new Button(this);
        btnOpenWeb.setText("打开东大乐跑网页");
        btnOpenWeb.setAllCaps(false);
        btnOpenWeb.setTextSize(14f);
        btnOpenWeb.setTypeface(Typeface.DEFAULT_BOLD);
        btnOpenWeb.setTextColor(0xFFFFFFFF);
        btnOpenWeb.setBackground(round(0xFF4AD7D1, 13f));
        if (Build.VERSION.SDK_INT >= 21) btnOpenWeb.setStateListAnimator(null);
        LinearLayout.LayoutParams webLp = new LinearLayout.LayoutParams(MP, dp(44));
        webLp.topMargin = dp(8);
        dock.addView(btnOpenWeb, webLp);

        outer.addView(dock, new LinearLayout.LayoutParams(MP, WC));
        setContentView(outer);
        bindActions();
    }

    private void bindActions() {
        tvEnvPill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEnvDialog();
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

        tvWebLiteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                webLiteMode = !webLiteMode;
                refreshAppSettingsUi();
                saveImmediate();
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
                            "当前尚未启动模拟跑动，是否确定直接打开东大乐跑网址？",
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
            tvAutoJumpBtn.setTextColor(autoJumpWeb ? C_MAIN : C_SUB);
            tvAutoJumpBtn.setBackground(round(autoJumpWeb ? C_MAIN_BG : C_CHIP, 99f));
        }
        if (tvWebTriggerBtn != null) {
            tvWebTriggerBtn.setText(webTriggerStart ? "已开启" : "已关闭");
            tvWebTriggerBtn.setTextColor(webTriggerStart ? C_MAIN : C_SUB);
            tvWebTriggerBtn.setBackground(round(webTriggerStart ? C_MAIN_BG : C_CHIP, 99f));
        }
        if (tvWebLiteBtn != null) {
            tvWebLiteBtn.setText(webLiteMode ? "已开启" : "已关闭");
            tvWebLiteBtn.setTextColor(webLiteMode ? C_MAIN : C_SUB);
            tvWebLiteBtn.setBackground(round(webLiteMode ? C_MAIN_BG : C_CHIP, 99f));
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

        for (int i = 0; i < arr.length(); i++) {
            final int idx = i;
            final JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            long id = o.optLong("id", o.optLong("time", i + 1));
            boolean isActive = (activeSpotId != 0 && id == activeSpotId)
                    || (activeSpotId == 0 && i == 0 && hasSavedPlayground);

            double st = o.optDouble("straight", 84.39);
            double rd = o.optDouble("radius", 36.8);
            double perim = 2.0 * st + 2.0 * Math.PI * rd;
            double hd = o.optDouble("heading", 0);
            String name = o.optString("name", "");
            if (name == null || name.trim().length() == 0) {
                name = "默认操场 " + Math.round(perim) + "m";
            }

            int cardColor = SPOT_CARD_COLORS[i % SPOT_CARD_COLORS.length];
            LinearLayout row = hrow();
            row.setBackground(isActive
                    ? roundStroke(cardColor, 16f, 0xFF1F242D)
                    : round(cardColor, 16f));
            row.setPadding(dp(14), dp(13), dp(14), dp(13));
            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(MP, WC);
            if (i > 0) rLp.topMargin = dp(9);

            LinearLayout infoCol = new LinearLayout(this);
            infoCol.setOrientation(LinearLayout.VERTICAL);
            infoCol.addView(text(name, 15f, 0xFFFFFFFF, true));
            TextView sub = text(String.format(Locale.US, "周长 %dm · 方向 %.0f°", Math.round(perim), hd),
                    11.5f, 0xE6FFFFFF, false);
            sub.setPadding(0, dp(3), 0, 0);
            infoCol.addView(sub);
            row.addView(infoCol, new LinearLayout.LayoutParams(0, WC, 1f));

            TextView dot = text(isActive ? "✓" : "○", 13f, isActive ? cardColor : 0xCCFFFFFF, true);
            if (isActive) {
                dot.setBackground(round(0xFFFFFFFF, 99f));
                dot.setPadding(dp(8), dp(4), dp(8), dp(4));
            } else {
                dot.setPadding(dp(6), dp(4), dp(6), dp(4));
            }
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
        b.setBackground(excluded
                ? roundStroke(C_ERR_BG, 10f, 0xFFFE4A49)
                : round(C_CHIP, 10f));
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
        webLiteMode = sp.getBoolean(K_WEB_LITE, false);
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
        if (BuildFlags.DEV_MODE && sp.getBoolean("seeded_neu_v21", false)) return;
        if (existing.length() > 0 && (BuildFlags.DEV_MODE || sp.getBoolean("seeded_neu_v21", false))) {
            sp.edit().putBoolean("seeded_neu_v21", true).apply();
            return;
        }
        try {
            JSONArray arr = new JSONArray();
            arr.put(makeSpotJson(1001L, "浑南田径场", 41.651436, 123.413828, 3.00, 84.39, 36.80));
            arr.put(makeSpotJson(1002L, "五五", 41.762865, 123.408033, 3.00, 88.70, 43.56));
            arr.put(makeSpotJson(1003L, "五四", 41.765308, 123.417269, 3.00, 88.70, 43.56));
            writePlaygrounds(arr);
            curLat = 41.651436;
            curLng = 123.413828;
            curHeading = 3.00;
            curStraight = 84.39;
            curRadius = 36.80;
            activeSpotId = 1001L;
            hasSavedPlayground = true;
            sp.edit()
                    .putBoolean("seeded_neu_v21", true)
                    .putBoolean(K_HAS_SAVED, true)
                    .putLong(K_ACTIVE_SPOT_ID, activeSpotId)
                    .putString(K_LAT, "41.651436")
                    .putString(K_LNG, "123.413828")
                    .putString(K_HEADING, "3")
                    .putString(K_STRAIGHT, "84.39")
                    .putString(K_RADIUS, "36.80")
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
                .putString(K_HEADING, String.format(Locale.US, "%.0f", curHeading))
                .putLong(K_ACTIVE_SPOT_ID, activeSpotId)
                .putString(K_SPEED_MS, String.format(Locale.US, "%.4f", curSpeedMs))
                .putString(K_PACE_MIN, etPaceMin.getText().toString().trim())
                .putString(K_PACE_SEC, etPaceSec.getText().toString().trim())
                .putString(K_DIST_KM, etDistance.getText().toString().trim())
                .putBoolean(K_AUTO_JUMP, autoJumpWeb)
                .putBoolean(K_WEB_TRIGGER, webTriggerStart)
                .putBoolean(K_WEB_LITE, webLiteMode)
                .putBoolean(K_HAS_SAVED, hasSavedPlayground)
                .putFloat(K_MAP_ZOOM, (float) savedMapZoom)
                .putString(K_MATCH_INFO, lastMatchInfo)
                .apply();
    }

    // ================================================================
    // 首次打开：先提示风险，再提示新版使用教程
    // ================================================================

    private void showRiskThenGuideDialogs() {
        String detectRiskMsg = "1. 没有任何模拟定位或网页注入方案能够保证绝对不被检测。\n\n"
                + "2. 目标网页代码部署在学校服务器上，随时可能热更新前端或服务端风控策略，例如检测定位与接口重写、异常配速、短时间跨校区、后续接入传感器校验等。\n\n"
                + "3. 即使触发风控或环境检测，也可能以静默上报方式记录而不会在页面上弹窗报错。\n\n"
                + "4. 请勿将本工具视为绝对安全的方案，务必遵守学校规章制度，一切使用后果由本人自行承担。";

        showCountdownDialog("检测与风控重要提示", detectRiskMsg, "我已知晓风险，继续", 3, new Runnable() {
            @Override
            public void run() {
                String riskMsg = "1. 本应用仅限学习研究与测试用途，请遵守学校相关规章制度，合理合规使用，因违规使用造成的一切后果由本人自行承担。\n\n"
                        + "2. 隐私说明：本应用不会读取、记录或上传你的校园网账号与密码，网页登录态仅由系统浏览器保存在本机应用私有目录并已禁用系统备份。\n\n"
                        + "3. 点位过滤说明：每个跑区请至少保留 2 个可用摄像头点位，否则系统会判定不在跑区内。\n\n"
                        + "4. 开源仓库与最新版获取：https://github.com/laih1/NEU-CampusRun";

                showStyledDialog("安全与隐私说明", riskMsg, "我已知晓，查看教程", null, false, new Runnable() {
                    @Override
                    public void run() {
                        showNewVersionGuideDialog();
                    }
                });
            }
        });
    }

    private void showNewVersionGuideDialog() {
        String guideMsg = "1. 点右上角状态胶囊，授予定位与通知权限，在开发者选项中把本应用设为模拟位置信息应用，并开启电池优化白名单以保证后台运行。\n\n"
                + "2. 在操场位置中直接点选内置的浑南田径场、五五或五四操场，每次开跑会自动随机起跑点与 1 到 4 道次。\n\n"
                + "3. 在首页点位过滤按浑南、五四、五五勾选要排除的摄像头，在跑步设置调好配速与跑步距离，所有修改自动保存。\n\n"
                + "4. 点底部开始乐跑会自动进入东大乐跑网页并在操场原地待命，点击网页内绿色开始乐跑按钮才正式逆时针开跑，后台跑完后会自动发通知提醒。\n\n"
                + "5. 首次使用提示：打开网址完成登录后，请先点左上角返回首页再重新进入。";

        showStyledDialog("新版使用教程", guideMsg, "开始使用", null, false, new Runnable() {
            @Override
            public void run() {
                sp.edit().putBoolean(K_GUIDE_SHOWN, true).apply();
                if (!hasFineLocation()) requestNeededPermissions();
            }
        });
    }

    // ================================================================
    // 预览与预估完成时间刷新
    // ================================================================

    private void refreshPreview() {
        if (!uiReady) return;
        previewTrack = new TrackPath(curLat, curLng, curHeading, curStraight, curRadius);
        if (trackView != null) trackView.setTrack(previewTrack);
        updateEtaAndSummary();
    }

    private void updateEtaAndSummary() {
        double distKm = Math.max(0.0, readD(etDistance, 0.0));
        String paceStr = curSpeedMs > 0.2 ? (MockRunService.pace(curSpeedMs) + "/km") : "--";

        if (tvEta != null) {
            if (distKm > 0.01 && curSpeedMs > 0.2) {
                long durMs = (long) (distKm * 1000.0 / curSpeedMs * 1000.0);
                String endClock = new SimpleDateFormat("HH:mm", Locale.US)
                        .format(new Date(System.currentTimeMillis() + durMs));
                tvEta.setText("预估用时 " + hms(durMs) + " · 预计 " + endClock + " 完成");
                tvEta.setTextColor(C_MAIN);
            } else if (curSpeedMs <= 0.2) {
                tvEta.setText("请输入有效配速");
                tvEta.setTextColor(C_WARN);
            } else {
                tvEta.setText("不限距离 · 需手动停止");
                tvEta.setTextColor(C_SUB);
            }
        }

        if (tvSummary != null) {
            if (MockRunService.running) {
                if (MockRunService.sStandby) {
                    tvSummary.setText("已定位到操场起点 · 等网页点击开始乐跑");
                    tvSummary.setTextColor(C_WARN);
                } else {
                    String dStr = MockRunService.sTargetDist > 0.5
                            ? (MockRunService.fmtKm(MockRunService.sDistance) + "/" + MockRunService.fmtKm(MockRunService.sTargetDist) + " km")
                            : (MockRunService.fmtKm(MockRunService.sDistance) + " km");
                    tvSummary.setText(dStr + " · " + MockRunService.pace(MockRunService.sSpeed)
                            + "/km · " + hms(MockRunService.sElapsedMs));
                    tvSummary.setTextColor(C_MAIN);
                }
            } else {
                if (distKm > 0.01 && curSpeedMs > 0.2) {
                    long durMs = (long) (distKm * 1000.0 / curSpeedMs * 1000.0);
                    tvSummary.setText(String.format(Locale.US, "%.2f km · %s · 约 %s",
                            distKm, paceStr, hms(durMs)));
                } else {
                    tvSummary.setText("不限距离 · " + paceStr);
                }
                tvSummary.setTextColor(C_SUB);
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
        if (tvEnvPill == null) return;
        boolean locOk = hasFineLocation();
        boolean mockOk = mockAllowed();
        if (locOk && mockOk) {
            tvEnvPill.setText("● 就绪");
            tvEnvPill.setTextColor(0xFFB47B00);
            tvEnvPill.setBackground(round(C_MAIN_BG, 99f));
        } else {
            tvEnvPill.setText("● 需设置");
            tvEnvPill.setTextColor(0xFF0E7490);
            tvEnvPill.setBackground(round(0xFFE6FAF9, 99f));
        }
        updateEtaAndSummary();
    }

    private void showEnvDialog() {
        String loc = hasFineLocation() ? "定位权限 · 已授予 ✓" : "定位权限 · 未授予，点此授权";
        String mock = mockAllowed() ? "模拟位置应用 · 已授权 ✓" : "模拟位置应用 · 未授权，去开发者选项";
        String[] items = new String[]{
                loc,
                mock,
                "电池优化白名单 · 后台运行必开",
                "查看使用教程与安全提示",
                "开源仓库与更新 · GitHub"
        };
        showStyledListDialog("环境与帮助", items, new OnListClick() {
            @Override
            public void onPick(int which) {
                if (which == 0) requestNeededPermissions();
                else if (which == 1) openDevSettings();
                else if (which == 2) openBatterySettings();
                else if (which == 3) showRiskThenGuideDialogs();
                else if (which == 4) {
                    try {
                        startActivity(new Intent(Intent.ACTION_VIEW,
                                Uri.parse("https://github.com/laih1/NEU-CampusRun/releases")));
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    private void refreshRunUi() {
        boolean running = MockRunService.running;
        if (btnStart != null && (running != lastRunState || !runUiInited)) {
            btnStart.setText(running ? "停止模拟跑动" : "开始乐跑");
            btnStart.setBackground(round(running ? C_ERR : C_MAIN, 14f));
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

        // 首次点击开始乐跑时统一询问：自动跳转网页 / 网页起跑触发 / 网页流畅模式，后续可在应用设置里修改
        if (!sp.getBoolean(K_ASKED_START_SETUP, false)) {
            showFirstStartSetupDialog();
            return;
        }
        executeStartRun();
    }

    private void showFirstStartSetupDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(roundStroke(C_DIALOG, 20f, C_BORDER));
        box.setPadding(dp(20), dp(20), dp(20), dp(16));

        box.addView(text("首次启动偏好设置", 17f, C_TEXT, true));
        TextView sub = text("可按需勾选，后续随时在首页应用设置中修改", 12f, C_SUB, false);
        sub.setPadding(0, dp(4), 0, dp(12));
        box.addView(sub);

        final boolean[] selJump = new boolean[]{autoJumpWeb};
        final boolean[] selTrig = new boolean[]{webTriggerStart};
        final boolean[] selLite = new boolean[]{webLiteMode};

        box.addView(makeDialogToggleRow("开始乐跑自动跳转网页",
                "点击开始乐跑后自动打开东大乐跑网页", selJump));
        box.addView(makeDialogToggleRow("网页开始乐跑作为起跑触发",
                "开启时先在操场待命，点网页绿色开始乐跑才起跑；关闭则直接移动", selTrig));
        box.addView(makeDialogToggleRow("网页流畅模式",
                "降低地图渲染倍率并关闭网页动画，减轻卡顿发热", selLite));

        LinearLayout btnRow = hrow();
        btnRow.setPadding(0, dp(14), 0, 0);
        final AlertDialog dlg = new AlertDialog.Builder(this).setView(box).setCancelable(true).create();

        Button bCancel = chipBtn("取消", false);
        bCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
            }
        });
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        nLp.rightMargin = dp(10);
        btnRow.addView(bCancel, nLp);

        Button bGo = chipBtn("确认并开始", true);
        bGo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dlg.dismiss();
                autoJumpWeb = selJump[0];
                webTriggerStart = selTrig[0];
                webLiteMode = selLite[0];
                sp.edit().putBoolean(K_ASKED_START_SETUP, true).apply();
                refreshAppSettingsUi();
                saveImmediate();
                executeStartRun();
            }
        });
        btnRow.addView(bGo, new LinearLayout.LayoutParams(0, dp(42), 1f));
        box.addView(btnRow);

        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
    }

    private LinearLayout makeDialogToggleRow(String title, String desc, final boolean[] state) {
        LinearLayout row = hrow();
        row.setBackground(round(C_INPUT, 12f));
        row.setPadding(dp(12), dp(10), dp(10), dp(10));
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(MP, WC);
        rLp.topMargin = dp(8);
        row.setLayoutParams(rLp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(text(title, 13.5f, C_TEXT, true));
        TextView d = text(desc, 11.5f, C_SUB, false);
        d.setPadding(0, dp(2), dp(8), 0);
        col.addView(d);
        row.addView(col, new LinearLayout.LayoutParams(0, WC, 1f));

        final TextView pill = text(state[0] ? "已开启" : "已关闭", 11.5f, state[0] ? C_MAIN : C_SUB, true);
        pill.setBackground(round(state[0] ? C_MAIN_BG : C_CHIP, 99f));
        pill.setPadding(dp(10), dp(5), dp(10), dp(5));
        row.addView(pill);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                state[0] = !state[0];
                pill.setText(state[0] ? "已开启" : "已关闭");
                pill.setTextColor(state[0] ? C_MAIN : C_SUB);
                pill.setBackground(round(state[0] ? C_MAIN_BG : C_CHIP, 99f));
            }
        });
        return row;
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
