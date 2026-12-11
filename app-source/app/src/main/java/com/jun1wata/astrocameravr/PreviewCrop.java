package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;

final class PreviewCrop {
    final int viewWidth, viewHeight;
    final int x, y, width, height;

    static PreviewCrop centered(int sourceWidth, int sourceHeight, int viewWidth, int viewHeight) {
        if (viewWidth <= 0 || viewHeight <= 0) return null;
        return new PreviewCrop(sourceWidth, sourceHeight, viewWidth, viewHeight);
    }

    private PreviewCrop(int sourceWidth, int sourceHeight, int viewWidth, int viewHeight) {
        this.viewWidth = viewWidth;
        this.viewHeight = viewHeight;
        width = Math.min(sourceWidth, viewWidth);
        height = Math.min(sourceHeight, viewHeight);
        x = (sourceWidth - width) / 2;
        y = (sourceHeight - height) / 2;
    }

    void copyArgb(ByteBuffer source, int sourceWidth, int channels, IntBuffer target) {
        target.clear();
        for (int row = 0; row < height; row++) {
            int start = ((y + row) * sourceWidth + x) * channels;
            int end = start + width * channels;
            for (int i = start; i < end; i += channels) {
                int b = source.get(i);
                int g = channels == 3 ? source.get(i + 1) : b;
                int r = channels == 3 ? source.get(i + 2) : b;
                target.put(FrameDiagnostics.argb(b, g, r));
            }
        }
    }
}
