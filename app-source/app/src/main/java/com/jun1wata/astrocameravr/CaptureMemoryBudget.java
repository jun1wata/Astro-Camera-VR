package com.jun1wata.astrocameravr;

/** Estimate a peak before passing the buffer to the SDK. Values are bytes throughout. */
final class CaptureMemoryBudget {
    private static final long MIB = 1024 * 1024;
    private static final long SDK_RESERVE = 24 * MIB;
    private static final long MAX_ADDITIONAL = 160 * MIB;
    private static final long PROCESS_TARGET = 320 * MIB;

    record Decision(long payload, long peak, long budget, String result) {
        boolean allowed() { return "allowed".equals(result); }
    }

    static Decision assess(int width, int height, int bits, int channels, long sdkBytes, boolean rgb,
                           int viewWidth, int viewHeight, long retained, long available, long processPss,
                           boolean lowMemory) {
        if (width <= 0 || height <= 0 || viewWidth <= 0 || viewHeight <= 0
                || (bits != 8 && bits != 16) || (channels != 1 && channels != 3)
                || sdkBytes <= 0 || retained < 0 || available < 0 || processPss < 0) {
            return new Decision(-1, -1, 0, "invalid_input");
        }
        try {
            long pixels = Math.multiplyExact((long) width, height);
            long payload = Math.multiplyExact(pixels, (long) channels * (bits / 8));
            long view = Math.multiplyExact(Math.multiplyExact((long) viewWidth, viewHeight), 4);
            long budget = Math.min(available / 8, Math.min(MAX_ADDITIONAL, Math.max(0, PROCESS_TARGET - processPss)));
            long peak = Math.addExact(SDK_RESERVE, Math.multiplyExact(sdkBytes, 2));
            peak = Math.addExact(peak, Math.multiplyExact(payload, 2)); // Latest frame and saver snapshot.
            if (rgb) peak = Math.addExact(peak, Math.multiplyExact(pixels, 3));
            peak = Math.addExact(peak, Math.multiplyExact(view, 4)); // Mapping, UI bitmap, rendering, old mapping.
            peak = Math.addExact(peak, Math.addExact(Math.multiplyExact((long) width, 20), MIB)); // PNG rows/encoder.
            peak = Math.addExact(peak, retained);
            String result = sdkBytes < payload ? "sdk_buffer_below_payload"
                    : pixels > FrameFormat.MAX_PIXELS || sdkBytes > FrameFormat.MAX_SDK_BYTES ? "unverified_large_format"
                    : lowMemory || peak > budget ? "insufficient_memory_budget" : "allowed";
            return new Decision(payload, peak, budget, result);
        } catch (ArithmeticException e) {
            return new Decision(-1, -1, 0, "arithmetic_overflow");
        }
    }

    private CaptureMemoryBudget() {}
}
