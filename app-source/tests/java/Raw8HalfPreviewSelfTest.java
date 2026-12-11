package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.Arrays;

public final class Raw8HalfPreviewSelfTest {
    public static void main(String[] args) {
        checkEverySum();
        checkUniformAndCheckerboard();
        checkFullGradientAndReuse();
        System.out.println("Raw8HalfPreview: 1021 sums, black, white, checkerboard, full gradient, 1446x1090, RAW and buffer reuse PASS");
    }

    private static void checkEverySum() {
        ByteBuffer source = ByteBuffer.allocate(4);
        IntBuffer target = IntBuffer.allocate(1);
        for (int sum = 0; sum <= 1020; sum++) {
            int remaining = sum;
            for (int i = 0; i < 4; i++) {
                int sample = Math.min(remaining, 255);
                source.put(i, (byte) sample);
                remaining -= sample;
            }
            Raw8HalfPreview.copyArgb(source, 2, 2, target);
            checkGray(target.get(0), Math.round(sum / 4.0f), 0, 0);
        }
    }

    private static void checkUniformAndCheckerboard() {
        byte[] raw = new byte[16];
        ByteBuffer source = ByteBuffer.wrap(raw);
        IntBuffer target = IntBuffer.allocate(4);
        Raw8HalfPreview.copyArgb(source, 4, 4, target);
        checkUniform(target, 4, 0);

        Arrays.fill(raw, (byte) 255);
        Raw8HalfPreview.copyArgb(source, 4, 4, target);
        checkUniform(target, 4, 255);

        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                raw[y * 4 + x] = ((x + y) % 2 == 0) ? 0 : (byte) 255;
            }
        }
        Raw8HalfPreview.copyArgb(source, 4, 4, target);
        checkUniform(target, 4, 128);
    }

    private static void checkFullGradientAndReuse() {
        int width = 2892, height = 2180;
        int outputWidth = 1446, outputHeight = 1090;
        int outputPixels = outputWidth * outputHeight;
        byte[] raw = new byte[width * height];
        for (int y = 0; y < outputHeight; y++) {
            for (int x = 0; x < outputWidth; x++) {
                int index = 2 * (y * width + x);
                int base = (x + 3 * y) % 252;
                raw[index] = (byte) base;
                raw[index + 1] = (byte) (base + 1);
                raw[index + width] = (byte) (base + 2);
                raw[index + width + 1] = (byte) (base + 3);
            }
        }
        ByteBuffer source = ByteBuffer.allocateDirect(raw.length);
        source.put(raw).position(17);
        IntBuffer target = ByteBuffer.allocateDirect(outputPixels * Integer.BYTES)
                .order(ByteOrder.nativeOrder()).asIntBuffer();
        Raw8HalfPreview.copyArgb(source, width, height, target);
        if (target.position() != outputPixels) throw new AssertionError("Incorrect output size");
        for (int y = 0; y < outputHeight; y++) {
            for (int x = 0; x < outputWidth; x++) {
                checkGray(target.get(y * outputWidth + x), (x + 3 * y) % 252 + 2, x, y);
            }
        }
        if (source.position() != 17 || source.limit() != raw.length) {
            throw new AssertionError("Source buffer cursor changed");
        }
        for (int i = 0; i < raw.length; i++) {
            if (source.get(i) != raw[i]) throw new AssertionError("Source RAW changed at " + i);
        }

        Arrays.fill(raw, (byte) 255);
        source.clear();
        source.put(raw);
        Raw8HalfPreview.copyArgb(source, width, height, target);
        checkUniform(target, outputPixels, 255);
    }

    private static void checkUniform(IntBuffer target, int count, int gray) {
        if (target.position() != count) throw new AssertionError("Incorrect number of output pixels");
        for (int i = 0; i < count; i++) checkGray(target.get(i), gray, i, 0);
    }

    private static void checkGray(int pixel, int gray, int x, int y) {
        int expected = 0xff000000 | (gray << 16) | (gray << 8) | gray;
        if (pixel != expected) {
            throw new AssertionError("Incorrect opaque gray at " + x + "," + y + ": " + Integer.toHexString(pixel));
        }
    }
}
