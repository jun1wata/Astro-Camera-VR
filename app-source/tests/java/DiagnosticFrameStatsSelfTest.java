package com.jun1wata.astrocameravr;

import java.util.List;
import java.util.Map;

public final class DiagnosticFrameStatsSelfTest {
    public static void main(String[] args) {
        var stats = new DiagnosticFrameStats();
        var log = new CameraDiagnostics();
        log.reset(0);
        stats.record(-1, false, 1_000_000);
        stats.record(-1, false, 2_000_000);
        stats.record(0, false, 3_000_000);
        stats.record(0, true, 4_000_000);
        stats.record(9, false, 5_000_000);
        log.add("first_frame_attempt", "observed", 4294967295L, 1, 0, "format_or_sdk_pending");
        assert log.firstFailure() == null;
        var shot = stats.snapshot(false);
        assert shot.get("attempts").equals(5L) && shot.get("valid_frames").equals(1L);
        assert shot.get("nonzero_sdk_returns").equals(3L) && shot.get("format_mismatches").equals(1L);
        assert shot.get("failed_attempts").equals(4L) && shot.get("max_consecutive_failures").equals(3L);
        assert shot.get("consecutive_failures").equals(1L) && shot.get("last_valid_elapsed_realtime_ms").equals(4L);
        assert shot.get("sdk_return_counts").equals(List.of(Map.of("sdk_result", 4294967295L, "count", 2L),
                Map.of("sdk_result", 0L, "count", 2L), Map.of("sdk_result", 9L, "count", 1L)));
        assert shot.get("stopped_by_stall").equals(false);
        log.add("live_frame_stall", "failed", 9L, 100, 95, "consecutive_errors");
        assert log.firstFailure().stage().equals("live_frame_stall");
        assert stats.snapshot(true).get("stopped_by_stall").equals(true);
        stats.reset();
        assert stats.snapshot(false).get("last_valid_elapsed_realtime_ms") == null;
        for (int i = 1; i <= 34; i++) stats.record(i, false, i);
        assert stats.snapshot(true).get("other_sdk_return_count").equals(2L);
        System.out.println("Diagnostic frame returns, mismatches, consecutive failures and actual stall PASS");
    }
}
