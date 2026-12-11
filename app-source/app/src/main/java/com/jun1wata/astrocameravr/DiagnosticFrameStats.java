package com.jun1wata.astrocameravr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/** Counts outcomes on the existing capture worker without allocation in the frame loop. */
final class DiagnosticFrameStats {
    private final int[] codes = new int[32];
    private final long[] counts = new long[codes.length];
    private int codeCount;
    private long attempts, valid, sdkFailures, mismatches, consecutive, maximum, otherCodes;
    private long lastValidNs;

    void reset() {
        codeCount = 0;
        attempts = valid = sdkFailures = mismatches = consecutive = maximum = otherCodes = lastValidNs = 0;
    }

    void record(int result, boolean frameValid, long nowNs) {
        attempts++;
        int slot = 0;
        while (slot < codeCount && codes[slot] != result) slot++;
        if (slot < codeCount) counts[slot]++;
        else if (slot < codes.length) {
            codes[slot] = result;
            counts[slot] = 1;
            codeCount++;
        } else otherCodes++;
        if (frameValid) {
            valid++;
            consecutive = 0;
            lastValidNs = nowNs;
        } else {
            if (result == 0) mismatches++;
            else sdkFailures++;
            maximum = Math.max(maximum, ++consecutive);
        }
    }

    Map<String, Object> snapshot(boolean stoppedByStall) {
        var byResult = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < codeCount; i++) {
            byResult.add(Map.of("sdk_result", Integer.toUnsignedLong(codes[i]), "count", counts[i]));
        }
        var out = new LinkedHashMap<String, Object>();
        out.put("attempts", attempts);
        out.put("valid_frames", valid);
        out.put("sdk_return_counts", byResult);
        out.put("other_sdk_return_count", otherCodes);
        out.put("failed_attempts", attempts - valid);
        out.put("nonzero_sdk_returns", sdkFailures);
        out.put("consecutive_failures", consecutive);
        out.put("max_consecutive_failures", maximum);
        out.put("format_mismatches", mismatches);
        out.put("last_valid_elapsed_realtime_ms", lastValidNs == 0 ? null : lastValidNs / 1_000_000);
        out.put("stopped_by_stall", stoppedByStall);
        return out;
    }
}
