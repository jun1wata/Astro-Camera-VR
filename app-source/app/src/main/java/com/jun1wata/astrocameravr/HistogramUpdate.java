package com.jun1wata.astrocameravr;

/** Shared UI/worker state rules. Only valid SDK frames can advance the worker clock. */
final class HistogramUpdate {
    static final int BINS = 256;
    static final int COUNT = 3 * BINS;
    static final long INTERVAL_MS = 1000;

    private boolean active;
    private boolean visible;
    private boolean hasSnapshot;
    private long lastUpdate = -1;

    void start() {
        active = true;
        lastUpdate = -1;
    }

    void stop() { active = false; }
    void clear() {
        stop();
        hasSnapshot = false;
        lastUpdate = -1;
    }
    void visibility(boolean value) { visible = value; }
    boolean due(long now) {
        return active && visible && (lastUpdate < 0 || now - lastUpdate >= INTERVAL_MS);
    }
    long record(long now) {
        long interval = lastUpdate < 0 ? 0 : now - lastUpdate;
        lastUpdate = now;
        hasSnapshot = true;
        return interval;
    }
    boolean hasSnapshot() { return hasSnapshot; }
    boolean accepts(long currentTrial, long incomingTrial, int currentEpoch, int incomingEpoch) {
        return active && visible && currentTrial != 0 && currentTrial == incomingTrial && currentEpoch == incomingEpoch;
    }

    /** Fill only the plotted channels. The largest raw bin count is shared by all RGB paths. */
    static int logHeights(int[] bins, boolean monochrome, float[] heights) {
        int limit = monochrome ? BINS : COUNT;
        int maxCount = 0;
        for (int index = 0; index < limit; index++) {
            maxCount = Math.max(maxCount, bins[index]);
        }
        double logMax = Math.log1p(maxCount);
        for (int index = 0; index < limit; index++) {
            int count = bins[index];
            heights[index] = count > 0 ? (float) (Math.log1p(count) / logMax) : 0f;
        }
        return maxCount;
    }

    static String saturation(int saturated, int total) {
        if (total <= 0) return "—";
        if (saturated == 0) return "0.00%";
        long hundredths = (saturated * 10_000L + total / 2L) / total;
        if (hundredths == 0) return "<0.01% (" + saturated + ")";
        long fraction = hundredths % 100;
        return hundredths / 100 + "." + (fraction < 10 ? "0" : "") + fraction + "%";
    }
}
