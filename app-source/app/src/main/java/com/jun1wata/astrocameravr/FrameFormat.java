package com.jun1wata.astrocameravr;

/** Packed SDK frames. LIVE supports RAW8 and single-channel RAW16. */
record FrameFormat(int width, int height, int bits, int channels, int stride, int payloadBytes,
                   Rect roi, int binX, int binY, BayerDetection.Pattern bayer,
                   BayerDetection.Basis bayerBasis, Integer readMode, long connectionGeneration,
                   long formatGeneration) {
    static final int MAX_PIXELS = 12_000_000;
    static final int MAX_SDK_BYTES = 64 * 1024 * 1024;

    record Rect(int x, int y, int width, int height) {}

    static FrameFormat packed(int w, int h, int bits, int channels, Rect roi, int binX, int binY,
                              BayerDetection.Pattern bayer, BayerDetection.Basis basis, Integer readMode) {
        if (w <= 0 || h <= 0 || (long) w * h > MAX_PIXELS || (bits != 8 && bits != 16)
                || (channels != 1 && channels != 3) || binX <= 0 || binY <= 0) return null;
        long stride = (long) w * channels * (bits / Byte.SIZE);
        long payload = stride * h;
        if (payload > MAX_SDK_BYTES) return null;
        return new FrameFormat(w, h, bits, channels, (int) stride, (int) payload,
                roi, binX, binY, bayer, basis, readMode, 0, 0);
    }

    FrameFormat withGenerations(long connection, long format) {
        return new FrameFormat(width, height, bits, channels, stride, payloadBytes, roi, binX, binY,
                bayer, bayerBasis, readMode, connection, format);
    }

    boolean allowsSdkBytes(long bytes) {
        return bits == 8 && bytes >= payloadBytes && bytes <= MAX_SDK_BYTES;
    }

    boolean allowsLiveSdkBytes(long bytes) {
        return allowsSdkBytes(bytes) || allowsStillSdkBytes(bytes);
    }

    boolean allowsStillSdkBytes(long bytes) {
        return bits == 16 && channels == 1 && bytes >= payloadBytes && bytes <= MAX_SDK_BYTES;
    }

    boolean matches(int[] reported) {
        return width == reported[0] && height == reported[1] && bits == reported[2] && channels == reported[3];
    }

    FrameFormat received(int[] reported) {
        if (matches(reported)) return this;
        FrameFormat incoming = packed(reported[0], reported[1], reported[2], reported[3],
                roi, binX, binY, null, null, readMode);
        return incoming == null ? null : incoming.withGenerations(connectionGeneration, formatGeneration);
    }

    String summary() {
        return "width=" + width + " height=" + height + " bits=" + bits + " channels=" + channels
                + " stride=" + stride + " payload=" + payloadBytes + " roi=" + roi
                + " bin=" + binX + "x" + binY + " bayer=" + bayer + " bayerBasis=" + bayerBasis
                + " readMode=" + readMode + " connectionGeneration=" + connectionGeneration
                + " formatGeneration=" + formatGeneration;
    }
}

