package com.jun1wata.astrocameravr;

import java.time.Instant;
import java.time.ZoneId;

public class CaptureSaveLayoutSelfTest {
    public static void main(String[] args) {
        ZoneId tokyo = ZoneId.of("Asia/Tokyo");
        if (!CaptureSaveLayout.folder(Instant.parse("2026-12-02T14:59:59.999Z"), tokyo).equals("2026-12-02"))
            throw new AssertionError("before midnight");
        if (!CaptureSaveLayout.folder(Instant.parse("2026-12-02T15:00:00Z"), tokyo).equals("2026-12-03"))
            throw new AssertionError("after midnight JST");
        CaptureSaveLayout.CaptureFps fps = new CaptureSaveLayout.CaptureFps();
        long base = 17_000_000_000L;
        fps.record(base);
        check(fps.fps(), 0, "first frame");
        for (int i = 1; i <= 5000; i++) {
            fps.record(base + i * 100_000_000L);
            check(fps.fps(), 10, "steady 10 fps through wraparound");
        }
        long time = base + 5000 * 100_000_000L;
        for (int i = 1; i <= 15; i++) {
            fps.record(time + i * 200_000_000L);
            check(fps.fps(), (30 - i) / 3.0, "3 second transition to steady 5 fps");
        }
        fps.record(time + 7_000_000_000L);
        check(fps.fps(), 0, "long gap discards prior window");
        fps.reset();
        fps.record(base);
        check(fps.fps(), 0, "reset isolates recordings");
        for (int i = 1; i <= 60; i++)
            fps.record(base + i * 100_000_000L + (i % 2 == 0 ? 0 : 7_000_000L));
        check(fps.fps(), 10, "steady cadence with alternating frame jitter");
        System.out.println("Drive date rollover and 3 second capture FPS PASS");
    }

    private static void check(double actual, double expected, String label) {
        if (Math.abs(actual - expected) > 1e-9)
            throw new AssertionError(label + ": " + actual + " != " + expected);
    }
}
