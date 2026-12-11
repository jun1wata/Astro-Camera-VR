package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

public final class PreviewCropSelfTest {
    public static void main(String[] args) {
        checkCrop(2892, 2180, 1446, 1090, 723, 545, 1446, 1090);
        checkCrop(3856, 2180, 1980, 650, 938, 765, 1980, 650);
        checkCrop(1920, 1080, 1980, 650, 0, 215, 1920, 650);
        checkCrop(640, 480, 1980, 650, 0, 0, 640, 480);
        checkCrop(7, 6, 4, 3, 1, 1, 4, 3);
        if (PreviewCrop.centered(7, 6, 0, 3) != null) {
            throw new AssertionError("A view without a width must not request a crop");
        }

        byte[] raw = {0, 1, 2, 3, 4, 5, 6, (byte) 128, (byte) 255, 9,
                10, 11, 12, 13, 14, 15, 16, 17, 18, 19};
        byte[] original = raw.clone();
        ByteBuffer source = ByteBuffer.wrap(raw);
        source.position(2);
        IntBuffer target = IntBuffer.allocate(6);
        PreviewCrop.centered(5, 4, 3, 2).copyArgb(source, 5, 1, target);
        checkPixels(target, 0xff060606, 0xff808080, 0xffffffff, 0xff0b0b0b, 0xff0c0c0c, 0xff0d0d0d);
        if (source.position() != 2 || !Arrays.equals(raw, original)) {
            throw new AssertionError("Rendering changed the capture buffer");
        }

        ByteBuffer bgr = ByteBuffer.wrap(new byte[]{1, 2, 3, 0x11, 0x22, 0x33, 7, 8, 9});
        PreviewCrop.centered(3, 1, 1, 1).copyArgb(bgr, 3, 3, target);
        checkPixels(target, 0xff332211);
        System.out.println("PreviewCrop: centered bounds, exact RAW8/BGR8 samples and buffer reuse PASS");
    }

    private static void checkCrop(int sourceWidth, int sourceHeight, int viewWidth, int viewHeight,
                                  int x, int y, int width, int height) {
        PreviewCrop crop = PreviewCrop.centered(sourceWidth, sourceHeight, viewWidth, viewHeight);
        if (crop.x != x || crop.y != y || crop.width != width || crop.height != height
                || crop.viewWidth != viewWidth || crop.viewHeight != viewHeight) {
            throw new AssertionError("Unexpected crop for " + sourceWidth + "x" + sourceHeight
                    + " in " + viewWidth + "x" + viewHeight);
        }
    }

    private static void checkPixels(IntBuffer target, int... expected) {
        if (target.position() != expected.length) throw new AssertionError("Unexpected number of written pixels");
        for (int i = 0; i < expected.length; i++) {
            if (target.get(i) != expected[i]) throw new AssertionError("Incorrect pixel at index " + i);
        }
    }
}
