package com.yg.campusrun;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.location.Criteria;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.Random;

/**
 * 前台服务：按田径场几何模型持续向系统注入模拟定位（mock provider）。
 * 需要本 App 在「开发者选项 → 选择模拟位置信息应用」中被选中。
 */
public class MockRunService extends Service {

    public static final String TAG = "CampusRun";

    public static final String EXTRA_LAT = "lat";
    public static final String EXTRA_LNG = "lng";
    public static final String EXTRA_HEADING = "heading";
    public static final String EXTRA_STRAIGHT = "straight";
    public static final String EXTRA_RADIUS = "radius";
    public static final String EXTRA_SPEED = "speed";           // m/s
    public static final String EXTRA_LAPS = "laps";             // 0 = 不限
    public static final String EXTRA_TARGET_DIST = "targetDist";// 目标距离（米），<=0 不限
    public static final String EXTRA_START_D = "startD";        // 起始累计距离
    public static final String EXTRA_INTERVAL = "interval";     // ms
    public static final String EXTRA_JITTER = "jitter";
    public static final String EXTRA_STANDBY = "standby";       // true=原地待命，等网页点击开始乐跑
    public static final String EXTRA_RESET = "reset";           // true=清空暂停进度，下次从起点重新跑
    public static final String EXTRA_DELTA_M = "deltaM";        // 增加目标距离（米）

    public static final String ACTION_START = "com.yg.campusrun.START";
    public static final String ACTION_BEGIN_MOVE = "com.yg.campusrun.BEGIN_MOVE";
    public static final String ACTION_PAUSE = "com.yg.campusrun.PAUSE";
    public static final String ACTION_ADD_DIST = "com.yg.campusrun.ADD_DIST";
    public static final String ACTION_CHECKIN_START = "com.yg.campusrun.CHECKIN_START";
    public static final String ACTION_CHECKIN_END = "com.yg.campusrun.CHECKIN_END";
    public static final String ACTION_STOP = "com.yg.campusrun.STOP";

    // ---- 供 UI 读取的运行快照 ----
    public static volatile boolean running = false;
    public static volatile boolean sStandby = false;
    public static volatile boolean sGoalReached = false;
    public static volatile boolean sCheckIn = false;
    public static volatile double sDistance = 0;
    public static volatile double sTargetDist = 0;
    public static volatile long sElapsedMs = 0;
    public static volatile double sSpeed = 0;
    public static volatile double sLat = 0, sLng = 0;
    public static volatile int sLapsDone = 0;
    public static volatile String sError = null;
    public static volatile double sSavedDist = 0;
    public static volatile long sSavedElapsedMs = 0;
    private static volatile String sSavedSpotKey = "";
    private String curSpotKey = "";

    private static final int NOTI_ID = 0x5C0D;
    private static final int DONE_NOTI_ID = 0x5C0E;
    private static final String CHANNEL = "run";
    private static final String CHANNEL_DONE = "run_done";

    private HandlerThread workerThread;
    private Handler handler;
    private Handler mainHandler;
    private LocationManager lm;
    private PowerManager.WakeLock wakeLock;
    private final Random rnd = new Random();

    private TrackPath track;
    private double distance = 0;
    private double targetDist = 0; // 米，<=0 不限
    private double baseSpeed = 2.5;
    private int laps = 0;
    private long intervalMs = 1000;
    private boolean jitter = true;
    private long t0 = 0;
    private long lastTick = 0;
    private double drift = 0;
    private double longDrift = 0;
    private double paceWalk = 0;
    private double multipathOffset = 0;
    private int multipathTicksLeft = 0;
    private double swayPhase = 0;
    private double apexCutDepth = 0.65;
    private double altitude = 42.0;
    private double altitudeTarget = 42.0;
    private double startOffset = 0;
    private double laneOffset = 0;
    private double pacePhase = 0;
    private double paceWaveLen = 260.0;
    private double paceBias = 1.0;
    private static volatile double sSavedStartOffset = 0;
    private static volatile double sSavedLaneOffset = 0;
    private long lastNoti = 0;
    private long lastStandbyPush = 0;
    private int pushTickCount = 0;
    private float prevBearing = 0f;
    private boolean providersReady = false;
    private LocationListener realLocListener = null;
    private volatile double realLat = 0, realLng = 0;
    private volatile boolean hasRealLoc = false;
    private boolean blendActive = false;
    private double blendFromLat = 0, blendFromLng = 0, blendStartD = 0;
    private final double[] tmpLocal = new double[2];
    private final double[] tmpAhead = new double[2];

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            try {
                step();
            } catch (Throwable e) {
                Log.e(TAG, "step failed", e);
                sError = String.valueOf(e.getMessage());
            }
            if (running) {
                // 模拟真实 GPS 非等间隔回调（基准 ±22%）
                long nextDelay = intervalMs;
                if (jitter && !sStandby && !sCheckIn) {
                    long spread = Math.max(120L, (long) (intervalMs * 0.22));
                    nextDelay = Math.max(650L, intervalMs - spread + rnd.nextInt((int) (spread * 2 + 1)));
                }
                handler.postDelayed(this, nextDelay);
            }
        }
    };

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        mainHandler = new Handler(Looper.getMainLooper());
        workerThread = new HandlerThread("CampusRunMockWorker");
        workerThread.start();
        handler = new Handler(workerThread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_NOT_STICKY;
        String act = intent.getAction();
        if (ACTION_STOP.equals(act)) {
            boolean reset = intent.getBooleanExtra(EXTRA_RESET, false);
            if (reset) {
                sSavedDist = 0;
                sSavedElapsedMs = 0;
                sSavedSpotKey = "";
            } else if (running && distance > 0.5) {
                sSavedDist = distance;
                sSavedElapsedMs = sElapsedMs;
                sSavedSpotKey = curSpotKey;
            }
            stopRun(reset ? "已结束模拟跑动" : "已停止模拟跑动", false);
            return START_NOT_STICKY;
        }
        if (ACTION_PAUSE.equals(act)) {
            if (running && !sStandby) {
                sStandby = true;
                sSpeed = 0;
                sSavedDist = distance;
                sSavedElapsedMs = sElapsedMs;
                sSavedSpotKey = curSpotKey;
                updateNotification("已暂停模拟 · 原地保持定位");
            }
            return START_STICKY;
        }
        if (ACTION_ADD_DIST.equals(act)) {
            if (running) {
                double delta = intent.getDoubleExtra(EXTRA_DELTA_M, 500.0);
                if (delta > 0) {
                    if (targetDist <= 0.5) targetDist = distance + delta;
                    else targetDist += delta;
                    sTargetDist = targetDist;
                    if (sGoalReached) {
                        sGoalReached = false;
                        sStandby = false;
                        long now = SystemClock.elapsedRealtime();
                        t0 = now - sElapsedMs;
                        lastTick = now;
                        lastStandbyPush = 0;
                    }
                    updateNotification("目标已增加 · 新目标 " + fmtKm(targetDist) + " km");
                }
            }
            return START_STICKY;
        }
        if (ACTION_CHECKIN_START.equals(act)) {
            if (running && !sCheckIn) {
                sCheckIn = true;
                sStandby = true;
                sSpeed = 0;
                hasRealLoc = false;
                sSavedDist = distance;
                sSavedElapsedMs = sElapsedMs;
                sSavedSpotKey = curSpotKey;
                releaseProviders();
                startRealGpsCapture();
                updateNotification("真实定位打卡中 · 扫脸完成后点结束打卡");
            }
            return START_STICKY;
        }
        if (ACTION_CHECKIN_END.equals(act)) {
            if (running && sCheckIn) {
                captureLastKnownRealGps();
                stopRealGpsCapture();
                sCheckIn = false;
                sGoalReached = false;
                if (hasRealLoc && track != null) {
                    double P = track.perimeter();
                    double[] nearest = findNearestTrackDist(realLat, realLng);
                    if (nearest[1] < 0.000025) {
                        double newOff = (nearest[0] - distance) % P;
                        if (newOff < 0) newOff += P;
                        startOffset = newOff;
                        sSavedStartOffset = startOffset;
                        blendActive = true;
                        blendFromLat = realLat;
                        blendFromLng = realLng;
                        blendStartD = distance;
                    }
                }
                if (prepareProviders()) {
                    sStandby = false;
                    long now = SystemClock.elapsedRealtime();
                    t0 = now - sElapsedMs;
                    lastTick = now;
                    lastStandbyPush = 0;
                    lastNoti = 0;
                    inject(distance, 0);
                    updateNotification("打卡结束 · 已从真实位置继续跑动");
                }
            }
            return START_STICKY;
        }
        if (ACTION_BEGIN_MOVE.equals(act)) {
            if (running && sStandby && !sCheckIn) {
                sStandby = false;
                sGoalReached = false;
                long now = SystemClock.elapsedRealtime();
                t0 = now - sElapsedMs;
                lastTick = now;
                lastNoti = 0;
                updateNotification("模拟跑动中");
            }
            return START_STICKY;
        }
        startForegroundCompat("准备中…");

        double lat = intent.getDoubleExtra(EXTRA_LAT, 0);
        double lng = intent.getDoubleExtra(EXTRA_LNG, 0);
        double heading = intent.getDoubleExtra(EXTRA_HEADING, 0);
        double straight = intent.getDoubleExtra(EXTRA_STRAIGHT, 84.39);
        double radius = intent.getDoubleExtra(EXTRA_RADIUS, 36.8);
        baseSpeed = intent.getDoubleExtra(EXTRA_SPEED, 2.5);
        laps = intent.getIntExtra(EXTRA_LAPS, 0);
        targetDist = Math.max(0.0, intent.getDoubleExtra(EXTRA_TARGET_DIST, 0.0));
        intervalMs = Math.max(200, intent.getIntExtra(EXTRA_INTERVAL, 1000));
        jitter = intent.getBooleanExtra(EXTRA_JITTER, true);
        double reqStartD = intent.getDoubleExtra(EXTRA_START_D, -1.0);
        sStandby = intent.getBooleanExtra(EXTRA_STANDBY, false);
        sGoalReached = false;
        sCheckIn = false;
        blendActive = false;
        stopRealGpsCapture();

        curSpotKey = String.format(java.util.Locale.US, "%.5f,%.5f,%.1f,%.1f,%.1f",
                Double.valueOf(lat), Double.valueOf(lng), Double.valueOf(heading),
                Double.valueOf(straight), Double.valueOf(radius));
        track = new TrackPath(lat, lng, heading, straight, radius);
        if (reqStartD < 0 && sSavedDist > 0.5 && curSpotKey.equals(sSavedSpotKey)
                && (targetDist <= 0.5 || sSavedDist < targetDist - 1.0)) {
            distance = sSavedDist;
            sElapsedMs = sSavedElapsedMs;
            startOffset = sSavedStartOffset;
            laneOffset = sSavedLaneOffset;
        } else {
            distance = Math.max(0.0, reqStartD);
            sElapsedMs = 0;
            // 在 8 道标准塑胶跑道（宽约 9.7m）中间道次随机选择道次偏移（-2.0m ~ +2.0m）
            laneOffset = (rnd.nextDouble() - 0.5) * 4.0;
            track.radius = radius + laneOffset;
            track.bakeToWaypoints(96);
            startOffset = rnd.nextDouble() * track.perimeter();
            sSavedStartOffset = startOffset;
            sSavedLaneOffset = laneOffset;
        }
        pacePhase = rnd.nextDouble() * 2.0 * Math.PI;
        paceWaveLen = 190.0 + rnd.nextDouble() * 150.0;
        paceBias = 0.97 + rnd.nextDouble() * 0.06;
        swayPhase = rnd.nextDouble() * 2.0 * Math.PI;
        apexCutDepth = 0.45 + rnd.nextDouble() * 0.40;
        track.radius = radius + laneOffset;
        if (!track.hasWaypoints()) {
            track.bakeToWaypoints(96);
        }
        sError = null;
        sDistance = distance;
        sTargetDist = targetDist;
        sLapsDone = (int) Math.floor(distance / track.perimeter());
        prevBearing = 0f;
        drift = 0;
        longDrift = 0;
        paceWalk = 0;
        multipathOffset = 0;
        multipathTicksLeft = 0;

        if (!prepareProviders()) {
            stopRun("未能注册模拟位置，请把本 App 设为模拟位置信息应用", false);
            return START_NOT_STICKY;
        }

        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "CampusRun::run");
            wakeLock.setReferenceCounted(false);
            try {
                wakeLock.acquire(6 * 60 * 60 * 1000L);
            } catch (Throwable ignored) {
            }
        }

        running = true;
        long now = SystemClock.elapsedRealtime();
        t0 = now - sElapsedMs;
        lastTick = now;
        handler.removeCallbacks(tick);
        handler.post(tick);
        updateNotification(sStandby
                ? (distance > 0.5 ? "已在暂停位置待命" : "已定位到操场起点 · 等待开始乐跑")
                : "模拟跑动中");
        return START_STICKY;
    }

    private void step() {
        long now = SystemClock.elapsedRealtime();
        double dt = (now - lastTick) / 1000.0;
        if (dt <= 0) dt = intervalMs / 1000.0;
        if (dt > 5.0) dt = 5.0;
        lastTick = now;

        if (sCheckIn) {
            sSpeed = 0;
            return;
        }
        if (sStandby) {
            sSpeed = 0;
            if (lastStandbyPush == 0 || now - lastStandbyPush >= 3000L) {
                lastStandbyPush = now;
                inject(distance, 0);
            }
            return;
        }
        lastStandbyPush = 0;

        sElapsedMs = now - t0;

        double P = track.perimeter();
        double v = instantSpeed(distance);
        distance += v * dt;
        sDistance = distance;
        sSpeed = v;
        sLapsDone = (int) Math.floor(distance / P);

        if (targetDist > 0.5 && distance >= targetDist) {
            distance = targetDist;
            sDistance = distance;
            sLapsDone = (int) Math.floor(distance / P);
            sGoalReached = true;
            sStandby = true;
            sSpeed = 0;
            lastStandbyPush = now;
            inject(distance, 0);
            String doneMsg = "已完成目标距离 " + fmtKm(targetDist) + " km · 已锁定在终点位置，请回网页点击结束跑步";
            sendCompletionNotification(doneMsg);
            updateNotification("目标已达标 · 已锁定在终点位置");
            postToast(doneMsg);
            return;
        }
        if (targetDist <= 0.5 && laps > 0 && distance >= laps * P) {
            distance = laps * P;
            sDistance = distance;
            sLapsDone = laps;
            sGoalReached = true;
            sStandby = true;
            sSpeed = 0;
            lastStandbyPush = now;
            inject(distance, 0);
            String doneMsg = "已完成 " + laps + " 圈 · 已锁定在终点位置，请回网页点击结束跑步";
            sendCompletionNotification(doneMsg);
            updateNotification("目标已达标 · 已锁定在终点位置");
            postToast(doneMsg);
            return;
        }

        inject(distance, v);

        if (now - lastNoti > 3500) {
            lastNoti = now;
            String distStr = targetDist > 0.5
                    ? (fmtKm(distance) + "/" + fmtKm(targetDist) + " km")
                    : (fmtKm(distance) + " km");
            updateNotification("已跑 " + distStr + " · 配速 " + pace(v) + "/km");
        }
    }

    /** 带生理性起伏 + 随机游走的瞬时速度（m/s），每次开跑相位与周期独立随机。 */
    private double instantSpeed(double d) {
        double cycle = 2 * Math.PI * d / paceWaveLen + pacePhase;
        double wave = 1.0 + 0.075 * Math.sin(cycle) + 0.032 * Math.sin(2.4 * cycle + 1.1);
        // 一阶自回归随机游走：模拟真实跑步中偶发几秒的轻微提速/放缓
        paceWalk = paceWalk * 0.88 + rnd.nextGaussian() * 0.028;
        if (paceWalk > 0.11) paceWalk = 0.11;
        if (paceWalk < -0.11) paceWalk = -0.11;
        double noise = 1.0 + (rnd.nextDouble() - 0.5) * 0.07;
        double cf = track.curveFactor(d + startOffset);
        double curve = 1.0 - 0.055 * cf;
        double warm = d < 35 ? 0.68 + 0.32 * (d / 35.0) : 1.0;
        double v = baseSpeed * paceBias * (wave + paceWalk) * noise * curve * warm;
        if (v < 0.55) v = 0.55;
        if (v > 8.5) v = 8.5;
        return v;
    }

    private void inject(double d, double v) {
        double posD = d + startOffset;
        double longNoise = 0;
        if (jitter && v > 0.05) {
            // 纵向（沿切线）GPS 测距抖动，仅作用于瞬时上报点，不影响真实累计距离
            longDrift = longDrift * 0.72 + rnd.nextGaussian() * 0.42;
            if (longDrift > 1.05) longDrift = 1.05;
            if (longDrift < -1.05) longDrift = -1.05;
            longNoise = longDrift + rnd.nextGaussian() * 0.28;
            if (longNoise > 1.25) longNoise = 1.25;
            if (longNoise < -1.25) longNoise = -1.25;
        }

        double renderD = posD + longNoise;
        track.localAt(renderD, tmpLocal);
        track.localAt(renderD + 1.2, tmpAhead);
        double tx = tmpAhead[0] - tmpLocal[0], ty = tmpAhead[1] - tmpLocal[1];
        double tl = Math.hypot(tx, ty);
        // 逆时针跑道外法向（右手坐标系：x=北 y=东，逆时针切线左转 90° 为内侧，右转为外侧）
        double nx = 0, ny = 0;
        if (tl > 1e-6) {
            nx = -ty / tl;
            ny = tx / tl;
        }

        double off = 0;
        if (jitter && v > 0.05) {
            // 1. 慢速相关横向游走（OU 过程，模拟跑者不沿严格直线跑 + GPS 漂移）
            drift = drift * 0.86 + rnd.nextGaussian() * 0.34;
            if (drift > 1.35) drift = 1.35;
            if (drift < -1.35) drift = -1.35;

            // 2. 中频人体自然左右微摆（周期约 22m & 47m）
            double sway = 0.26 * Math.sin(2.0 * Math.PI * d / 23.0 + swayPhase)
                    + 0.18 * Math.sin(2.0 * Math.PI * d / 47.0 + swayPhase * 1.7);

            // 3. 弯心切内道习惯（向跑道内侧偏移 0.45~0.85m）
            double apexCut = -apexCutDepth * track.curveFactor(posD);

            // 4. 偶发多径小毛刺（每 ~30 秒出现 2~4 秒轻微 GPS 信号偏离再收敛）
            if (multipathTicksLeft > 0) {
                multipathTicksLeft--;
                if (multipathTicksLeft == 0) multipathOffset *= 0.4;
            } else {
                multipathOffset *= 0.6;
                if (rnd.nextDouble() < 0.035) {
                    multipathTicksLeft = 2 + rnd.nextInt(3);
                    multipathOffset = (rnd.nextBoolean() ? 1.0 : -1.0) * (0.9 + rnd.nextDouble() * 0.9);
                }
            }

            // 5. 瞬时 GPS 测量高斯误差
            double meas = rnd.nextGaussian() * 0.55;

            off = drift + sway + apexCut + multipathOffset + meas;
            // 硬边界钳制，保证加上 laneOffset 后仍安全留在塑胶跑道宽度内
            if (off > 2.4) off = 2.4;
            if (off < -2.4) off = -2.4;
        }

        double[] geo = track.localToGeo(tmpLocal[0] + nx * off, tmpLocal[1] + ny * off);
        double lat = geo[0], lng = geo[1];
        if (blendActive) {
            double prog = (d - blendStartD) / 25.0;
            if (prog >= 1.0) {
                blendActive = false;
            } else {
                if (prog < 0.0) prog = 0.0;
                lat = blendFromLat + (lat - blendFromLat) * prog;
                lng = blendFromLng + (lng - blendFromLng) * prog;
            }
        }

        float bearing;
        if (tl > 1e-6) {
            double[] g2 = track.localToGeo(tmpAhead[0] + nx * (off * 0.5), tmpAhead[1] + ny * (off * 0.5));
            bearing = (float) TrackPath.bearing(lat, lng, g2[0], g2[1]);
            if (jitter && v > 0.05) {
                bearing = (float) ((bearing + rnd.nextGaussian() * 2.6 + 360.0) % 360.0);
            }
        } else {
            bearing = prevBearing;
        }
        // 方位角轻度平滑（0.65 权重保留自然转向波动）
        bearing = smoothBearing(prevBearing, bearing);
        prevBearing = bearing;

        altitude += (altitudeTarget - altitude) * 0.12 + (jitter ? rnd.nextGaussian() * 0.18 : 0);
        if (rnd.nextDouble() < 0.03) altitudeTarget = 38.0 + rnd.nextDouble() * 10.0;

        float acc = 4.2f + (float) (Math.abs(rnd.nextGaussian()) * 2.6f);
        if (acc > 15f) acc = 15f;

        sLat = lat;
        sLng = lng;
        push(LocationManager.GPS_PROVIDER, lat, lng, acc, bearing, (float) v);
        if ((pushTickCount++ % 3) == 0) {
            push(LocationManager.NETWORK_PROVIDER, lat, lng, Math.max(acc, 14f), bearing, (float) v);
        }
    }

    private float smoothBearing(float prev, float cur) {
        if (prev == 0f) return cur;
        float diff = ((cur - prev + 540f) % 360f) - 180f;
        return (prev + diff * 0.65f + 360f) % 360f;
    }

    private void push(String provider, double lat, double lng, float acc, float bearing, float speed) {
        try {
            Location loc = new Location(provider);
            loc.setLatitude(lat);
            loc.setLongitude(lng);
            loc.setAltitude(altitude);
            loc.setAccuracy(acc);
            loc.setSpeed(speed);
            loc.setBearing(bearing);
            loc.setTime(System.currentTimeMillis());
            if (Build.VERSION.SDK_INT >= 17) {
                loc.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
            }
            if (Build.VERSION.SDK_INT >= 26) {
                loc.setVerticalAccuracyMeters(1.2f);
                loc.setSpeedAccuracyMetersPerSecond(0.25f);
                loc.setBearingAccuracyDegrees(3.0f);
            }
            if (Build.VERSION.SDK_INT < 31) {
                try {
                    loc.setMock(true);
                } catch (Throwable ignored) {
                }
            }
            Bundle b = new Bundle();
            b.putInt("satellites", 9 + rnd.nextInt(7));
            b.putInt("maxCn0", 30 + rnd.nextInt(12));
            loc.setExtras(b);
            lm.setTestProviderLocation(provider, loc);
        } catch (Throwable e) {
            Log.w(TAG, "push " + provider + " failed: " + e);
            sError = "注入失败: " + e.getMessage();
        }
    }

    private boolean prepareProviders() {
        lm = (LocationManager) getSystemService(Context.LOCATION_SERVICE);
        if (lm == null) return false;
        providersReady = false;
        String[] provs = new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER};
        for (String p : provs) {
            try {
                try {
                    lm.removeTestProvider(p);
                } catch (Throwable ignored) {
                }
                lm.addTestProvider(p, false, false, false, false, true, true, true,
                        Criteria.POWER_MEDIUM, Criteria.ACCURACY_FINE);
                lm.setTestProviderEnabled(p, true);
                if (LocationManager.GPS_PROVIDER.equals(p)) providersReady = true;
            } catch (Throwable e) {
                Log.e(TAG, "addTestProvider " + p + " failed", e);
                sError = "addTestProvider: " + e.getClass().getSimpleName() + " " + e.getMessage();
            }
        }
        return providersReady;
    }

    private void releaseProviders() {
        if (lm == null) return;
        for (String p : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
            try {
                lm.setTestProviderEnabled(p, false);
            } catch (Throwable ignored) {
            }
            try {
                lm.removeTestProvider(p);
            } catch (Throwable ignored) {
            }
        }
    }

    private void startRealGpsCapture() {
        stopRealGpsCapture();
        if (lm == null || mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    realLocListener = new LocationListener() {
                        @Override
                        public void onLocationChanged(Location l) {
                            if (l == null || Math.abs(l.getLatitude()) <= 1.0) return;
                            if (Build.VERSION.SDK_INT >= 18 && l.isFromMockProvider()) return;
                            realLat = l.getLatitude();
                            realLng = l.getLongitude();
                            hasRealLoc = true;
                        }
                        @Override public void onStatusChanged(String p, int s, Bundle e) {}
                        @Override public void onProviderEnabled(String p) {}
                        @Override public void onProviderDisabled(String p) {}
                    };
                    if (lm.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 500L, 0f, realLocListener, Looper.getMainLooper());
                    }
                    if (lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                        lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 500L, 0f, realLocListener, Looper.getMainLooper());
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void captureLastKnownRealGps() {
        if (lm == null || hasRealLoc) return;
        try {
            Location g = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER);
            Location n = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            if (Build.VERSION.SDK_INT >= 18 && g != null && g.isFromMockProvider()) g = null;
            if (Build.VERSION.SDK_INT >= 18 && n != null && n.isFromMockProvider()) n = null;
            Location best = (g != null && (n == null || g.getTime() >= n.getTime())) ? g : n;
            if (best != null && Math.abs(best.getLatitude()) > 1.0) {
                realLat = best.getLatitude();
                realLng = best.getLongitude();
                hasRealLoc = true;
            }
        } catch (Throwable ignored) {
        }
    }

    private void stopRealGpsCapture() {
        final LocationListener l = realLocListener;
        realLocListener = null;
        if (l != null && lm != null && mainHandler != null) {
            mainHandler.post(new Runnable() {
                @Override
                public void run() {
                    try { lm.removeUpdates(l); } catch (Throwable ignored) {}
                }
            });
        }
    }

    private double[] findNearestTrackDist(double lat, double lng) {
        if (track == null) return new double[]{0, Double.MAX_VALUE};
        double P = track.perimeter();
        int N = 120;
        double bestS = 0, bestD2 = Double.MAX_VALUE;
        double[] xy = new double[2];
        for (int i = 0; i < N; i++) {
            double s = P * i / N;
            track.localAt(s, xy);
            double[] g = track.localToGeo(xy[0], xy[1]);
            double dLat = g[0] - lat, dLng = g[1] - lng;
            double d2 = dLat * dLat + dLng * dLng;
            if (d2 < bestD2) {
                bestD2 = d2;
                bestS = s;
            }
        }
        return new double[]{bestS, bestD2};
    }

    private void postToast(final String m) {
        if (m == null || mainHandler == null) return;
        mainHandler.post(new Runnable() {
            @Override
            public void run() {
                try {
                    android.widget.Toast.makeText(getApplicationContext(), m, android.widget.Toast.LENGTH_LONG).show();
                } catch (Throwable ignored) {}
            }
        });
    }

    private void stopRun(String msg, boolean completed) {
        running = false;
        sStandby = false;
        sGoalReached = false;
        sCheckIn = false;
        blendActive = false;
        stopRealGpsCapture();
        handler.removeCallbacks(tick);
        releaseProviders();
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Throwable ignored) {
            }
        }
        if (completed) {
            sSavedDist = 0;
            sSavedElapsedMs = 0;
            sSavedSpotKey = "";
        }
        if (completed && msg != null) {
            sendCompletionNotification(msg);
        }
        if (msg != null) {
            final String m = msg;
            if (mainHandler != null) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            android.widget.Toast.makeText(getApplicationContext(), m, android.widget.Toast.LENGTH_LONG).show();
                        } catch (Throwable ignored) {
                        }
                    }
                });
            }
        }
        try {
            stopForeground(true);
        } catch (Throwable ignored) {
        }
        stopSelf();
    }

    private void sendCompletionNotification(String text) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel ch = new NotificationChannel(CHANNEL_DONE, "跑步完成提醒", NotificationManager.IMPORTANCE_HIGH);
                ch.enableVibration(true);
                nm.createNotificationChannel(ch);
            }
            PendingIntent pi = PendingIntent.getActivity(this, 1,
                    new Intent(this, MainActivity.class),
                    Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                            : PendingIntent.FLAG_UPDATE_CURRENT);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_DONE)
                    : new Notification.Builder(this);
            b.setContentTitle("校园乐跑 · 模拟跑步已完成")
                    .setContentText(text)
                    .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                    .setAutoCancel(true)
                    .setDefaults(Notification.DEFAULT_ALL)
                    .setContentIntent(pi);
            nm.notify(DONE_NOTI_ID, b.build());
        } catch (Throwable ignored) {
        }
    }

    private static String fmtTime(long ms) {
        long s = Math.max(0L, ms / 1000L);
        long m = s / 60L;
        long sec = s % 60L;
        return String.format(java.util.Locale.US, "%02d:%02d", m, sec);
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) handler.removeCallbacks(tick);
        if (workerThread != null) {
            try {
                workerThread.quitSafely();
            } catch (Throwable ignored) {
            }
            workerThread = null;
        }
        releaseProviders();
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    // ---------------- 通知 ----------------

    private void startForegroundCompat(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "模拟跑步", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        Notification n = buildNotification(text);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NOTI_ID, n, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NOTI_ID, n);
            }
        } catch (Throwable e) {
            Log.e(TAG, "startForeground failed", e);
        }
    }

    private void updateNotification(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTI_ID, buildNotification(text));
    }

    private Notification buildNotification(String text) {
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL);
        } else {
            b = new Notification.Builder(this);
        }
        b.setContentTitle("校园乐跑助手 · 模拟跑动")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_mylocation)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(pi);
        if (Build.VERSION.SDK_INT >= 21) b.setCategory(Notification.CATEGORY_SERVICE);
        return b.build();
    }

    static String fmt(double d) {
        return String.format(java.util.Locale.US, "%.1f", d);
    }

    static String fmtKm(double meters) {
        return String.format(java.util.Locale.US, "%.2f", meters / 1000.0);
    }

    static String fmtKmh(double speedMs) {
        return String.format(java.util.Locale.US, "%.1f", speedMs * 3.6);
    }

    static String pace(double v) {
        if (v <= 0.1) return "--";
        double secPerKm = 1000.0 / v;
        int m = (int) (secPerKm / 60);
        int s = (int) Math.round(secPerKm - m * 60);
        if (s == 60) {
            m++;
            s = 0;
        }
        return String.format(java.util.Locale.US, "%d'%02d\"", m, s);
    }
}
