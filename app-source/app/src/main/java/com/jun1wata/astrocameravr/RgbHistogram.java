package com.jun1wata.astrocameravr;

import android.os.Bundle;
import android.os.SystemClock;

import java.nio.ByteBuffer;

/** Only used on the existing camera worker. The direct source buffer belongs to the SDK poll. */
final class RgbHistogram {
    private final HistogramUpdate update = new HistogramUpdate();
    private final ByteBuffer counters = ByteBuffer.allocateDirect(HistogramUpdate.COUNT * Integer.BYTES);
    private final int[] output = new int[HistogramUpdate.COUNT];
    private int epoch;

    static {
        System.loadLibrary("qhypreview");
    }

    void visibility(boolean visible, int epoch) {
        update.visibility(visible);
        this.epoch = epoch;
    }
    void start() { update.start(); }
    void stop() { update.stop(); }
    boolean due(long now) { return update.due(now); }

    Bundle collect(ByteBuffer raw, int width, int height, BayerDetection.Pattern phase, long now,
                   long frame, long trial, int bits) {
        long begin = SystemClock.elapsedRealtimeNanos();
        // The verified SDK RAW8/1ch frame has contiguous rows (metadata width in bytes).
        boolean monochrome = phase == null;
        var raw16 = bits == 16 ? AsiRawHistogram.sample(raw, width, height, monochrome ? -1 : phase.redY == 0 ? (phase.redX == 0 ? 0 : 2) : (phase.redX == 0 ? 3 : 1), 2) : null;
        int cells = raw16 != null ? raw16.cells() : monochrome ? MonoHistogram.sample(raw, width, height, output)
                : ((width + 14) / 16) * ((height + 14) / 16);
        long histogramNs = (raw16 != null || monochrome) ? SystemClock.elapsedRealtimeNanos() - begin
                : sampleRaw(raw, width, height, width, phase.redX, phase.redY, counters, output);
        long nativeCallNs = SystemClock.elapsedRealtimeNanos() - begin;
        if (histogramNs < 0 || cells <= 0) return null;
        Bundle result = new Bundle();
        result.putIntArray("bins", raw16 != null ? raw16.bins() : output);
        result.putInt("sampleBits", bits);
        result.putInt("cells", cells);
        result.putBoolean("monochrome", monochrome);
        result.putLong("histogramNs", histogramNs);
        result.putLong("jniNs", Math.max(0, nativeCallNs - histogramNs));
        result.putLong("intervalMs", update.record(now));
        result.putInt("epoch", epoch);
        result.putLong("frame", frame);
        result.putLong("trial", trial);
        return result;
    }

    private static native long sampleRaw(ByteBuffer raw, int width, int height, int stride, int redX, int redY,
                                         ByteBuffer counters, int[] output);
}
