package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;

// Owned by the capture worker. The camera process lifetime also bounds these buffers.
final class DebayerPreview {
    private final ByteBuffer rgb;
    final long[] processUs = new long[5];
    private long rgbFrame = -1;
    private int rgbPattern = -1;
    BayerDetection.Pattern autoPattern;
    boolean color, reusedRgb;

    static { System.loadLibrary("qhypreview"); }

    static native boolean display16(ByteBuffer raw16, ByteBuffer display, int pixels, int shift);

    DebayerPreview(int rawBytes) {
        rgb = ByteBuffer.allocateDirect(Math.multiplyExact(rawBytes, 3));
    }

    void resetFrame() {
        rgbFrame = -1;
    }

    boolean fits(int payload) { return rgb.capacity() / 3 >= payload; }
    long allocatedBytes() { return rgb.capacity(); }

    String mode() { return color ? "color" : "mono"; }

    boolean render(ByteBuffer raw, ByteBuffer output, ZoomViewport viewport, long frame, int[] gamma,
                   int[] colorLut) {
        // Ordinals match Bayer in preview_pipeline.hpp. Use the configured phase at the ROI origin.
        int pattern = autoPattern.ordinal();
        reusedRgb = rgbFrame == frame && rgbPattern == pattern;
        ByteBuffer input = reusedRgb ? null : raw;
        boolean ok = process(input, rgb, output, pattern, viewport.rawWidth(), viewport.rawHeight(),
                viewport.outputWidth(), viewport.outputHeight(), viewport.scaleX(), viewport.scaleY(),
                viewport.left(), viewport.top(),
                color, gamma, processUs, colorLut);
        if (ok) {
            rgbFrame = frame;
            rgbPattern = pattern;
        } else {
            resetFrame();
        }
        return ok;
    }

    private static native boolean process(ByteBuffer raw, ByteBuffer rgb, ByteBuffer output, int pattern,
            int rawWidth, int rawHeight, int width, int height, double scaleX, double scaleY,
            double left, double top, boolean color, int[] gamma, long[] times, int[] colorLut);
}
