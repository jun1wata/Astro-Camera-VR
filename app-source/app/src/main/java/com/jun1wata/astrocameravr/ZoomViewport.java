package com.jun1wata.astrocameravr;

// Source rectangle is expressed in RAW pixel edges, relative to the captured ROI.
record ZoomViewport(double left, double top, double width, double height, double scale,
                    int rawWidth, int rawHeight, int outputWidth, int outputHeight) {
    static final int RAW_WIDTH = ZoomCenter.RAW_WIDTH, RAW_HEIGHT = ZoomCenter.RAW_HEIGHT;
    static final int OUTPUT_WIDTH = RAW_WIDTH / 2, OUTPUT_HEIGHT = RAW_HEIGHT / 2;
    static final double MIN_SCALE = 0.5, MAX_SCALE = 4.0;
    // Provisional Quest mapping: positive vertical scroll zooms in.
    private static final double SCROLL_DIRECTION = 1.0;

    static ZoomViewport centered(double scale, int rawX, int rawY) {
        return centered(scale, rawX, rawY, RAW_WIDTH, RAW_HEIGHT, OUTPUT_WIDTH, OUTPUT_HEIGHT);
    }

    static ZoomViewport centered(double scale, int rawX, int rawY, int rawWidth, int rawHeight,
                                 int outputWidth, int outputHeight) {
        double bounded = Double.isFinite(scale) ? clamp(scale, MIN_SCALE, MAX_SCALE) : MIN_SCALE;
        double width = rawWidth / (2 * bounded);
        double height = rawHeight / (2 * bounded);
        return new ZoomViewport(clamp(rawX - width / 2, 0, rawWidth - width),
                clamp(rawY - height / 2, 0, rawHeight - height), width, height, bounded,
                rawWidth, rawHeight, outputWidth, outputHeight);
    }

    static float verticalScroll(float vertical, float horizontal, float generic) {
        if (!Float.isFinite(vertical) || !Float.isFinite(horizontal) || !Float.isFinite(generic)) return 0;
        return vertical != 0 ? vertical : horizontal == 0 ? generic : 0;
    }

    static double scaleAfterScroll(double scale, float scroll) {
        if (!Float.isFinite(scroll) || scroll == 0) return scale;
        double next = clamp(scale * Math.pow(1.12, scroll * SCROLL_DIRECTION), MIN_SCALE, MAX_SCALE);
        // Preserve the exact-copy paths when floating point motion lands on an endpoint or 1:1.
        if (Math.abs(next - MIN_SCALE) < 1e-9) return MIN_SCALE;
        if (Math.abs(next - 1.0) < 1e-9) return 1.0;
        if (Math.abs(next - MAX_SCALE) < 1e-9) return MAX_SCALE;
        return next;
    }

    static boolean containsOutput(double x, double y) {
        return x >= 0 && x < OUTPUT_WIDTH && y >= 0 && y < OUTPUT_HEIGHT;
    }

    boolean containsRaster(double x, double y) {
        return x >= 0 && x < outputWidth && y >= 0 && y < outputHeight;
    }

    double scaleX() { return outputWidth * 2 == rawWidth ? scale : outputWidth / width; }
    double scaleY() { return outputHeight * 2 == rawHeight ? scale : outputHeight / height; }
    double rawX(double outputX) { return left + outputX * width / outputWidth; }
    double rawY(double outputY) { return top + outputY * height / outputHeight; }
    int rawPixelX(double outputX) { return Math.min(rawWidth - 1, (int) rawX(outputX)); }
    int rawPixelY(double outputY) { return Math.min(rawHeight - 1, (int) rawY(outputY)); }
    double outputX(double rawX) { return (rawX - left) * outputWidth / width; }
    double outputY(double rawY) { return (rawY - top) * outputHeight / height; }
    double centerX() { return left + width / 2; }
    double centerY() { return top + height / 2; }

    String sourceRect() { return left + "," + top + "," + (left + width) + "," + (top + height); }

    String method() {
        if (scaleX() == MIN_SCALE && scaleY() == MIN_SCALE) return "BOX_2X2";
        if (scaleX() == 1.0 && scaleY() == 1.0 && left == Math.floor(left) && top == Math.floor(top)) return "RAW_1TO1";
        return scaleX() < 1.0 || scaleY() < 1.0 ? "AREA" : "BILINEAR";
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }
}
