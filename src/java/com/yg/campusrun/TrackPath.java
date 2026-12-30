package com.yg.campusrun;

/**
 * 田径场地理轨迹模型（支持参数化标准体育场 + 闭合路径点多边形弧长插值）。
 *
 * 局部坐标系：x 沿直道方向（heading），y 垂直直道向右（h=0 时 x=正北, y=正东）。
 * 距离 d = 0 位于第一条直道起点 (-L/2, +R)，在地图上逆时针绕行。
 */
public class TrackPath {

    public double centerLat = 41.651258;
    public double centerLng = 123.413925;
    /** 直道方向方位角，正北为 0，顺时针为正（度）。 */
    public double headingDeg = 0.20;
    /** 直道长度（米）。 */
    public double straight = 85.00;
    /** 弯道半径（米）。 */
    public double radius = 41.00;

    private static final double M_PER_DEG_LAT = 111320.0;

    // 闭合路径点（局部平面米坐标，按逆时针排列，首尾闭合）
    private double[] wpX = null;
    private double[] wpY = null;
    private double[] wpCum = null;
    private double wpPerim = 0;

    public TrackPath() {
    }

    public TrackPath(double lat, double lng, double headingDeg, double straight, double radius) {
        this.centerLat = lat;
        this.centerLng = lng;
        this.headingDeg = headingDeg;
        this.straight = straight;
        this.radius = radius;
    }

    public TrackPath copy() {
        TrackPath p = new TrackPath(centerLat, centerLng, headingDeg, straight, radius);
        if (wpX != null) {
            p.wpX = wpX.clone();
            p.wpY = wpY.clone();
            p.wpCum = wpCum.clone();
            p.wpPerim = wpPerim;
        }
        return p;
    }

    /**
     * 使用外部 WGS-84 闭合路径点（逆时针）初始化高精度跑道闭环。
     * 点数 >= 4 时生效；同时自动计算中心点以便地图预览与缩放。
     */
    public void setWaypointsGeo(double[][] latLngs) {
        if (latLngs == null || latLngs.length < 4) {
            wpX = null;
            wpY = null;
            wpCum = null;
            wpPerim = 0;
            return;
        }
        int n = latLngs.length;
        double sumLat = 0, sumLng = 0;
        for (int i = 0; i < n; i++) {
            sumLat += latLngs[i][0];
            sumLng += latLngs[i][1];
        }
        centerLat = sumLat / n;
        centerLng = sumLng / n;
        headingDeg = 0.0;

        double[] xs = new double[n + 1];
        double[] ys = new double[n + 1];
        for (int i = 0; i < n; i++) {
            double[] l = geoToLocal(latLngs[i][0], latLngs[i][1]);
            xs[i] = l[0];
            ys[i] = l[1];
        }
        xs[n] = xs[0];
        ys[n] = ys[0];
        setWaypointsLocal(xs, ys);
    }

    /**
     * 将当前参数化跑道按 N 段采样为闭合路径点（含平滑圆弧），统一走弧长参数化。
     */
    public void bakeToWaypoints(int segments) {
        int n = Math.max(32, segments);
        double P = parametricPerimeter();
        double[] xs = new double[n + 1];
        double[] ys = new double[n + 1];
        double[] tmp = new double[2];
        for (int i = 0; i < n; i++) {
            parametricLocalAt(P * i / n, tmp);
            xs[i] = tmp[0];
            ys[i] = tmp[1];
        }
        xs[n] = xs[0];
        ys[n] = ys[0];
        setWaypointsLocal(xs, ys);
    }

    private void setWaypointsLocal(double[] xs, double[] ys) {
        int m = xs.length;
        double[] cum = new double[m];
        cum[0] = 0;
        for (int i = 1; i < m; i++) {
            cum[i] = cum[i - 1] + Math.hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1]);
        }
        if (cum[m - 1] < 20.0) return;
        wpX = xs;
        wpY = ys;
        wpCum = cum;
        wpPerim = cum[m - 1];
    }

    public boolean hasWaypoints() {
        return wpX != null && wpCum != null && wpPerim > 20.0;
    }

    private double parametricPerimeter() {
        return 2.0 * straight + 2.0 * Math.PI * radius;
    }

    /** 一圈周长（米）。 */
    public double perimeter() {
        return hasWaypoints() ? wpPerim : parametricPerimeter();
    }

    /** 是否位于弯道段（用于弯道降速）。 */
    public boolean isCurve(double d) {
        return curveFactor(d) > 0.15;
    }

    /**
     * 弯道进度因子 [0, 1]：直道为 0，弯心（弯道中点）为 1，平滑过渡。
     * 用于模拟真人弯道降速和弯心切内道习惯。
     */
    public double curveFactor(double d) {
        double P = parametricPerimeter();
        double t = mod(d, P);
        double L = straight;
        double arc = Math.PI * radius;
        if (t >= L && t < L + arc) {
            return Math.sin(Math.PI * (t - L) / arc);
        }
        if (t >= 2 * L + arc) {
            return Math.sin(Math.PI * (t - 2 * L - arc) / arc);
        }
        return 0.0;
    }

    private void parametricLocalAt(double d, double[] out) {
        double P = parametricPerimeter();
        double t = mod(d, P);
        double L = straight, R = radius;
        double arc = Math.PI * R;
        if (t < L) {
            out[0] = -L / 2.0 + t;
            out[1] = R;
        } else if (t < L + arc) {
            double a = (t - L) / R;
            out[0] = L / 2.0 + R * Math.sin(a);
            out[1] = R * Math.cos(a);
        } else if (t < 2 * L + arc) {
            double s = t - (L + arc);
            out[0] = L / 2.0 - s;
            out[1] = -R;
        } else {
            double a = (t - 2 * L - arc) / R;
            out[0] = -L / 2.0 - R * Math.sin(a);
            out[1] = -R * Math.cos(a);
        }
    }

    /** 局部平面坐标（米）写入 out[0]=x out[1]=y。 */
    public void localAt(double d, double[] out) {
        if (!hasWaypoints()) {
            parametricLocalAt(d, out);
            return;
        }
        double t = mod(d, wpPerim);
        int lo = 0, hi = wpCum.length - 1;
        while (lo + 1 < hi) {
            int mid = (lo + hi) >>> 1;
            if (wpCum[mid] <= t) lo = mid;
            else hi = mid;
        }
        double seg = wpCum[lo + 1] - wpCum[lo];
        double f = seg > 1e-6 ? (t - wpCum[lo]) / seg : 0.0;
        out[0] = wpX[lo] + (wpX[lo + 1] - wpX[lo]) * f;
        out[1] = wpY[lo] + (wpY[lo + 1] - wpY[lo]) * f;
    }

    /** 距离 d 处的经纬度写入 out[0]=lat out[1]=lng。 */
    public void geoAt(double d, double[] out) {
        double[] l = new double[2];
        localAt(d, l);
        double[] g = localToGeo(l[0], l[1]);
        out[0] = g[0];
        out[1] = g[1];
    }

    /** 局部平面 -> 经纬度。 */
    public double[] localToGeo(double x, double y) {
        double h = Math.toRadians(headingDeg);
        double east = x * Math.sin(h) + y * Math.cos(h);
        double north = x * Math.cos(h) - y * Math.sin(h);
        double lat = centerLat + north / M_PER_DEG_LAT;
        double lngScale = M_PER_DEG_LAT * Math.cos(Math.toRadians(centerLat));
        if (Math.abs(lngScale) < 1e-6) lngScale = 1e-6;
        double lng = centerLng + east / lngScale;
        return new double[]{lat, lng};
    }

    /** 经纬度 -> 局部平面（用于把真实定位吸附到跑道上）。 */
    public double[] geoToLocal(double lat, double lng) {
        double h = Math.toRadians(headingDeg);
        double north = (lat - centerLat) * M_PER_DEG_LAT;
        double lngScale = M_PER_DEG_LAT * Math.cos(Math.toRadians(centerLat));
        double east = (lng - centerLng) * lngScale;
        double x = east * Math.sin(h) + north * Math.cos(h);
        double y = east * Math.cos(h) - north * Math.sin(h);
        return new double[]{x, y};
    }

    /** 把任意经纬度投影到跑道上最近点，返回最近点的累计距离 d。 */
    public double snapDistance(double lat, double lng) {
        double[] p = geoToLocal(lat, lng);
        double best = 0, bestD = Double.MAX_VALUE;
        double P = perimeter();
        int N = 720;
        double[] q = new double[2];
        for (int i = 0; i <= N; i++) {
            double d = P * i / N;
            localAt(d, q);
            double dx = q[0] - p[0], dy = q[1] - p[1];
            double dd = dx * dx + dy * dy;
            if (dd < bestD) {
                bestD = dd;
                best = d;
            }
        }
        return best;
    }

    /** 局部坐标到最近跑道线的横向偏差（米，正为外侧）。 */
    public double lateralOffset(double x, double y) {
        double best = Double.MAX_VALUE, sign = 0;
        double P = perimeter();
        int N = 720;
        double[] q = new double[2];
        double[] q2 = new double[2];
        for (int i = 0; i <= N; i++) {
            double d = P * i / N;
            localAt(d, q);
            double dx = x - q[0], dy = y - q[1];
            double dd = dx * dx + dy * dy;
            if (dd < best) {
                best = dd;
                localAt(d + 0.5, q2);
                double tx = q2[0] - q[0], ty = q2[1] - q[1];
                double nx = -ty, ny = tx;
                sign = (dx * nx + dy * ny) >= 0 ? 1 : -1;
            }
        }
        return sign * Math.sqrt(best);
    }

    public static double mod(double a, double m) {
        double r = a % m;
        return r < 0 ? r + m : r;
    }

    /** 由两点求方位角（度，0-360）。 */
    public static double bearing(double lat1, double lng1, double lat2, double lng2) {
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dl = Math.toRadians(lng2 - lng1);
        double y = Math.sin(dl) * Math.cos(p2);
        double x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
        double b = Math.toDegrees(Math.atan2(y, x));
        return (b + 360.0) % 360.0;
    }

    /** 两点距离（米，haversine）。 */
    public static double dist(double lat1, double lng1, double lat2, double lng2) {
        double R = 6371000.0;
        double p1 = Math.toRadians(lat1), p2 = Math.toRadians(lat2);
        double dp = p2 - p1, dl = Math.toRadians(lng2 - lng1);
        double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
        return 2 * R * Math.asin(Math.min(1.0, Math.sqrt(a)));
    }
}
