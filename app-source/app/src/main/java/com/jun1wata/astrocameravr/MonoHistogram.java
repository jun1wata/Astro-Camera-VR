package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.util.Arrays;

final class MonoHistogram {
    static int sample(ByteBuffer raw, int width, int height, int[] bins) {
        if (width <= 0 || height <= 0 || (long) width * height > raw.limit() || bins.length < 256) return 0;
        Arrays.fill(bins, 0);
        int samples = 0;
        for (int y = 0; y < height; y += 16) {
            for (int x = 0; x < width; x += 16) {
                bins[raw.get(y * width + x) & 255]++;
                samples++;
            }
        }
        return samples;
    }

    private MonoHistogram() {}
}
