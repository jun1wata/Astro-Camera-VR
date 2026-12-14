package com.jun1wata.astrocameravr;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;

/** A fixed-axis plot; only measurement results change its RGB paths. */
final class RgbHistogramView extends View {
    private static final int[] TICKS = {0, 64, 128, 192, 255};
    private static final String[] TICK_TEXT = {"0", "64", "128", "192", "255"};
    private static final int[] COLORS = {0xffff6666, 0xff68da80, 0xff77aaff};
    private static final String[] CHANNEL = {"R ", "G ", "B "};
    private static final String[] EMPTY_SATURATION = {"R —", "G —", "B —"};
    private static final String AXIS_LABEL = AppText.get(R.string.histogram_rgb_axis);
    private static final String[] TICK_TEXT_16={"0","16384","32768","49152","65535"};
    private int sampleBits=8;
    private final Paint ink = new Paint();
    private final Path[] paths = {new Path(), new Path(), new Path()};
    private final float[] x = new float[HistogramUpdate.BINS];
    private final float[] heights = new float[HistogramUpdate.COUNT];
    private final int[] totals = new int[3];
    private final String[] saturation = {"R —", "G —", "B —"};
    private final float[] grid = new float[(TICKS.length + 3) * 4];
    private final HistogramUpdate update = new HistogramUpdate();
    private final float unit;
    private final float[] tickX = new float[TICKS.length];
    private float left, right, top, bottom;
    private int[] bins;
    private long frame, trial, receivedAt, histogramNs, jniNs, interval, ipcNs, javaNs;
    private boolean measureDraw, visible, monochrome;
    private String title = AppText.get(R.string.histogram_waiting);
    private String axisLabel = AXIS_LABEL;
    private Runnable windowVisibility;

    RgbHistogramView(Context context) {
        super(context);
        unit = getResources().getDisplayMetrics().density;
        setBackgroundColor(Color.BLACK);
        setContentDescription(AppText.get(R.string.histogram_accessibility));
        ink.setTextSize(12 * unit);
    }

    void setVisibilityListener(Runnable listener) { windowVisibility = listener; }

    @Override protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (windowVisibility != null) windowVisibility.run();
    }

    void setMeasuring(boolean visible) {
        this.visible = visible;
        update.visibility(visible);
        if (!visible) measureDraw = false;
        else invalidate();
    }

    void session(boolean live, boolean supported, boolean connected, boolean stalled, boolean mono) {
        if (!connected) {
            clear();
            return;
        }
        if (mono != monochrome) clear();
        monochrome = mono;
        supported |= mono;
        if (live && !stalled && supported) update.start();
        else {
            update.stop();
            measureDraw = false;
        }
        title = (mono ? AppText.get(R.string.histogram_mono_prefix) : AppText.get(R.string.histogram_rgb_prefix)) + (!supported ? AppText.get(R.string.histogram_cfa_unknown)
                : stalled ? AppText.get(R.string.histogram_stalled) : live ? "LIVE" : AppText.get(R.string.histogram_idle));
        invalidate();
    }

    void clear() {
        update.clear();
        bins = null;
        sampleBits=8;
        monochrome = false;
        measureDraw = false;
        title = AppText.get(R.string.histogram_waiting);
        axisLabel = AXIS_LABEL;
        invalidate();
    }

    boolean accept(Bundle data, long currentTrial, int currentEpoch) {
        long enter = SystemClock.elapsedRealtimeNanos();
        long incomingTrial = data.getLong("trial");
        if (!update.accepts(currentTrial, incomingTrial, currentEpoch, data.getInt("epoch"))) return false;
        int[] snapshot = data.getIntArray("bins");
        int cells = data.getInt("cells");
        if (snapshot == null || snapshot.length != HistogramUpdate.COUNT || cells <= 0
                || monochrome != data.getBoolean("monochrome")) return false;
        bins = snapshot;
        sampleBits=data.getInt("sampleBits",8);
        totals[0] = cells;
        totals[1] = monochrome ? 0 : 2 * cells;
        totals[2] = monochrome ? 0 : cells;
        int maxCount = HistogramUpdate.logHeights(bins, monochrome, heights);
        axisLabel = (monochrome ? AppText.get(R.string.histogram_gray_axis) : AXIS_LABEL) + AppText.get(R.string.histogram_max) + maxCount;
        for (int color = 0; color < 3; color++) {
            saturation[color] = (monochrome ? "Y " : CHANNEL[color]) + HistogramUpdate.saturation(
                    bins[(color + 1) * HistogramUpdate.BINS - 1], totals[color]);
        }
        rebuildPaths();
        update.record(enter / 1_000_000);
        frame = data.getLong("frame");
        trial = incomingTrial;
        histogramNs = data.getLong("histogramNs");
        jniNs = data.getLong("jniNs");
        interval = data.getLong("intervalMs");
        ipcNs = enter - data.getLong("sentNs");
        receivedAt = enter;
        javaNs = SystemClock.elapsedRealtimeNanos() - enter;
        measureDraw = true;
        invalidate();
        return true;
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        left = 13 * unit;
        right = Math.max(left, w - left);
        top = 43 * unit;
        bottom = Math.max(top, h - 41 * unit);
        for (int i = 0; i < x.length; i++) x[i] = left + (right - left) * i / 255f;
        for (int i = 0; i < TICKS.length; i++) {
            tickX[i] = x[TICKS[i]];
            grid[i * 4] = tickX[i];
            grid[i * 4 + 1] = top;
            grid[i * 4 + 2] = tickX[i];
            grid[i * 4 + 3] = bottom;
        }
        for (int i = 0; i < 3; i++) {
            int index = (TICKS.length + i) * 4;
            grid[index] = left;
            grid[index + 1] = top + (bottom - top) * i / 2f;
            grid[index + 2] = right;
            grid[index + 3] = grid[index + 1];
        }
        rebuildPaths();
    }

    private void rebuildPaths() {
        for (int color = 0; color < 3; color++) {
            Path path = paths[color];
            path.rewind();
            if (bins == null || (monochrome && color > 0)) continue;
            int offset = color * HistogramUpdate.BINS;
            for (int dn = 0; dn < HistogramUpdate.BINS; dn++) {
                float y = bottom - (bottom - top) * heights[offset + dn];
                if (dn == 0) path.moveTo(x[dn], y);
                else path.lineTo(x[dn], y);
            }
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (!visible) return;
        long begin = measureDraw ? SystemClock.elapsedRealtimeNanos() : 0;
        ink.setStrokeWidth(1);
        ink.setColor(0xff383838);
        canvas.drawLines(grid, ink);
        ink.setColor(0xff909090);
        canvas.drawLine(right, top, right, bottom, ink);
        if (update.hasSnapshot()) {
            ink.setStyle(Paint.Style.STROKE);
            ink.setStrokeWidth(Math.max(1f, unit));
            // Additive composition lets coincident color curves remain identifiable.
            ink.setBlendMode(android.graphics.BlendMode.PLUS);
            for (int color = 0; color < (monochrome ? 1 : 3); color++) {
                ink.setColor(monochrome ? Color.WHITE : COLORS[color]);
                canvas.drawPath(paths[color], ink);
            }
            ink.setBlendMode(null);
        }
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(0xffe0e0e0);
        ink.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(title, left, 16 * unit, ink);
        canvas.drawText(axisLabel, left, 34 * unit, ink);
        for (int i = 0; i < TICKS.length; i++) {
            ink.setTextAlign(i == 0 ? Paint.Align.LEFT : i == TICKS.length - 1 ? Paint.Align.RIGHT : Paint.Align.CENTER);
            canvas.drawText((sampleBits==16?TICK_TEXT_16:TICK_TEXT)[i], tickX[i], bottom + 14 * unit, ink);
        }
        ink.setTextAlign(Paint.Align.LEFT);
        canvas.drawText(AppText.get(sampleBits==16 ? R.string.asi_histogram_clipping16 : R.string.histogram_clipping), left, bottom + 26 * unit, ink);
        for (int color = 0; color < (monochrome ? 1 : 3); color++) {
            ink.setColor(monochrome ? Color.WHITE : COLORS[color]);
            String value = bins == null ? (monochrome ? "Y —" : EMPTY_SATURATION[color]) : saturation[color];
            canvas.drawText(value, left + (right - left) * color / 3f, bottom + 39 * unit, ink);
        }
        if (begin != 0) {
            long renderNs = SystemClock.elapsedRealtimeNanos() - begin;
            measureDraw = false;
            Log.i("QHYStage3", "ui RGB_HISTOGRAM_PERF frame=" + frame + " trial=" + trial
                    + " histogramUs=" + histogramNs / 1000 + " jniUs=" + jniNs / 1000
                    + " ipcUs=" + ipcNs / 1000 + " javaUs=" + javaNs / 1000
                    + " drawQueueUs=" + (begin - receivedAt) / 1000 + " renderUs=" + renderNs / 1000
                    + " updateIntervalMs=" + interval + " visible=true");
        }
    }
}
