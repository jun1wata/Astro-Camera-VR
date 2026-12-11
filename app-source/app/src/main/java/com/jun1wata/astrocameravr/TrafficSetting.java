package com.jun1wata.astrocameravr;

import java.util.Arrays;

final class TrafficSetting {
    static final int MAX = 80;
    static final int DEFAULT = 10;
    static final int UNAVAILABLE = -1;

    static int restore(int saved) {
        return saved >= 0 && saved <= MAX ? saved : DEFAULT;
    }

    static boolean hasRange(double min, double max, double step) {
        return Double.isFinite(min) && Double.isFinite(max) && Double.isFinite(step)
                && min >= 0 && min <= max && step >= 0;
    }

    static boolean allows(int value, double min, double max, double step) {
        if (!hasRange(min, max, step) || value < 0 || value > MAX
                || value < min || value > max) return false;
        if (step == 0) return true;
        double position = (value - min) / step;
        return Double.isFinite(position) && Math.abs(position - Math.rint(position)) <= 1e-6
                && Math.abs(min + Math.rint(position) * step - value) <= 1e-6;
    }

    static int[] choices(double min, double max, double step) {
        int[] result = new int[MAX + 1];
        int count = 0;
        for (int value = 0; value <= MAX; value++) {
            if (allows(value, min, max, step)) result[count++] = value;
        }
        return Arrays.copyOf(result, count);
    }

    static int nearest(int[] allowed, int desired) {
        int best = UNAVAILABLE;
        for (int value : allowed) {
            if (best == UNAVAILABLE || Math.abs(value - desired) < Math.abs(best - desired)) best = value;
        }
        return best;
    }

    static double readback(double sdkValue) {
        return Double.isFinite(sdkValue) && sdkValue >= 0 && sdkValue != 0xffff_ffffL ? sdkValue : Double.NaN;
    }

    static boolean accepted(int requested, int sdkResult, double readback) {
        return sdkResult == 0 && (!Double.isFinite(readback) || SdkControlRange.sameValue(requested, readback));
    }

    private TrafficSetting() {}
}
