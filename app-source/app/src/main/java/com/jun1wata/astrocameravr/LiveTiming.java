package com.jun1wata.astrocameravr;

import java.util.Arrays;

/** Fixed-size window for capture-worker measurements. No allocation per frame. */
final class LiveTiming {
    private final long[] durationBuckets = new long[64];
    private long lastValidNs, firstInvalidNs;
    private long calls, returnedZero, validFrames, elapsedNs, longestNs;
    private long gaps, gapSumNs, longestGapNs;
    private long previews, previewWallNs, previewCpuNs;

    void reset() {
        lastValidNs = firstInvalidNs = 0;
        clearWindow();
    }

    void recordCall(long durationNs, long finishedNs, int result, boolean valid) {
        calls++;
        if (result == 0) returnedZero++;
        elapsedNs += durationNs;
        longestNs = Math.max(longestNs, durationNs);
        durationBuckets[Long.SIZE - Long.numberOfLeadingZeros(durationNs)]++;
        if (valid) {
            validFrames++;
            if (lastValidNs != 0) {
                long gap = finishedNs - lastValidNs;
                gaps++;
                gapSumNs += gap;
                longestGapNs = Math.max(longestGapNs, gap);
            }
            lastValidNs = finishedNs;
            firstInvalidNs = 0;
        } else if (firstInvalidNs == 0) {
            firstInvalidNs = finishedNs;
        }
    }

    void recordPreview(long wallNs, long cpuNs) {
        previews++;
        previewWallNs += wallNs;
        previewCpuNs += cpuNs;
    }

    record Window(long calls, long returnedZero, long validFrames, long avgCallNs, long maxCallNs,
                  long p95UpperNs, long gapCount, long avgGapNs, long maxGapNs, long invalidRunNs,
                  long previews, long avgPreviewWallNs, long avgPreviewCpuNs) {}

    Window sample(long nowNs) {
        Window result = new Window(calls, returnedZero, validFrames, mean(elapsedNs, calls), longestNs,
                percentile95Upper(), gaps, mean(gapSumNs, gaps), longestGapNs,
                firstInvalidNs == 0 ? 0 : Math.max(0, nowNs - firstInvalidNs),
                previews, mean(previewWallNs, previews), mean(previewCpuNs, previews));
        clearWindow();
        return result;
    }

    private long percentile95Upper() {
        if (calls == 0) return 0;
        long rank = calls - calls / 20;
        long seen = 0;
        for (int bucket = 0; bucket < durationBuckets.length; bucket++) {
            seen += durationBuckets[bucket];
            if (seen >= rank) return Math.min(longestNs, (1L << bucket) - 1);
        }
        return longestNs;
    }

    private void clearWindow() {
        Arrays.fill(durationBuckets, 0);
        calls = returnedZero = validFrames = elapsedNs = longestNs = 0;
        gaps = gapSumNs = longestGapNs = 0;
        previews = previewWallNs = previewCpuNs = 0;
    }

    private static long mean(long total, long count) {
        return count == 0 ? 0 : total / count;
    }
}
