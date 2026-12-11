package com.jun1wata.astrocameravr;

/** Geometry and allocation size of the 8-bit ARGB transport. */
record PreviewLayout(int viewWidth, int viewHeight, int width, int height) {
    static PreviewLayout fit(int sourceWidth, int sourceHeight, int viewWidth, int viewHeight) {
        if (sourceWidth <= 0 || sourceHeight <= 0 || viewWidth <= 0 || viewHeight <= 0) return null;
        int w = Math.min(viewWidth, sourceWidth), h = Math.min(viewHeight, sourceHeight);
        if ((long) w * sourceHeight <= (long) h * sourceWidth) {
            h = Math.max(1, (int) ((long) w * sourceHeight / sourceWidth));
        } else {
            w = Math.max(1, (int) ((long) h * sourceWidth / sourceHeight));
        }
        return new PreviewLayout(viewWidth, viewHeight, w, h);
    }

    int bytes() {
        long pixels = (long) width * height;
        if (width <= 0 || height <= 0 || pixels > FrameFormat.MAX_PIXELS) return 0;
        return (int) (pixels * Integer.BYTES);
    }
}
