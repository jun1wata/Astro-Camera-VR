package com.jun1wata.astrocameravr;

public final class LiveTimingSelfTest {
    public static void main(String[] args) {
        var timing = new LiveTiming();
        assert timing.sample(1).calls() == 0;
        for (int i = 1; i <= 19; i++) timing.recordCall(32, i * 1000, 0, true);
        timing.recordCall(500, 20_000, -1, false);
        var full = timing.sample(25_000);
        assert full.calls() == 20 && full.returnedZero() == 19 && full.validFrames() == 19;
        assert full.avgCallNs() == 55 && full.maxCallNs() == 500 && full.p95UpperNs() == 63;
        assert full.gapCount() == 18 && full.avgGapNs() == 1_000 && full.invalidRunNs() == 5_000;
        timing.recordCall(40, 27_000, 0, false);
        var badFormat = timing.sample(30_000);
        assert badFormat.calls() == 1 && badFormat.returnedZero() == 1 && badFormat.validFrames() == 0;
        assert badFormat.invalidRunNs() == 10_000;
        timing.recordCall(0, 31_000, 0, true);
        timing.recordPreview(800, 530);
        timing.recordPreview(600, 470);
        var recovered = timing.sample(32_000);
        assert recovered.gapCount() == 1 && recovered.maxGapNs() == 12_000 && recovered.invalidRunNs() == 0;
        assert recovered.p95UpperNs() == 0 && recovered.previews() == 2;
        assert recovered.avgPreviewWallNs() == 700 && recovered.avgPreviewCpuNs() == 500;
        timing.reset();
        timing.recordCall(2, 33_000, 0, true);
        assert timing.sample(34_000).gapCount() == 0;
        System.out.println("LiveTimingSelfTest PASS: fixed buckets, invalid format, sample boundaries and trial reset");
    }
}
