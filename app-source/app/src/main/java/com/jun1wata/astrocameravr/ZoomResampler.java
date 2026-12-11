package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

// Owned by the capture worker. Tap tables are reused, and only rebuilt on viewport changes.
final class ZoomResampler {
    private Axis horizontal, vertical;
    private ZoomViewport prepared;

    void render(ByteBuffer raw, ZoomViewport viewport, IntBuffer target, int[] gamma) {
        int w = viewport.rawWidth(), h = viewport.rawHeight();
        int outputWidth = viewport.outputWidth(), outputHeight = viewport.outputHeight();
        if (viewport.scale() == ZoomViewport.MIN_SCALE && outputWidth * 2 == w && outputHeight * 2 == h) {
            Raw8HalfPreview.copyArgb(raw, w, h, target, gamma);
            return;
        }
        target.clear();
        if ("RAW_1TO1".equals(viewport.method())) {
            for (int y = 0; y < outputHeight; y++) {
                int start = ((int) viewport.top() + y) * w + (int) viewport.left();
                for (int i = start; i < start + outputWidth; i++) {
                    target.put(argb(raw.get(i) & 0xff, gamma));
                }
            }
            return;
        }
        if (prepared != viewport) {
            if (horizontal == null || horizontal.first.length != outputWidth) horizontal = new Axis(outputWidth);
            if (vertical == null || vertical.first.length != outputHeight) vertical = new Axis(outputHeight);
            horizontal.prepare(w, viewport.left(), viewport.width(), viewport.scaleX() < 1);
            vertical.prepare(h, viewport.top(), viewport.height(), viewport.scaleY() < 1);
            prepared = viewport;
        }
        for (int y = 0; y < outputHeight; y++) {
            for (int x = 0; x < outputWidth; x++) {
                double sum = 0;
                for (int iy = 0; iy < vertical.count[y]; iy++) {
                    int first = (vertical.first[y] + iy) * w + horizontal.first[x];
                    double row = 0;
                    for (int ix = 0; ix < horizontal.count[x]; ix++) {
                        row += (raw.get(first + ix) & 0xff) * horizontal.weight(x, ix);
                    }
                    sum += row * vertical.weight(y, iy);
                }
                int gray = Math.max(0, Math.min(255, (int) Math.round(sum)));
                target.put(argb(gray, gamma));
            }
        }
    }

    private static int argb(int gray, int[] gamma) {
        int value = gamma == null ? gray : gamma[gray];
        return FrameDiagnostics.argb(value, value, value);
    }

    private static final class Axis {
        final int[] first, count;
        final double[] weights;
        final double[] starts, ends;

        Axis(int outputLength) {
            first = new int[outputLength];
            count = new int[outputLength];
            weights = new double[outputLength * 3];
            starts = new double[outputLength];
            ends = new double[outputLength];
        }

        double weight(int index, int tap) {
            if (count[index] <= 3) return weights[index * 3 + tap];
            int raw = first[index] + tap;
            double start = starts[index], end = ends[index];
            return (Math.min(raw + 1, end) - Math.max(raw, start)) / (end - start);
        }

        void prepare(int rawLength, double origin, double span, boolean reduce) {
            double step = span / first.length;
            for (int i = 0; i < first.length; i++) {
                double start = origin + i * step;
                int weight = i * 3;
                if (reduce) {
                    double end = Math.min(rawLength, origin + (i + 1) * step);
                    first[i] = (int) start;
                    // An output pixel overlaps at most three RAW samples, ignoring round-off at an integer edge.
                    count[i] = (int) Math.ceil(end) - first[i];
                    if (step <= 2) count[i] = Math.min(3, count[i]);
                    starts[i] = start;
                    ends[i] = end;
                    for (int tap = 0; tap < Math.min(3, count[i]); tap++) {
                        int raw = first[i] + tap;
                        weights[weight + tap] = (Math.min(raw + 1, end) - Math.max(raw, start)) / (end - start);
                    }
                } else {
                    double center = Math.max(0, Math.min(rawLength - 1, start + step / 2 - 0.5));
                    first[i] = (int) center;
                    count[i] = first[i] == rawLength - 1 ? 1 : 2;
                    weights[weight + 1] = center - first[i];
                    weights[weight] = 1 - weights[weight + 1];
                }
            }
        }
    }
}
