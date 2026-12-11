package com.jun1wata.astrocameravr;

import java.io.IOException;

/** Full-resolution still conversion. Only one RGB row is retained between calls. */
final class StillRgb {
    private static final int CHANNELS = 3;
    private final byte[] raw;
    private final FrameFormat format;
    private final BayerDetection.Pattern bayer;
    private final int[] row;
    private final boolean corrected;
    private final boolean monochrome;
    private long debayerNanos, correctionNanos;

    StillRgb(byte[] raw, FrameFormat format, String model) throws IOException {
        this(raw, format, model, false);
    }

    StillRgb(byte[] raw, FrameFormat format, String model, boolean monochrome) throws IOException {
        this.raw = raw;
        this.format = format;
        this.monochrome = monochrome;
        if (format.channels() == 1 && !monochrome) {
            if (format.bayer() == null || format.bayerBasis() == null || width() < 2 || height() < 2
                    || (format.bayerBasis() == BayerDetection.Basis.SENSOR && format.roi() == null)) {
                throw new IOException("PNG用Bayer位相または寸法を確認できません");
            }
            FrameFormat.Rect roi = format.roi();
            bayer = format.bayerBasis() == BayerDetection.Basis.OUTPUT ? format.bayer()
                    : BayerDetection.toOutput(format.bayer(), format.bayerBasis(), roi.x(), roi.y(),
                            width(), height(), false, false);
            row = new int[Math.multiplyExact(width(), CHANNELS)];
        } else {
            bayer = null;
            row = null; // Preserve the existing BGR8 fallback, which already contains RGB samples.
        }
        corrected = bayer != null && BayerDetection.knownModel(model);
    }

    int width() { return format.width(); }
    int height() { return format.height(); }
    int bits() { return format.bits(); }
    int channels() { return monochrome ? 1 : CHANNELS; }
    int pngType() { return monochrome ? PngEncoder.GRAY : PngEncoder.RGB; }
    BayerDetection.Pattern bayer() { return bayer; }
    boolean corrected() { return corrected; }
    String method() { return bayer == null ? "NONE" : "BILINEAR_REFLECT"; }
    long arrayBytes() { return row == null ? 0 : (long) row.length * Integer.BYTES; }
    long debayerNanos() { return debayerNanos; }
    long correctionNanos() { return correctionNanos; }

    void writeScanline(int y, byte[] scanline) {
        if (monochrome) {
            int start = y * format.stride();
            if (bits() == 8) System.arraycopy(raw, start, scanline, 1, width());
            else for (int i = 1; i < scanline.length; i += 2, start += 2) {
                scanline[i] = raw[start + 1];
                scanline[i + 1] = raw[start];
            }
            return;
        }
        if (bayer == null) {
            for (int at = y * format.stride(), i = 1; i < scanline.length; at += 3, i += 3) {
                scanline[i] = raw[at + 2];
                scanline[i + 1] = raw[at + 1];
                scanline[i + 2] = raw[at];
            }
            return;
        }
        long started = System.nanoTime();
        debayerRow(raw, width(), height(), bits(), bayer, y, row);
        long debayered = System.nanoTime();
        debayerNanos += debayered - started;
        if (corrected) {
            for (int i = 0; i < row.length; i += CHANNELS) {
                row[i] = (int) Math.round(row[i] * FixedRgbPreview.RED);
                row[i + 1] = (int) Math.round(row[i + 1] * FixedRgbPreview.GREEN);
                // BLUE gain is 1. All three gains are in [0,1], so valid samples cannot clip.
            }
            correctionNanos += System.nanoTime() - debayered;
        }
        if (bits() == 8) {
            for (int i = 0; i < row.length; i++) scanline[i + 1] = (byte) row[i];
        } else {
            for (int i = 0; i < row.length; i++) {
                scanline[2 * i + 1] = (byte) (row[i] >>> 8);
                scanline[2 * i + 2] = (byte) row[i];
            }
        }
    }

    // Matches preview_pipeline.cpp debayer(), including rounded means and edge reflection.
    // int sums retain all unsigned 16-bit samples (four-tap maximum is 262140).
    static void debayerRow(byte[] raw, int width, int height, int bits, BayerDetection.Pattern bayer, int y, int[] out) {
        int row = y * width;
        int above = (y == 0 ? 1 : y - 1) * width;
        int below = (y == height - 1 ? y - 1 : y + 1) * width;
        boolean redRow = (y & 1) == bayer.redY;
        int shift = bits == 16 ? 1 : 0;
        for (int x = 0, rgb = 0; x < width; x++, rgb += CHANNELS) {
            int left = x == 0 ? 1 : x - 1;
            int right = x == width - 1 ? x - 1 : x + 1;
            int horizontal = sample(raw, row + left, shift) + sample(raw, row + right, shift);
            int vertical = sample(raw, above + x, shift) + sample(raw, below + x, shift);
            int center = sample(raw, row + x, shift);
            boolean redColumn = (x & 1) == bayer.redX;
            if (redRow != redColumn) {
                out[rgb] = ((redRow ? horizontal : vertical) + 1) / 2;
                out[rgb + 1] = center;
                out[rgb + 2] = ((redRow ? vertical : horizontal) + 1) / 2;
            } else {
                int opposite = (sample(raw, above + left, shift) + sample(raw, above + right, shift)
                        + sample(raw, below + left, shift) + sample(raw, below + right, shift) + 2) / 4;
                out[rgb] = redRow ? center : opposite;
                out[rgb + 1] = (horizontal + vertical + 2) / 4;
                out[rgb + 2] = redRow ? opposite : center;
            }
        }
    }

    private static int sample(byte[] raw, int index, int shift) {
        int at = index << shift;
        int low = raw[at] & 255;
        return shift == 0 ? low : low | ((raw[at + 1] & 255) << 8);
    }
}
