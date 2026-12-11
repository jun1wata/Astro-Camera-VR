package com.jun1wata.astrocameravr;

final class ZoomCenter {
    static final int RAW_WIDTH = 2892, RAW_HEIGHT = 2180;
    static final float SCALE = 0.5f;

    private int rawX = RAW_WIDTH / 2;
    private int rawY = RAW_HEIGHT / 2;

    int rawX() { return rawX; }
    int rawY() { return rawY; }

    static float viewCoordinate(float windowCoordinate, int viewOrigin) {
        return windowCoordinate - viewOrigin;
    }

    record RawPoint(int x, int y) {}

    record Picture(int left, int top, int right, int bottom, ZoomViewport viewport) {
        RawPoint pick(float viewX, float viewY) {
            if (!(viewX >= left && viewX < right && viewY >= top && viewY < bottom)) return null;
            double outputX = ((double) viewX - left) * viewport.outputWidth() / (right - left);
            double outputY = ((double) viewY - top) * viewport.outputHeight() / (bottom - top);
            return new RawPoint(viewport.rawPixelX(outputX), viewport.rawPixelY(outputY));
        }
    }

    static boolean contains(float viewX, float viewY, int imageLeft, int imageTop) {
        return viewX >= imageLeft && viewX < imageLeft + RAW_WIDTH * SCALE
                && viewY >= imageTop && viewY < imageTop + RAW_HEIGHT * SCALE;
    }

    boolean select(float viewX, float viewY, int imageLeft, int imageTop) {
        if (!contains(viewX, viewY, imageLeft, imageTop)) return false;
        selectRaw((int) ((viewX - imageLeft) / SCALE), (int) ((viewY - imageTop) / SCALE));
        return true;
    }

    void selectRaw(int x, int y) {
        rawX = x;
        rawY = y;
    }

    float markerX(int imageLeft) { return imageLeft + rawX * SCALE; }
    float markerY(int imageTop) { return imageTop + rawY * SCALE; }
}
