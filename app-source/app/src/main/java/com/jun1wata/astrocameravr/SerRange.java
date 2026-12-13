package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

final class SerRange {
    private final int[] histogram = new int[4096];
    int shift, peak, mask, p999, samples;
    void observe(ByteBuffer frame, int pixels) {
        ByteBuffer le = frame.duplicate().order(ByteOrder.LITTLE_ENDIAN);
        le.clear();
        Arrays.fill(histogram, 0);
        int step = (pixels / 32768) | 1;
        int n = 0;
        for (int i = 0; i < pixels; i += step) {
            int value = le.getShort(i * 2) & 65535;
            peak = Math.max(value, peak);
            mask |= value;
            histogram[value >>> 4]++;
            n++;
        }
        int limit = n / 1000;
        int bin = 4095;
        while (bin > 0 && (limit -= histogram[bin]) >= 0) bin--;
        p999 = (bin << 4) + 15;
        // Start with the low 12 bits. Expand only, so a dark scene cannot pump the gain.
        if (samples++ == 0) shift = 4;
        while (shift < 8 && p999 >= (256 << shift)) shift++;
        if ((mask & 15) == 0 && peak > 0 && n >= 256) shift = 8;
    }
}
