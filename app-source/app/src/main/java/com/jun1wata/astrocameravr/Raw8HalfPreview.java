package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

final class Raw8HalfPreview {
    private Raw8HalfPreview() {}

    // The input is packed RAW8 with even dimensions. The caller reuses both buffers.
    static void copyArgb(ByteBuffer source, int width, int height, IntBuffer target) {
        copyArgb(source, width, height, target, null);
    }

    static void copyArgb(ByteBuffer source, int width, int height, IntBuffer target, int[] gammaLut) {
        target.clear();
        for (int y = 0; y < height; y += 2) {
            int row = y * width;
            for (int x = 0; x < width; x += 2) {
                int top = row + x;
                int bottom = top + width;
                int sum = (source.get(top) & 0xff) + (source.get(top + 1) & 0xff)
                        + (source.get(bottom) & 0xff) + (source.get(bottom + 1) & 0xff);
                int average = (sum + 2) / 4;
                int gray = gammaLut == null ? average : gammaLut[average];
                target.put(FrameDiagnostics.argb(gray, gray, gray));
            }
        }
    }
}
