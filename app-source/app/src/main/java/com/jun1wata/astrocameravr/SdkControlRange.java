package com.jun1wata.astrocameravr;

final class SdkControlRange {
    private static final int MAX_SLIDER_STEPS = 1000;
    final double min, max, step;

    private SdkControlRange(double min, double max, double step) {
        this.min = min;
        this.max = max;
        this.step = step;
    }

    static SdkControlRange from(double[] limits) {
        if (limits == null || limits.length != 3) return null;
        double min = limits[0], max = limits[1], step = limits[2];
        if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(step)
                || min < 0 || min >= max || step < 0 || step > max - min
                || (step > 0 && !Double.isFinite((max - min) / step))) return null;
        return new SdkControlRange(min, max, step);
    }

    int sliderMax() {
        return step == 0 ? MAX_SLIDER_STEPS : (int) Math.min(MAX_SLIDER_STEPS, lastStep());
    }

    private double lastStep() {
        return Math.floor((max - min) / step + 1e-8);
    }

    double valueAt(int progress, boolean logarithmic) {
        int sliderMax = sliderMax();
        double fraction = Math.max(0, Math.min(sliderMax, progress)) / (double) sliderMax;
        if (fraction == 0) return min;
        if (fraction == 1) return snap(max);
        double value = logarithmic && min > 0
                ? Math.exp(Math.log(min) + fraction * (Math.log(max) - Math.log(min)))
                : min + fraction * (max - min);
        return snap(value);
    }

    int progressFor(double value, boolean logarithmic) {
        if (!Double.isFinite(value)) return 0;
        value = Math.max(min, Math.min(max, value));
        double fraction = logarithmic && min > 0
                ? (Math.log(value) - Math.log(min)) / (Math.log(max) - Math.log(min))
                : (value - min) / (max - min);
        return (int) Math.round(fraction * sliderMax());
    }

    boolean contains(double value) {
        return Double.isFinite(value) && value >= min && value <= max && sameValue(value, snap(value));
    }

    double snap(double value) {
        double clamped = Math.max(min, Math.min(max, value));
        if (step == 0) return clamped;
        double index = Math.min(lastStep(), Math.rint((clamped - min) / step));
        return Math.min(max, min + index * step);
    }

    static double nudge(double current, double delta, double min, double max, SdkControlRange range) {
        double next = current + delta;
        return range == null ? Math.max(min, Math.min(max, next)) : range.snap(next);
    }

    static boolean sameValue(double requested, double actual) {
        return Double.isFinite(requested) && Double.isFinite(actual)
                && Math.abs(requested - actual) <= Math.max(1e-7, Math.ulp(requested) * 8);
    }
}
