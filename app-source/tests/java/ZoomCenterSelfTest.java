package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

public final class ZoomCenterSelfTest {
    public static void main(String[] args) {
        ZoomCenter center = new ZoomCenter();
        checkCenter(center, 1446, 1090);
        check(center.markerX(0) == 723 && center.markerY(0) == 545, "Initial marker");

        select(center, 723, 545, 0, 0, 1446, 1090);
        select(center, 0, 0, 0, 0, 0, 0);
        select(center, 1445, 0, 0, 0, 2890, 0);
        select(center, 0, 1089, 0, 0, 0, 2178);
        select(center, 1445, 1089, 0, 0, 2890, 2178);
        select(center, Math.nextDown(1446f), Math.nextDown(1090f), 0, 0, 2891, 2179);
        check(!center.select(-0.01f, 0, 0, 0), "Left boundary");
        check(!center.select(0, -0.01f, 0, 0), "Top boundary");
        check(!center.select(1446, 500, 0, 0), "Right boundary and controls");
        check(!center.select(0, 1090, 0, 0), "Bottom boundary");
        check(!center.select(Float.NaN, 0, 0, 0) && !center.select(0, Float.POSITIVE_INFINITY, 0, 0), "Invalid coordinates");
        checkCenter(center, 2891, 2179);

        // Window has the Stage 3.6 vertical centering and a nonzero X offset fixture.
        float localX = ZoomCenter.viewCoordinate(743.75f, 20);
        float localY = ZoomCenter.viewCoordinate(600.25f, 55);
        select(center, localX, localY, 0, 0, 1447, 1090);
        check(!center.select(ZoomCenter.viewCoordinate(1466, 20), localY, 0, 0), "Outside View in window coordinates");
        select(center, 11, 13, 11, 13, 0, 0);
        check(!center.select(10.99f, 13, 11, 13), "Ignore blank space before the drawn image");

        byte[] raw = {0, 50, (byte) 128, (byte) 255};
        byte[] snapshot = raw.clone();
        ByteBuffer source = ByteBuffer.wrap(raw);
        source.position(1);
        PreviewGamma gamma = new PreviewGamma();
        gamma.update(180);
        IntBuffer output = IntBuffer.allocate(1);
        Raw8HalfPreview.copyArgb(source, 2, 2, output, gamma.lut());
        int expected = output.get(0);
        select(center, 87.25f, 999.75f, 0, 0, 174, 1999);
        center.markerX(0);
        center.markerY(0);
        Raw8HalfPreview.copyArgb(source, 2, 2, output, gamma.lut());
        check(Arrays.equals(raw, snapshot) && source.position() == 1 && output.get(0) == expected,
                "Center changes preserve RAW and Gamma output");
        System.out.println("ZoomCenter: initial center, corners, boundaries, window offsets, RAW and Gamma preservation PASS");
    }

    private static void select(ZoomCenter center, float x, float y, int left, int top, int rawX, int rawY) {
        check(center.select(x, y, left, top), "Click on image should be accepted");
        checkCenter(center, rawX, rawY);
    }

    private static void checkCenter(ZoomCenter center, int rawX, int rawY) {
        check(center.rawX() == rawX && center.rawY() == rawY, "RAW coordinate at " + rawX + "," + rawY);
    }

    private static void check(boolean correct, String message) {
        if (!correct) throw new AssertionError(message);
    }
}
