package com.yg.campusrun;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 极简跑道预览 + 跑动小点动画。 */
public class TrackView extends View {

    private final Paint pInfield = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRail = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pCenterLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pStartLine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pDotInner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pRing = new Paint(Paint.ANTI_ALIAS_FLAG);

    private TrackPath track = new TrackPath();
    private float progress = 0f;
    private boolean animate = false;

    private final Path path = new Path();
    private final double[] tmpA = new double[2];
    private final double[] tmpB = new double[2];
    private final double[] tmpCur = new double[2];
    private float scale = 1f;
    private float ox = 0, oy = 0;
    private long lastFrame = 0;

    public TrackView(Context c) {
        super(c);
        pInfield.setStyle(Paint.Style.FILL);
        pInfield.setColor(0xFFFFF8E6);

        pRail.setStyle(Paint.Style.STROKE);
        pRail.setStrokeWidth(dp(15));
        pRail.setColor(0xFFF5E6B8);
        pRail.setStrokeJoin(Paint.Join.ROUND);

        pFill.setStyle(Paint.Style.STROKE);
        pFill.setStrokeWidth(dp(10));
        pFill.setColor(0xFFEDBA37);
        pFill.setStrokeJoin(Paint.Join.ROUND);

        pCenterLine.setStyle(Paint.Style.STROKE);
        pCenterLine.setStrokeWidth(dp(1.2f));
        pCenterLine.setColor(0xCCFFFFFF);
        pCenterLine.setPathEffect(new DashPathEffect(new float[]{dp(5), dp(6)}, 0));

        pStartLine.setStyle(Paint.Style.STROKE);
        pStartLine.setStrokeWidth(dp(2.6f));
        pStartLine.setColor(0xFF4AD7D1);

        pDot.setColor(0xFFFE4A49);
        pDot.setStyle(Paint.Style.FILL);

        pDotInner.setColor(0xFFFFFFFF);
        pDotInner.setStyle(Paint.Style.FILL);

        pRing.setStyle(Paint.Style.STROKE);
        pRing.setStrokeWidth(dp(2.2f));
        pRing.setColor(0x55FE4A49);
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    public void setTrack(TrackPath t) {
        this.track = t == null ? new TrackPath() : t;
        rebuild();
        invalidate();
    }

    public void setProgress(float p, int lap) {
        this.progress = p - (float) Math.floor(p);
        invalidate();
    }

    public void setAnimating(boolean a) {
        if (animate == a) return;
        animate = a;
        lastFrame = 0;
        if (a) postInvalidateOnAnimation();
    }

    private void rebuild() {
        int vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;
        double P = track.perimeter();
        int N = 240;
        float[] xs = new float[N], ys = new float[N];
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        float minY = Float.MAX_VALUE, maxY = -Float.MAX_VALUE;
        for (int i = 0; i < N; i++) {
            track.localAt(P * i / N, tmpCur);
            xs[i] = (float) tmpCur[0];
            ys[i] = (float) tmpCur[1];
            if (xs[i] < minX) minX = xs[i];
            if (xs[i] > maxX) maxX = xs[i];
            if (ys[i] < minY) minY = ys[i];
            if (ys[i] > maxY) maxY = ys[i];
        }
        float w = Math.max(1f, maxX - minX), h = Math.max(1f, maxY - minY);
        float pad = dp(20);
        float availW = Math.max(1, vw - pad * 2);
        float availH = Math.max(1, vh - pad * 2);
        scale = Math.min(availW / w, availH / h);
        ox = vw / 2f - (minX + maxX) / 2f * scale;
        oy = vh / 2f - (minY + maxY) / 2f * scale;

        path.reset();
        for (int i = 0; i < N; i++) {
            float fx = ox + xs[i] * scale, fy = oy + ys[i] * scale;
            if (i == 0) path.moveTo(fx, fy);
            else path.lineTo(fx, fy);
        }
        path.close();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        rebuild();
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (path.isEmpty()) rebuild();
        if (path.isEmpty()) return;

        c.drawPath(path, pInfield);
        c.drawPath(path, pRail);
        c.drawPath(path, pFill);
        c.drawPath(path, pCenterLine);

        // 起终点线
        track.localAt(0, tmpA);
        track.localAt(0.2, tmpB);
        float ax = ox + (float) tmpA[0] * scale, ay = oy + (float) tmpA[1] * scale;
        float bx = ox + (float) tmpB[0] * scale, by = oy + (float) tmpB[1] * scale;
        float dx = bx - ax, dy = by - ay;
        float len = (float) Math.hypot(dx, dy);
        if (len > 0) {
            float nx = -dy / len, ny = dx / len;
            float half = dp(7.2f);
            c.drawLine(ax - nx * half, ay - ny * half, ax + nx * half, ay + ny * half, pStartLine);
        }

        // 当前点
        double P = track.perimeter();
        track.localAt(P * progress, tmpCur);
        float cx = ox + (float) tmpCur[0] * scale, cy = oy + (float) tmpCur[1] * scale;
        c.drawCircle(cx, cy, dp(12f), pRing);
        c.drawCircle(cx, cy, dp(6.8f), pDot);
        c.drawCircle(cx, cy, dp(2.4f), pDotInner);

        if (animate) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (lastFrame != 0) {
                float dts = (now - lastFrame) / 1000f;
                progress += dts * 0.055f;
                if (progress >= 1f) progress -= 1f;
            }
            lastFrame = now;
            postInvalidateOnAnimation();
        }
    }
}
