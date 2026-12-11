package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

public final class DynamicPreviewSelfTest {
    public static void main(String[] args) {
        checkSize(1920, 1080, 2073600);
        checkSize(2892, 2180, 6304560);
        checkSize(3856, 2180, 8406080);
        assert FrameFormat.packed(Integer.MAX_VALUE, Integer.MAX_VALUE, 8, 3, null, 1, 1, null, null, 0) == null;
        assert FrameFormat.packed(12000001, 1, 8, 1, null, 1, 1, null, null, 0) == null;

        var e = PreviewLayout.fit(1446, 1090, 1446, 1090);
        assert e.width() == 1446 && e.height() == 1090 && e.bytes() == 6304560;
        var narrow = PreviewLayout.fit(960, 540, 600, 1090);
        assert narrow.width() == 600 && narrow.height() == 337;
        assert Math.abs(narrow.height() - narrow.width() * 540.0 / 960) < 1;
        var portrait = PreviewLayout.fit(540, 960, 1446, 700);
        assert portrait.height() == 700 && portrait.width() == 393;
        assert new PreviewLayout(1, 1, Integer.MAX_VALUE, Integer.MAX_VALUE).bytes() == 0;
        assert PreviewLayout.fit(1, 1, 0, 50) == null;

        var image = new byte[1920 * 1080];
        java.util.Arrays.fill(image, (byte) 173);
        ZoomResampler sample = new ZoomResampler();
        // Exercise reduction with more than three tap samples along an axis.
        for (double scale : new double[]{.5, 1, 2, 4}) {
            ZoomViewport zoom = ZoomViewport.centered(scale, 960, 540, 1920, 1080, 240, 135);
            IntBuffer out = IntBuffer.allocate(240 * 135);
            sample.render(ByteBuffer.wrap(image), zoom, out, null);
            assert out.position() == out.capacity();
            for (int i = 0; i < out.capacity(); i++) assert out.get(i) == 0xffadadad;
            var picture = new ZoomCenter.Picture(104, 68, 344, 203, zoom);
            assert picture.pick(224, 135.5f).equals(new ZoomCenter.RawPoint(960, 540));
            assert picture.pick(344, 135.5f) == null;
        }
        assert (BayerDetection.toOutput(BayerDetection.Pattern.RGGB,
                BayerDetection.Basis.SENSOR, 7, 8, 1920, 1080, false, false) == BayerDetection.Pattern.GRBG);

        var lease = new PreviewLease();
        assert lease.nextGeneration() == 1 && !PreviewLease.matches(0, 0);
        lease.publish();
        lease.sent(12);
        assert !lease.acknowledge(0, 12) && !lease.acknowledge(1, 13);
        boolean refused = false;
        try { lease.publish(); } catch (IllegalStateException expected) { refused = true; }
        assert refused && lease.generation() == 1;
        assert lease.acknowledge(1, 12);
        // A failed candidate allocation never commits the proposed mapping.
        long proposal = lease.nextGeneration();
        assert lease.generation() == 1 && !PreviewLease.matches(proposal, lease.generation());
        lease.publish();
        assert !PreviewLease.isNewer(1, lease.generation()) && !PreviewLease.matches(1, lease.generation());
        lease.sent(13);
        assert !lease.acknowledge(1, 13) && lease.acknowledge(2, 13);
        System.out.println("DynamicPreviewSelfTest PASS: ROI payloads, layout/zoom, CFA parity, mapping generation and bounds");
    }

    private static void checkSize(int width, int height, int bytes) {
        FrameFormat f = FrameFormat.packed(width, height, 8, 1, new FrameFormat.Rect(0, 0, width, height),
                1, 1, BayerDetection.Pattern.RGGB, BayerDetection.Basis.OUTPUT, 0).withGenerations(42, 2);
        assert f.payloadBytes() == bytes && f.stride() == width;
        assert f.connectionGeneration() == 42 && f.formatGeneration() == 2;
        assert f.allowsSdkBytes(bytes) && f.allowsSdkBytes(FrameFormat.MAX_SDK_BYTES);
        assert !f.allowsSdkBytes(bytes - 1) && !f.allowsSdkBytes(FrameFormat.MAX_SDK_BYTES + 1L);
        assert !f.matches(new int[]{width, height, 16, 1});
        assert !f.received(new int[]{width, height, 16, 1}).allowsSdkBytes(bytes*2L);
    }
}

