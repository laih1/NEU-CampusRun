package com.yg.campusrun;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 自动检查更新与双模式下载器：
 * - 多源并行竞速检查（cdn.jsdelivr.net / ghproxy.net / gh-proxy.com / GitHub Releases API），秒级响应
 * - 双模式安装：支持「应用内多镜像自动切换下载并拉起系统安装器」与「浏览器镜像加速下载」
 */
public final class UpdateManager {

    private static final String PREFS = "campusrun_prefs";
    private static final String K_LAST_CHECK_MS = "update_last_check_ms";
    private static final String K_IGNORED_VER = "update_ignored_ver";

    public static final String REPO_RELEASES = "https://github.com/laih1/NEU-CampusRun/releases";
    private static final String CDN_LATEST_APK =
            "https://cdn.jsdelivr.net/gh/laih1/NEU-CampusRun@main/releases/CampusRun-latest.apk";
    private static final String PRIMARY_MIRROR_PREFIX = "https://ghproxy.net/";
    private static final String[] MIRROR_PREFIXES = new String[]{
            "https://ghproxy.net/",
            "https://gh-proxy.com/"
    };
    private static final String[] VERSION_JSON_URLS = new String[]{
            "https://cdn.jsdelivr.net/gh/laih1/NEU-CampusRun@main/version.json",
            "https://ghproxy.net/https://raw.githubusercontent.com/laih1/NEU-CampusRun/main/version.json",
            "https://gh-proxy.com/https://raw.githubusercontent.com/laih1/NEU-CampusRun/main/version.json"
    };
    private static final String GITHUB_API_LATEST =
            "https://api.github.com/repos/laih1/NEU-CampusRun/releases/latest";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static final class UpdateInfo {
        public final int versionCode;
        public final String versionName;
        public final String releaseNotes;
        public final String apkUrl;
        public final String mirrorApkUrl;
        public final List<String> mirrorApkUrls;
        public final String releasePageUrl;

        public UpdateInfo(int versionCode, String versionName, String releaseNotes,
                          String apkUrl, String mirrorApkUrl, List<String> mirrorApkUrls,
                          String releasePageUrl) {
            this.versionCode = versionCode;
            this.versionName = versionName;
            this.releaseNotes = releaseNotes;
            this.apkUrl = apkUrl;
            this.mirrorApkUrl = mirrorApkUrl;
            this.mirrorApkUrls = mirrorApkUrls != null ? mirrorApkUrls : new ArrayList<String>();
            this.releasePageUrl = releasePageUrl;
        }
    }

    public interface CheckCallback {
        void onResult(boolean hasUpdate, UpdateInfo info, String errorMsg);
    }

    public interface DownloadCallback {
        void onProgress(int percent, long downloadedBytes, long totalBytes);
        void onComplete(File apkFile);
        void onError(String msg);
    }

    private UpdateManager() {
    }

    public static int getCurrentVersionCode(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return (int) pi.getLongVersionCode();
            return pi.versionCode;
        } catch (Throwable ignored) {
            return 2;
        }
    }

    public static String getCurrentVersionName(Context ctx) {
        try {
            PackageInfo pi = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return pi.versionName != null ? pi.versionName : "1.1";
        } catch (Throwable ignored) {
            return "1.1";
        }
    }

    public static void ignoreVersion(Context ctx, String versionName) {
        if (ctx == null || versionName == null) return;
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(K_IGNORED_VER, versionName).apply();
    }

    /**
     * 检查更新（4 源并行竞速，发现新版本立刻返回）。
     * @param silent true=启动自动静默检查（有新版本且未被忽略即弹窗，无更新或失败不打扰）；
     *               false=用户手动点击检查（无论结果都给提示）
     */
    public static void check(final Context ctx, final boolean silent, final CheckCallback cb) {
        final SharedPreferences sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final int curCode = getCurrentVersionCode(ctx);
        final String curName = getCurrentVersionName(ctx);
        final String ignored = sp.getString(K_IGNORED_VER, "");

        new Thread(new Runnable() {
            @Override
            public void run() {
                sp.edit().putLong(K_LAST_CHECK_MS, System.currentTimeMillis()).apply();
                UpdateInfo info = fetchLatestInfoParallel(curCode, curName);
                if (info == null) {
                    postResult(cb, false, null, "检查更新失败，请检查网络或稍后重试");
                    return;
                }
                boolean newer = isNewer(info.versionCode, info.versionName, curCode, curName);
                if (silent && newer && info.versionName.equals(ignored)) {
                    newer = false;
                }
                postResult(cb, newer, info, null);
            }
        }, "CampusRunUpdateCheck").start();
    }

    private static void postResult(final CheckCallback cb, final boolean hasUpdate,
                                   final UpdateInfo info, final String err) {
        if (cb == null) return;
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(hasUpdate, info, err);
            }
        });
    }

    /**
     * 4 源并行竞速：
     * - 任意源一旦发现比当前版本更新，立刻唤醒并返回（国内通常 0.4s 内弹窗）
     * - 若首个返回的源显示无更新（可能是 CDN 旧缓存），最多再等 2.2s 给直连源确认
     */
    private static UpdateInfo fetchLatestInfoParallel(final int curCode, final String curName) {
        final long ts = System.currentTimeMillis() / 60000L;
        final int totalSources = VERSION_JSON_URLS.length + 1;
        final CountDownLatch allDone = new CountDownLatch(totalSources);
        final CountDownLatch foundNewer = new CountDownLatch(1);
        final Object lock = new Object();
        final UpdateInfo[] best = new UpdateInfo[1];

        final Runnable apiTask = new Runnable() {
            @Override
            public void run() {
                try {
                    UpdateInfo info = fetchFromGithubApi(3500);
                    if (info != null) {
                        synchronized (lock) {
                            if (best[0] == null || isNewer(info.versionCode, info.versionName,
                                    best[0].versionCode, best[0].versionName)) {
                                best[0] = info;
                            }
                        }
                        if (isNewer(info.versionCode, info.versionName, curCode, curName)) {
                            foundNewer.countDown();
                        }
                    }
                } finally {
                    allDone.countDown();
                }
            }
        };
        new Thread(apiTask, "CRUpd-API").start();

        for (int i = 0; i < VERSION_JSON_URLS.length; i++) {
            final String url = VERSION_JSON_URLS[i] + "?t=" + ts;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        UpdateInfo info = fetchFromVersionJson(url, 3500);
                        if (info != null) {
                            synchronized (lock) {
                                if (best[0] == null || isNewer(info.versionCode, info.versionName,
                                        best[0].versionCode, best[0].versionName)) {
                                    best[0] = info;
                                }
                            }
                            if (isNewer(info.versionCode, info.versionName, curCode, curName)) {
                                foundNewer.countDown();
                            }
                        }
                    } finally {
                        allDone.countDown();
                    }
                }
            }, "CRUpd-JSON-" + i).start();
        }

        // 轮询等待：只要发现新版本或全部完成即立刻返回，总等待上限 3.8s
        long deadline = System.currentTimeMillis() + 3800L;
        long firstValidAt = 0L;
        while (System.currentTimeMillis() < deadline) {
            if (foundNewer.getCount() == 0 || allDone.getCount() == 0) break;
            synchronized (lock) {
                if (best[0] != null && firstValidAt == 0L) {
                    firstValidAt = System.currentTimeMillis();
                }
            }
            if (firstValidAt > 0L && System.currentTimeMillis() - firstValidAt >= 1800L) {
                break;
            }
            try {
                foundNewer.await(80, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                break;
            }
        }
        synchronized (lock) {
            return best[0];
        }
    }

    private static UpdateInfo fetchFromVersionJson(String url, int timeoutMs) {
        String body = httpGet(url, timeoutMs);
        if (body == null || !body.trim().startsWith("{")) return null;
        try {
            JSONObject o = new JSONObject(body);
            int code = o.optInt("versionCode", 0);
            String name = o.optString("versionName", "").trim();
            String notes = o.optString("releaseNotes", "优化体验并修复已知问题").trim();
            String apk = o.optString("apkUrl", "").trim();
            List<String> mirrors = new ArrayList<String>();
            JSONArray mArr = o.optJSONArray("mirrorApkUrls");
            if (mArr != null) {
                for (int i = 0; i < mArr.length(); i++) {
                    String mu = mArr.optString(i, "").trim();
                    if (mu.length() > 0 && !mu.contains("ghfast.top") && !mirrors.contains(mu)) {
                        mirrors.add(mu);
                    }
                }
            }
            String mirror = normalizeMirror(o.optString("mirrorApkUrl", "").trim(), apk);
            if (mirror.length() > 0 && !mirrors.contains(mirror)) {
                mirrors.add(0, mirror);
            }
            if (mirrors.size() > 0) mirror = mirrors.get(0);
            String page = o.optString("releasePageUrl", REPO_RELEASES).trim();
            if (name.length() > 0) {
                return new UpdateInfo(code, name, notes, apk, mirror, mirrors, page);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static UpdateInfo fetchFromGithubApi(int timeoutMs) {
        String apiBody = httpGet(GITHUB_API_LATEST, timeoutMs);
        if (apiBody == null || !apiBody.trim().startsWith("{")) return null;
        try {
            JSONObject o = new JSONObject(apiBody);
            String tag = o.optString("tag_name", "").trim();
            String ver = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
            String notes = o.optString("body", "优化体验并修复已知问题").trim();
            String htmlUrl = o.optString("html_url", REPO_RELEASES).trim();
            String apkUrl = "";
            JSONArray assets = o.optJSONArray("assets");
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject a = assets.optJSONObject(i);
                    if (a == null) continue;
                    String dl = a.optString("browser_download_url", "");
                    if (dl.endsWith(".apk") && !dl.contains("-dev.apk")) {
                        apkUrl = dl;
                        break;
                    }
                }
            }
            if (ver.length() > 0) {
                List<String> mirrors = new ArrayList<String>();
                mirrors.add(CDN_LATEST_APK);
                String proxy = normalizeMirror("", apkUrl);
                if (proxy.length() > 0 && !mirrors.contains(proxy)) mirrors.add(proxy);
                return new UpdateInfo(0, ver, notes, apkUrl, CDN_LATEST_APK, mirrors, htmlUrl);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static String normalizeMirror(String mirror, String apkUrl) {
        if (mirror != null && mirror.length() > 0 && !mirror.contains("ghfast.top")) {
            return mirror;
        }
        if (apkUrl != null && apkUrl.startsWith("https://github.com/")) {
            return PRIMARY_MIRROR_PREFIX + apkUrl;
        }
        return apkUrl != null ? apkUrl : "";
    }

    private static boolean isNewer(int remoteCode, String remoteName, int curCode, String curName) {
        if (remoteCode > 0 && curCode > 0 && remoteCode != curCode) {
            return remoteCode > curCode;
        }
        return compareSemver(remoteName, curName) > 0;
    }

    private static int compareSemver(String a, String b) {
        String[] pa = (a == null ? "0" : a.replaceAll("[^0-9.]", "")).split("\\.");
        String[] pb = (b == null ? "0" : b.replaceAll("[^0-9.]", "")).split("\\.");
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int va = (i < pa.length && pa[i].length() > 0) ? safeInt(pa[i]) : 0;
            int vb = (i < pb.length && pb[i].length() > 0) ? safeInt(pb[i]) : 0;
            if (va != vb) return va > vb ? 1 : -1;
        }
        return 0;
    }

    private static int safeInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (Throwable e) {
            return 0;
        }
    }

    private static String httpGet(String urlStr, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlStr).openConnection();
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("User-Agent", "CampusRun/1.2");
            conn.setRequestProperty("Accept", "application/json");
            if (conn.getResponseCode() != 200) return null;
            BufferedReader br = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder(2048);
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line).append('\n');
                if (sb.length() > 64 * 1024) break;
            }
            br.close();
            return sb.toString();
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static List<String> buildDownloadCandidates(UpdateInfo info) {
        List<String> list = new ArrayList<String>();
        String apk = info.apkUrl != null ? info.apkUrl.trim() : "";
        if (info.mirrorApkUrls != null) {
            for (String mu : info.mirrorApkUrls) {
                if (mu != null && mu.length() > 0 && !mu.contains("ghfast.top") && !list.contains(mu)) {
                    list.add(mu);
                }
            }
        }
        String mirror = info.mirrorApkUrl != null ? info.mirrorApkUrl.trim() : "";
        if (mirror.length() > 0 && !mirror.contains("ghfast.top") && !list.contains(mirror)) {
            list.add(mirror);
        }
        if (!list.contains(CDN_LATEST_APK)) {
            list.add(CDN_LATEST_APK);
        }
        if (apk.startsWith("https://github.com/")) {
            for (String prefix : MIRROR_PREFIXES) {
                String m = prefix + apk;
                if (!list.contains(m)) list.add(m);
            }
        }
        if (apk.length() > 0 && !list.contains(apk)) {
            list.add(apk);
        }
        return list;
    }

    /**
     * 方式 1：应用内下载 APK（自动按可用国内镜像 → 备用镜像 → GitHub 直连切换）。
     */
    public static void downloadApkInApp(final Context ctx, final UpdateInfo info, final DownloadCallback cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<String> urls = buildDownloadCandidates(info);
                File dest = ApkFileProvider.getUpdateApkFile(ctx);
                File tmp = new File(dest.getParentFile(), "CampusRun-update.apk.part");
                String lastErr = "下载失败";

                for (int i = 0; i < urls.size(); i++) {
                    String u = urls.get(i);
                    HttpURLConnection conn = null;
                    try {
                        conn = openWithRedirects(u, 5000, 15000);
                        int code = conn.getResponseCode();
                        if (code != 200) {
                            lastErr = "HTTP " + code;
                            continue;
                        }
                        final long total = conn.getContentLength();
                        InputStream is = conn.getInputStream();
                        FileOutputStream fos = new FileOutputStream(tmp);
                        byte[] buf = new byte[16384];
                        long got = 0;
                        int n;
                        long lastNotify = 0;
                        while ((n = is.read(buf)) > 0) {
                            fos.write(buf, 0, n);
                            got += n;
                            long now = System.currentTimeMillis();
                            if (now - lastNotify > 100) {
                                lastNotify = now;
                                final long g = got;
                                final int pct = total > 0 ? (int) Math.min(99, g * 100L / total) : -1;
                                MAIN.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        if (cb != null) cb.onProgress(pct, g, total);
                                    }
                                });
                            }
                        }
                        fos.flush();
                        fos.close();
                        is.close();
                        if (got < 20000) {
                            lastErr = "安装包体积异常";
                            continue;
                        }
                        if (dest.exists()) dest.delete();
                        if (!tmp.renameTo(dest)) {
                            lastErr = "保存安装包失败";
                            continue;
                        }
                        MAIN.post(new Runnable() {
                            @Override
                            public void run() {
                                if (cb != null) {
                                    cb.onProgress(100, dest.length(), dest.length());
                                    cb.onComplete(dest);
                                }
                            }
                        });
                        return;
                    } catch (Throwable e) {
                        lastErr = e.getMessage() != null ? e.getMessage() : "网络连接失败";
                    } finally {
                        if (conn != null) conn.disconnect();
                    }
                }
                final String errOut = lastErr;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (cb != null) cb.onError(errOut);
                    }
                });
            }
        }, "CampusRunApkDownload").start();
    }

    private static HttpURLConnection openWithRedirects(String urlStr, int connectMs, int readMs) throws Exception {
        String cur = urlStr;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(cur).openConnection();
            conn.setConnectTimeout(connectMs);
            conn.setReadTimeout(readMs);
            conn.setInstanceFollowRedirects(false);
            conn.setRequestProperty("User-Agent", "CampusRun/1.2");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.length() == 0) {
                    throw new Exception("空重定向地址");
                }
                cur = new URL(new URL(cur), loc).toString();
                continue;
            }
            return conn;
        }
        throw new Exception("重定向次数过多");
    }

    /** 拉起系统包安装器安装已下载的 APK。 */
    public static boolean installApk(Activity act, File apkFile) {
        try {
            if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
                Intent perm = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + act.getPackageName()));
                act.startActivity(perm);
                return false;
            }
            Uri uri = Build.VERSION.SDK_INT >= 24
                    ? ApkFileProvider.getUpdateApkUri(act)
                    : Uri.fromFile(apkFile);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            act.startActivity(i);
            return true;
        } catch (Throwable e) {
            return false;
        }
    }

    /** 方式 2：调用系统浏览器打开下载链接或国内镜像链接。 */
    public static void openInBrowser(Context ctx, String url) {
        try {
            String target = (url != null && url.length() > 0 && !url.contains("ghfast.top"))
                    ? url : REPO_RELEASES;
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(target));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Throwable ignored) {
        }
    }
}
