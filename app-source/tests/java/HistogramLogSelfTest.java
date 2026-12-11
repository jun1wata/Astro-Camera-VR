package com.jun1wata.astrocameravr;

import java.util.Arrays;
import java.util.Locale;

public final class HistogramLogSelfTest {
    public static void main(String[] args) {
        int[] bins = new int[HistogramUpdate.COUNT];
        float[] heights = new float[bins.length];
        Arrays.fill(heights, Float.NaN);
        assert HistogramUpdate.logHeights(bins, false, heights) == 0;
        for (float height : heights) assert height == 0f;

        int[] sample = {0, 1, 10, 100, 1_000, 10_000, 100_000, 1_000_000};
        System.arraycopy(sample, 0, bins, 0, sample.length);
        bins[256] = 10_000;
        bins[512] = 1;
        bins[767] = -10;
        int[] before = bins.clone();
        assert HistogramUpdate.logHeights(bins, false, heights) == 1_000_000;
        compare(bins, heights, bins.length, 1_000_000);
        for (int index = 1; index < sample.length; index++) {
            assert heights[index - 1] < heights[index];
        }
        assert heights[256] == heights[5] && heights[512] == heights[1];
        assert heights[1] > 0.05f && heights[1] > 1f / 1_000_000;
        assert heights[7] == 1f;
        assert Arrays.equals(before, bins);

        Arrays.fill(bins, 0);
        bins[255] = 20;
        bins[767] = Integer.MAX_VALUE;
        Arrays.fill(heights, Float.NaN);
        assert HistogramUpdate.logHeights(bins, true, heights) == 20;
        compare(bins, heights, 256, 20);
        assert heights[255] == 1f && Float.isNaN(heights[256]);

        // Maximum supported frame size and the full range of the bin's int representation.
        for (int peak : new int[]{FrameFormat.MAX_PIXELS, Integer.MAX_VALUE}) {
            bins[32] = 1;
            bins[767] = peak;
            assert HistogramUpdate.logHeights(bins, false, heights) == peak;
            assert heights[767] == 1f;
            compare(bins, heights, bins.length, peak);
        }
        System.out.println("HistogramLog: zero/empty, monotonic log10 reference, shared RGB peak, mono, weak peaks, bounds and unchanged bins PASS");
        measure(bins, heights);
    }

    private static void compare(int[] bins, float[] heights, int limit, int peak) {
        for (int index = 0; index < limit; index++) {
            float height = heights[index];
            assert Float.isFinite(height) && height >= 0f && height <= 1f;
            double reference = bins[index] <= 0 ? 0 : Math.log10(1d + bins[index]) / Math.log10(1d + peak);
            assert Math.abs(height - reference) <= 1e-7 : index + ": " + height + " vs " + reference;
        }
    }

    private static void measure(int[] bins, float[] heights) {
        for (int index = 0; index < bins.length; index++) bins[index] = (31 * index) % 6_277 + 1;
        for (int i = 0; i < 5_000; i++) HistogramUpdate.logHeights(bins, false, heights);
        long[] durations = new long[2_000];
        for (int i = 0; i < durations.length; i++) {
            long start = System.nanoTime();
            HistogramUpdate.logHeights(bins, false, heights);
            durations[i] = System.nanoTime() - start;
        }
        Arrays.sort(durations);
        System.out.printf(Locale.ROOT,
                "HOST log heights 768 bins medianUs=%.3f p95Us=%.3f maxUs=%.3f updates=%d%n",
                (durations[999] + durations[1000]) / 2_000.0, durations[1899] / 1_000.0,
                durations[1999] / 1_000.0, durations.length);
    }
}
