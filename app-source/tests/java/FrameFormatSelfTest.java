package com.jun1wata.astrocameravr;

public final class FrameFormatSelfTest {
    public static void main(String[] args) {
        var roi = new FrameFormat.Rect(482, 0, 2892, 2180);
        var planned = FrameFormat.packed(2892, 2180, 8, 1, roi, 1, 1,
                BayerDetection.Pattern.RGGB, BayerDetection.Basis.OUTPUT, 0);
        assert planned != null && planned.payloadBytes() == 6304560 && planned.stride() == 2892;
        assert planned.roi().equals(roi) && planned.bayerBasis() == BayerDetection.Basis.OUTPUT && planned.readMode() == 0;
        assert planned.received(new int[]{2892, 2180, 8, 1}) == planned;
        int[] unexpected = {1446, 1090, 16, 3};
        assert !planned.matches(unexpected);
        var observed = planned.received(unexpected);
        assert observed != null && observed.payloadBytes() == 1446 * 1090 * 6 && observed.bayer() == null;
        assert FrameFormat.packed(0, 2180, 8, 1, roi, 1, 1, null, null, 0) == null;
        assert FrameFormat.packed(Integer.MAX_VALUE, Integer.MAX_VALUE, 16, 3, roi, 1, 1, null, null, 0) == null;
        assert FrameFormat.packed(12_000_000, 1, 16, 3, roi, 1, 1, null, null, 0) == null;
        assert FrameFormat.packed(12_000_000, 1, 8, 1, roi, 1, 1, null, null, 0) != null;
        assert FrameFormat.packed(12_000_001, 1, 8, 1, roi, 1, 1, null, null, 0) == null;
        assert planned.received(new int[]{2892, 2180, 12, 1}) == null;
        assert planned.received(new int[]{2892, 2180, 8, -1}) == null;
        var still = planned.received(new int[]{2892, 2180, 16, 1});
        assert still != null && still.payloadBytes() == 12609120 && still.stride() == 5784;
        assert still.allowsStillSdkBytes(12609120) && !still.allowsStillSdkBytes(6304560);
        assert !still.allowsSdkBytes(12609120) && !observed.allowsStillSdkBytes(observed.payloadBytes());
        assert still.allowsLiveSdkBytes(36078720) && planned.allowsLiveSdkBytes(36078720);
        assert !still.allowsLiveSdkBytes(still.payloadBytes() - 1L);
        assert !still.allowsLiveSdkBytes(FrameFormat.MAX_SDK_BYTES + 1L);
        assert !observed.allowsLiveSdkBytes(observed.payloadBytes());
        System.out.println("FrameFormatSelfTest PASS: original RAW8 geometry, mismatch, bounds and overflow");
    }
}

