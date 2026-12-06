package com.yg.campusrun;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 操场快速自动识别与尺寸匹配引擎：
 * 并发同时启动：
 *   1. 高德卫星瓦片（z=17 仅 2x2 共 4 块瓦片，约 1.0 m/px，国内 CDN 约 200~400ms 完成）
 *   2. OSM Overpass 矢量跑道查询（短超时 1.5s）
 * 若 OSM 在限时内返回矢量结果则优先采用；否则立即返回高德卫星识别结果，总耗时通常 < 1s。
 */
public final class PlaygroundMatcher {

    private static final String TAG = "PlaygroundMatcher";
    private static final double M_PER_DEG_LAT = 111320.0;
    private static final int TILE = 256;

    private PlaygroundMatcher() {
    }

    public static final class MatchResult {
        public final boolean matched;
        public final double lat;       // WGS-84
        public final double lng;       // WGS-84
        public final double heading;   // 0..360 deg
        public final double straight;  // m
        public final double radius;    // m
        public final String source;
        public final String note;

        public MatchResult(boolean matched, double lat, double lng,
                           double heading, double straight, double radius,
                           String source, String note) {
            this.matched = matched;
            this.lat = lat;
            this.lng = lng;
            this.heading = heading;
            this.straight = straight;
            this.radius = radius;
            this.source = source;
            this.note = note;
        }

        public double perimeter() {
            return 2.0 * straight + 2.0 * Math.PI * radius;
        }
    }

    /**
     * 在后台线程调用：并发执行卫星识别与 OSM 矢量识别，快速返回最优结果。
     */
    public static MatchResult match(final double wgsLat, final double wgsLng,
                                    double fallbackHeading, double fallbackStraight, double fallbackRadius) {
        ExecutorService racePool = Executors.newFixedThreadPool(2);
        try {
            Future<MatchResult> satFut = racePool.submit(new Callable<MatchResult>() {
                @Override
                public MatchResult call() {
                    try {
                        return trySatelliteVision(wgsLat, wgsLng);
                    } catch (Throwable e) {
                        Log.w(TAG, "Satellite match failed: " + e.getMessage());
                        return null;
                    }
                }
            });

            Future<MatchResult> osmFut = racePool.submit(new Callable<MatchResult>() {
                @Override
                public MatchResult call() {
                    try {
                        return tryOsmOverpass(wgsLat, wgsLng);
                    } catch (Throwable e) {
                        Log.w(TAG, "OSM match failed: " + e.getMessage());
                        return null;
                    }
                }
            });

            // 先等高德卫星识别（国内通常 200~500ms）
            MatchResult sat = null;
            try {
                sat = satFut.get(1800, TimeUnit.MILLISECONDS);
            } catch (Throwable ignored) {
            }

            // 若 OSM 已完成或能在极短时间内完成（有卫星结果则最多多等 450ms，否则多等 1200ms），优先采用矢量结果
            MatchResult osm = null;
            try {
                long extraWait = (sat != null && sat.matched) ? 450L : 1200L;
                osm = osmFut.get(extraWait, TimeUnit.MILLISECONDS);
            } catch (Throwable ignored) {
            }

            if (osm != null && osm.matched) return osm;
            if (sat != null && sat.matched) return sat;
        } finally {
            racePool.shutdownNow();
        }

        return new MatchResult(false, wgsLat, wgsLng,
                fallbackHeading, fallbackStraight, fallbackRadius,
                "当前设置", "未识别到明显操场轮廓，已保留当前尺寸");
    }

    // =========================================================================
    // 1. OSM Overpass 矢量跑道识别（快速短超时）
    // =========================================================================

    private static MatchResult tryOsmOverpass(double lat, double lng) {
        String query = String.format(Locale.US,
                "[out:json][timeout:2];("
                        + "way[\"leisure\"=\"track\"](around:140,%.6f,%.6f);"
                        + "way[\"sport\"=\"running\"](around:140,%.6f,%.6f);"
                        + "way[\"leisure\"=\"pitch\"](around:85,%.6f,%.6f);"
                        + ");out body;>;out skel qt;",
                lat, lng, lat, lng, lat, lng);

        String body = postOverpass("https://overpass-api.de/api/interpreter", query);
        if (body == null || body.length() <= 20) return null;

        try {
            JSONObject root = new JSONObject(body);
            JSONArray elems = root.optJSONArray("elements");
            if (elems == null || elems.length() == 0) return null;

            Map<Long, double[]> nodes = new HashMap<Long, double[]>();
            ArrayList<JSONObject> ways = new ArrayList<JSONObject>();
            for (int i = 0; i < elems.length(); i++) {
                JSONObject el = elems.optJSONObject(i);
                if (el == null) continue;
                String type = el.optString("type");
                if ("node".equals(type)) {
                    long id = el.optLong("id", -1);
                    if (id >= 0 && el.has("lat") && el.has("lon")) {
                        nodes.put(id, new double[]{el.optDouble("lat"), el.optDouble("lon")});
                    }
                } else if ("way".equals(type)) {
                    ways.add(el);
                }
            }
            if (ways.isEmpty()) return null;

            double lngScale = M_PER_DEG_LAT * Math.cos(Math.toRadians(lat));
            if (Math.abs(lngScale) < 1e-6) lngScale = 1e-6;

            MatchResult bestTrack = null;
            double bestTrackDist = Double.MAX_VALUE;
            MatchResult bestPitch = null;
            double bestPitchDist = Double.MAX_VALUE;

            for (int w = 0; w < ways.size(); w++) {
                JSONObject way = ways.get(w);
                JSONObject tags = way.optJSONObject("tags");
                if (tags == null) continue;
                String leisure = tags.optString("leisure");
                String sport = tags.optString("sport");
                boolean isTrack = "track".equals(leisure) || "running".equals(sport);
                boolean isPitch = !isTrack && "pitch".equals(leisure);
                if (!isTrack && !isPitch) continue;

                JSONArray nds = way.optJSONArray("nodes");
                if (nds == null || nds.length() < (isTrack ? 8 : 4)) continue;

                int nCount = nds.length();
                if (nCount > 1 && nds.optLong(0) == nds.optLong(nCount - 1)) {
                    nCount--;
                }
                double[] xs = new double[nCount];
                double[] ys = new double[nCount];
                int valid = 0;
                for (int i = 0; i < nCount; i++) {
                    double[] pt = nodes.get(nds.optLong(i));
                    if (pt == null) continue;
                    xs[valid] = (pt[1] - lng) * lngScale;
                    ys[valid] = (pt[0] - lat) * M_PER_DEG_LAT;
                    valid++;
                }
                if (valid < (isTrack ? 8 : 4)) continue;

                FitGeom fit = fitStadiumFromPoints(xs, ys, valid);
                if (fit == null) continue;

                double radius = fit.totalWid / 2.0;
                double straight = fit.totalLen - fit.totalWid;

                if (isPitch) {
                    radius += 4.5;
                } else {
                    double rawP = 2.0 * straight + 2.0 * Math.PI * radius;
                    if (rawP > 425.0 && rawP < 480.0) radius -= 4.2;
                    else if (rawP > 320.0 && rawP < 365.0) radius -= 3.5;
                    else if (rawP > 218.0 && rawP < 255.0) radius -= 3.0;
                }

                if (straight < 18.0 || straight > 140.0 || radius < 12.0 || radius > 56.0) {
                    continue;
                }
                double perim = 2.0 * straight + 2.0 * Math.PI * radius;
                if (perim < 140.0 || perim > 520.0) continue;

                double centerDist = Math.hypot(fit.centerEast, fit.centerNorth);
                if (centerDist > 130.0) continue;

                double newLat = lat + fit.centerNorth / M_PER_DEG_LAT;
                double newLng = lng + fit.centerEast / lngScale;
                double heading = normalizeHeading(fit.headingDeg);

                String label = classifyTrack(perim);
                MatchResult cand = new MatchResult(true, newLat, newLng, heading,
                        round2(straight), round2(radius),
                        isTrack ? "OSM矢量跑道" : "OSM内场推算",
                        label + " · 周长约 " + Math.round(perim) + "m");

                if (isTrack) {
                    if (centerDist < bestTrackDist) {
                        bestTrackDist = centerDist;
                        bestTrack = cand;
                    }
                } else {
                    if (centerDist < bestPitchDist) {
                        bestPitchDist = centerDist;
                        bestPitch = cand;
                    }
                }
            }

            return bestTrack != null ? bestTrack : bestPitch;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String postOverpass(String endpoint, String query) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(endpoint);
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(1100);
            conn.setReadTimeout(1600);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            conn.setRequestProperty("User-Agent", "CampusRun/1.6");
            byte[] payload = ("data=" + URLEncoder.encode(query, "UTF-8")).getBytes("UTF-8");
            OutputStream os = conn.getOutputStream();
            os.write(payload);
            os.flush();
            os.close();

            if (conn.getResponseCode() != 200) return null;

            InputStream is = conn.getInputStream();
            BufferedReader br = new BufferedReader(new InputStreamReader(is, "UTF-8"));
            StringBuilder sb = new StringBuilder(4096);
            String line;
            while ((line = br.readLine()) != null) {
                sb.append(line);
                if (sb.length() > 256 * 1024) break;
            }
            br.close();
            return sb.toString();
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // =========================================================================
    // 2. 高德卫星瓦片图像识别（z=17 仅 2x2=4 块瓦片，极速下载与识别）
    // =========================================================================

    private static MatchResult trySatelliteVision(double wgsLat, double wgsLng) {
        double[] gcj = Coords.wgs2gcj(wgsLat, wgsLng);
        double gLat = gcj[0], gLng = gcj[1];
        final int z = 17; // 每像素约 1.0 米，2x2 瓦片（512x512）覆盖约 500m x 500m
        double mpp = 156543.03392 * Math.cos(Math.toRadians(gLat)) / Math.pow(2.0, z);

        double[] wpx = latLngToWorldPx(gLat, gLng, z);
        final int tx0 = (int) Math.floor(wpx[0] / TILE - 0.5);
        final int ty0 = (int) Math.floor(wpx[1] / TILE - 0.5);
        int maxTile = 1 << z;

        ExecutorService pool = Executors.newFixedThreadPool(4);
        final Bitmap[][] tiles = new Bitmap[2][2];
        ArrayList<Future<Void>> futs = new ArrayList<Future<Void>>(4);
        for (int dy = 0; dy < 2; dy++) {
            for (int dx = 0; dx < 2; dx++) {
                final int r = dy, c = dx;
                final int tx = ((tx0 + dx) % maxTile + maxTile) % maxTile;
                final int ty = ty0 + dy;
                if (ty < 0 || ty >= maxTile) continue;
                futs.add(pool.submit(new Callable<Void>() {
                    @Override
                    public Void call() {
                        tiles[r][c] = fetchAmapSatTile(z, tx, ty);
                        return null;
                    }
                }));
            }
        }
        for (int i = 0; i < futs.size(); i++) {
            try {
                futs.get(i).get(1500, TimeUnit.MILLISECONDS);
            } catch (Throwable ignored) {
            }
        }
        pool.shutdownNow();

        int okTiles = 0;
        for (int r = 0; r < 2; r++) {
            for (int c = 0; c < 2; c++) {
                if (tiles[r][c] != null) okTiles++;
            }
        }
        if (okTiles < 2) return null;

        final int S = TILE * 2; // 512x512
        byte[] trackMask = new byte[S * S];
        byte[] grassMask = new byte[S * S];
        int[] rowBuf = new int[TILE];

        for (int tr = 0; tr < 2; tr++) {
            for (int tc = 0; tc < 2; tc++) {
                Bitmap bmp = tiles[tr][tc];
                if (bmp == null) continue;
                int bw = Math.min(TILE, bmp.getWidth());
                int bh = Math.min(TILE, bmp.getHeight());
                for (int y = 0; y < bh; y++) {
                    bmp.getPixels(rowBuf, 0, TILE, 0, y, bw, 1);
                    int rowOff = (tr * TILE + y) * S + tc * TILE;
                    for (int x = 0; x < bw; x++) {
                        int px = rowBuf[x];
                        int r = (px >> 16) & 0xFF;
                        int g = (px >> 8) & 0xFF;
                        int b = px & 0xFF;
                        int idx = rowOff + x;
                        if (isRedTrackColor(r, g, b)) {
                            trackMask[idx] = 1;
                        } else if (isGreenGrassColor(r, g, b)) {
                            grassMask[idx] = 1;
                        }
                    }
                }
                bmp.recycle();
            }
        }

        double originWorldX = tx0 * (double) TILE;
        double originWorldY = ty0 * (double) TILE;
        int cx = (int) Math.round(wpx[0] - originWorldX);
        int cy = (int) Math.round(wpx[1] - originWorldY);

        byte[] dilatedTrack = dilate1(trackMask, S);
        MatchResult redRes = detectFromMask(dilatedTrack, S, cx, cy, mpp,
                originWorldX, originWorldY, z, true);
        if (redRes != null) return redRes;

        byte[] dilatedGrass = dilate1(grassMask, S);
        return detectFromMask(dilatedGrass, S, cx, cy, mpp,
                originWorldX, originWorldY, z, false);
    }

    private static boolean isRedTrackColor(int r, int g, int b) {
        if (r < 75 || r > 242) return false;
        int minGB = Math.min(g, b);
        if (r - minGB < 20) return false;
        return (r > g + 14) && (r > b + 16) && (g < r * 0.86f) && (b < r * 0.86f);
    }

    private static boolean isGreenGrassColor(int r, int g, int b) {
        if (g < 50 || g > 215) return false;
        return (g > r + 8) && (g > b + 8);
    }

    private static byte[] dilate1(byte[] src, int S) {
        byte[] dst = new byte[S * S];
        for (int y = 1; y < S - 1; y++) {
            int row = y * S;
            for (int x = 1; x < S - 1; x++) {
                int i = row + x;
                if (src[i] != 0 || src[i - 1] != 0 || src[i + 1] != 0
                        || src[i - S] != 0 || src[i + S] != 0) {
                    dst[i] = 1;
                }
            }
        }
        return dst;
    }

    private static MatchResult detectFromMask(byte[] mask, int S, int cx, int cy, double stepM,
                                              double originWorldX, double originWorldY, int z,
                                              boolean isTrackRing) {
        boolean[] visited = new boolean[S * S];
        int[] queue = new int[S * S];
        int searchR = (int) Math.round(80.0 / stepM);

        int bestCount = 0;
        int[] bestPtsX = null;
        int[] bestPtsY = null;
        double bestScore = -1;

        for (int y = Math.max(2, cy - searchR); y < Math.min(S - 2, cy + searchR); y += 2) {
            for (int x = Math.max(2, cx - searchR); x < Math.min(S - 2, cx + searchR); x += 2) {
                int start = y * S + x;
                if (mask[start] == 0 || visited[start]) continue;

                int head = 0, tail = 0;
                queue[tail++] = start;
                visited[start] = true;
                while (head < tail) {
                    int cur = queue[head++];
                    int px = cur % S;
                    int py = cur / S;
                    if (px > 1) {
                        int n = cur - 1;
                        if (mask[n] != 0 && !visited[n]) { visited[n] = true; queue[tail++] = n; }
                    }
                    if (px < S - 2) {
                        int n = cur + 1;
                        if (mask[n] != 0 && !visited[n]) { visited[n] = true; queue[tail++] = n; }
                    }
                    if (py > 1) {
                        int n = cur - S;
                        if (mask[n] != 0 && !visited[n]) { visited[n] = true; queue[tail++] = n; }
                    }
                    if (py < S - 2) {
                        int n = cur + S;
                        if (mask[n] != 0 && !visited[n]) { visited[n] = true; queue[tail++] = n; }
                    }
                }

                int minPx = isTrackRing ? 350 : 600;
                int maxPx = (int) (S * S * 0.30);
                if (tail < minPx || tail > maxPx) continue;

                double sumX = 0, sumY = 0;
                for (int i = 0; i < tail; i++) {
                    sumX += queue[i] % S;
                    sumY += queue[i] / S;
                }
                double mx = sumX / tail, my = sumY / tail;
                double distM = Math.hypot(mx - cx, my - cy) * stepM;
                if (distM > 80.0) continue;

                double score = tail / (1.0 + distM * 0.08);
                if (score > bestScore) {
                    bestScore = score;
                    bestCount = tail;
                    bestPtsX = new int[tail];
                    bestPtsY = new int[tail];
                    for (int i = 0; i < tail; i++) {
                        bestPtsX[i] = queue[i] % S;
                        bestPtsY[i] = queue[i] / S;
                    }
                }
            }
        }

        if (bestCount == 0 || bestPtsX == null) return null;

        double[] xs = new double[bestCount];
        double[] ys = new double[bestCount];
        for (int i = 0; i < bestCount; i++) {
            xs[i] = (bestPtsX[i] - cx) * stepM;
            ys[i] = -(bestPtsY[i] - cy) * stepM;
        }

        FitGeom fit = fitStadiumFromPoints(xs, ys, bestCount);
        if (fit == null) return null;

        double areaM2 = bestCount * stepM * stepM;
        double bboxArea = fit.totalLen * fit.totalWid;
        if (bboxArea < 100.0) return null;
        double fillRatio = areaM2 / bboxArea;
        if (isTrackRing && (fillRatio < 0.12 || fillRatio > 0.72)) return null;
        if (!isTrackRing && fillRatio < 0.45) return null;

        double straight = fit.totalLen - fit.totalWid;
        double radius = isTrackRing ? (fit.totalWid / 2.0 - 4.8) : (fit.totalWid / 2.0 + 4.5);

        if (straight < 18.0 || straight > 140.0 || radius < 12.0 || radius > 56.0) return null;
        double perim = 2.0 * straight + 2.0 * Math.PI * radius;
        if (perim < 140.0 || perim > 510.0) return null;

        double newPxX = originWorldX + (cx + fit.centerEast / stepM);
        double newPxY = originWorldY + (cy - fit.centerNorth / stepM);
        double[] gCenter = worldPxToLatLng(newPxX, newPxY, z);
        double[] wCenter = Coords.gcj2wgs(gCenter[0], gCenter[1]);
        double heading = normalizeHeading(fit.headingDeg);

        String label = classifyTrack(perim);
        return new MatchResult(true, wCenter[0], wCenter[1], heading,
                round2(straight), round2(radius),
                isTrackRing ? "卫星图跑道识别" : "卫星图内场识别",
                label + " · 周长约 " + Math.round(perim) + "m");
    }

    private static Bitmap fetchAmapSatTile(int z, int x, int y) {
        HttpURLConnection conn = null;
        try {
            int s = 1 + ((x + y) & 3);
            String u = "https://webst0" + s + ".is.autonavi.com/appmaptile?style=6&x="
                    + x + "&y=" + y + "&z=" + z;
            conn = (HttpURLConnection) new URL(u).openConnection();
            conn.setConnectTimeout(1200);
            conn.setReadTimeout(1400);
            conn.setRequestProperty("User-Agent", "Mozilla/5.0");
            if (conn.getResponseCode() != 200) return null;
            InputStream is = conn.getInputStream();
            BitmapFactory.Options opt = new BitmapFactory.Options();
            opt.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeStream(is, null, opt);
            is.close();
            return bmp;
        } catch (Throwable e) {
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    // =========================================================================
    // PCA 体育场几何拟合
    // =========================================================================

    private static final class FitGeom {
        double centerEast;
        double centerNorth;
        double headingDeg;
        double totalLen;
        double totalWid;
    }

    private static FitGeom fitStadiumFromPoints(double[] xs, double[] ys, int n) {
        if (n < 4) return null;
        double mx = 0, my = 0;
        for (int i = 0; i < n; i++) {
            mx += xs[i];
            my += ys[i];
        }
        mx /= n;
        my /= n;

        double sxx = 0, syy = 0, sxy = 0;
        for (int i = 0; i < n; i++) {
            double dx = xs[i] - mx;
            double dy = ys[i] - my;
            sxx += dx * dx;
            syy += dy * dy;
            sxy += dx * dy;
        }
        double theta = 0.5 * Math.atan2(2.0 * sxy, sxx - syy);
        double ux = Math.cos(theta);
        double uy = Math.sin(theta);
        double vx = -uy;
        double vy = ux;

        double uMin = Double.MAX_VALUE, uMax = -Double.MAX_VALUE;
        double vMin = Double.MAX_VALUE, vMax = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            double dx = xs[i] - mx;
            double dy = ys[i] - my;
            double u = dx * ux + dy * uy;
            double v = dx * vx + dy * vy;
            if (u < uMin) uMin = u;
            if (u > uMax) uMax = u;
            if (v < vMin) vMin = v;
            if (v > vMax) vMax = v;
        }

        double lenU = uMax - uMin;
        double lenV = vMax - vMin;
        if (lenU < 15.0 || lenV < 15.0) return null;

        if (lenV > lenU) {
            double tmp = ux; ux = vx; vx = -tmp;
            tmp = uy; uy = vy; vy = -tmp;
            double tMin = uMin, tMax = uMax;
            uMin = vMin; uMax = vMax;
            vMin = tMin; vMax = tMax;
            double tLen = lenU; lenU = lenV; lenV = tLen;
        }

        double uMid = 0.5 * (uMin + uMax);
        double vMid = 0.5 * (vMin + vMax);

        FitGeom out = new FitGeom();
        out.centerEast = mx + uMid * ux + vMid * vx;
        out.centerNorth = my + uMid * uy + vMid * vy;
        out.totalLen = lenU;
        out.totalWid = lenV;
        out.headingDeg = TrackPath.mod(Math.toDegrees(Math.atan2(ux, uy)), 360.0);
        return out;
    }

    private static double normalizeHeading(double deg) {
        return Math.round(TrackPath.mod(deg, 180.0));
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String classifyTrack(double perim) {
        if (Math.abs(perim - 400.0) <= 22.0) return "400m 标准场";
        if (Math.abs(perim - 300.0) <= 20.0) return "300m 操场";
        if (Math.abs(perim - 250.0) <= 18.0) return "250m 操场";
        if (Math.abs(perim - 200.0) <= 18.0) return "200m 操场";
        return "自定义操场";
    }

    private static double[] latLngToWorldPx(double lat, double lng, int z) {
        double s = TILE * Math.pow(2.0, z);
        double x = (lng + 180.0) / 360.0 * s;
        double r = Math.toRadians(lat);
        double y = (0.5 - Math.log((1.0 + Math.sin(r)) / (1.0 - Math.sin(r))) / (4.0 * Math.PI)) * s;
        return new double[]{x, y};
    }

    private static double[] worldPxToLatLng(double x, double y, int z) {
        double s = TILE * Math.pow(2.0, z);
        double lng = x / s * 360.0 - 180.0;
        double n = Math.PI - 2.0 * Math.PI * y / s;
        double lat = Math.toDegrees(Math.atan(0.5 * (Math.exp(n) - Math.exp(-n))));
        return new double[]{lat, lng};
    }
}
