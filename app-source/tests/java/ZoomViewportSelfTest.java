package com.jun1wata.astrocameravr;

import static com.jun1wata.astrocameravr.ZoomViewport.*;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

public final class ZoomViewportSelfTest {
    private static final double[] SCALES = {0.5, 0.75, 1, 1.5, 2, 3, 4};
    private static final int OUTPUT_PIXELS = OUTPUT_WIDTH * OUTPUT_HEIGHT;

    public static void main(String[] args) {
        checkGeometry();
        checkRendering();
        System.out.println("ZoomViewport: scales 0.5/0.75/1/1.5/2/3/4, edges, inverse click, RAW/Gamma, fixtures and buffer reuse PASS");
    }

    private static void checkGeometry() {
        check(scaleAfterScroll(0.5, -1) == 0.5 && scaleAfterScroll(4, 1) == 4, "Zoom limits");
        double zoomed = scaleAfterScroll(0.5, 0.75f);
        check(zoomed > 0.5 && zoomed < scaleAfterScroll(0.5, 1), "Continuous scroll amount");
        check(scaleAfterScroll(zoomed, -0.75f) == 0.5, "Opposite scroll restores scale");
        check(verticalScroll(1, 2, -3) == 1 && verticalScroll(0, 1, 1) == 0
                && verticalScroll(0, 0, -2) == -2 && verticalScroll(Float.NaN, 0, 0) == 0, "Scroll axis arbitration");
        check(!containsOutput(1446, 0) && !containsOutput(0, 1090) && !containsOutput(-0.01, 0), "Output boundary");

        for (double scale : SCALES) {
            ZoomViewport viewport = centered(scale, 1446, 1090);
            near(viewport.centerX(), 1446);
            near(viewport.centerY(), 1090);
            near(viewport.outputX(1446), 723);
            near(viewport.outputY(1090), 545);
            for (int x : new int[]{0, RAW_WIDTH - 1}) {
                for (int y : new int[]{0, RAW_HEIGHT - 1}) {
                    ZoomViewport edge = centered(scale, x, y);
                    check(edge.left() >= 0 && edge.top() >= 0 && edge.left() + edge.width() <= RAW_WIDTH + 1e-8
                            && edge.top() + edge.height() <= RAW_HEIGHT + 1e-8, "Source rect clamped inside RAW");
                    check(containsOutput(edge.outputX(x), edge.outputY(y)), "Requested RAW corner stays visible");
                    near(edge.rawX(edge.outputX(x)), x);
                    near(edge.rawY(edge.outputY(y)), y);
                    check(edge.rawPixelX(Math.nextDown((double) OUTPUT_WIDTH)) < RAW_WIDTH
                            && edge.rawPixelY(Math.nextDown((double) OUTPUT_HEIGHT)) < RAW_HEIGHT, "Last output pixel valid");
                }
            }
        }
        ZoomViewport shown = centered(3, 0, RAW_HEIGHT - 1);
        near(shown.left(), 0);
        near(shown.top() + shown.height(), RAW_HEIGHT);
        ZoomCenter center = new ZoomCenter();
        center.selectRaw(shown.rawPixelX(123.75), shown.rawPixelY(300.5));
        check(center.rawX() == 41 && center.rawY() == 1916, "Click uses shown rect, including edge offset");
        ZoomViewport updated = centered(1.5, center.rawX(), center.rawY());
        check(containsOutput(updated.outputX(center.rawX()), updated.outputY(center.rawY())), "Reselected anchor remains visible");
    }

    private static void checkRendering() {
        byte[] fixture = new byte[RAW_WIDTH * RAW_HEIGHT];
        ByteBuffer raw = ByteBuffer.wrap(fixture);
        IntBuffer target = IntBuffer.allocate(OUTPUT_PIXELS + 1);
        target.put(OUTPUT_PIXELS, 0x13572468);
        ZoomResampler resampler = new ZoomResampler();
        for (int value : new int[]{0, 255}) {
            Arrays.fill(fixture, (byte) value);
            for (double scale : SCALES) {
                resampler.render(raw, centered(scale, RAW_WIDTH - 1, 0), target, null);
                check(target.position() == OUTPUT_PIXELS, "1446 x 1090 packed output");
                for (int i = 0; i < OUTPUT_PIXELS; i++) check(target.get(i) == gray(value), "Uniform black/white preserved");
            }
        }
        for (int y = 0; y < RAW_HEIGHT; y++) {
            for (int x = 0; x < RAW_WIDTH; x++) fixture[y * RAW_WIDTH + x] = (byte) (3 * x + 5 * y);
        }
        byte[] original = fixture.clone();
        ByteBuffer direct = ByteBuffer.allocateDirect(fixture.length);
        direct.put(fixture).position(17);
        PreviewGamma gamma = new PreviewGamma();
        IntBuffer stage39 = IntBuffer.allocate(OUTPUT_PIXELS);
        Raw8HalfPreview.copyArgb(direct, RAW_WIDTH, RAW_HEIGHT, stage39, gamma.lut());
        resampler.render(direct, centered(0.5, 0, RAW_HEIGHT - 1), target, gamma.lut());
        for (int i = 0; i < OUTPUT_PIXELS; i++) check(stage39.get(i) == target.get(i), "Stage 3.9 pixel equality");

        resampler.render(direct, centered(1, RAW_WIDTH - 1, 0), target, gamma.lut());
        for (int y = 0; y < OUTPUT_HEIGHT; y++) {
            for (int x = 0; x < OUTPUT_WIDTH; x++) {
                check(target.get(y * OUTPUT_WIDTH + x) == gray(fixture[y * RAW_WIDTH + 1446 + x] & 0xff), "1:1 RAW crop");
            }
        }
        for (double scale : new double[]{0.75, 1.5, 2, 3, 4}) {
            ZoomViewport region = centered(scale, 1347, 1103);
            resampler.render(direct, region, target, null);
            for (int x : new int[]{0, 301, 1445}) {
                for (int y : new int[]{0, 217, 1089}) checkSample(target, region, x, y, fixture, null);
            }
            gamma.update(180);
            resampler.render(direct, region, target, gamma.lut());
            checkSample(target, region, 301, 217, fixture, gamma.lut());
        }
        check(direct.position() == 17 && Arrays.equals(original, fixture), "Source cursor and fixture preserved");
        for (int i = 0; i < original.length; i++) check(direct.get(i) == original[i], "Direct RAW unchanged");

        for (int y = 0; y < RAW_HEIGHT; y++) {
            for (int x = 0; x < RAW_WIDTH; x++) fixture[y * RAW_WIDTH + x] = (byte) (((x + y) & 1) * 255);
        }
        ZoomViewport checker = centered(2, 1446, 1090);
        resampler.render(raw, centered(0.5, 0, 0), target, null);
        check(target.get(217 * OUTPUT_WIDTH + 301) == gray(128), "Box average of Bayer-like checkerboard");
        resampler.render(raw, checker, target, null);
        checkSample(target, checker, 301, 217, fixture, null);
        int interpolated = target.get(217 * OUTPUT_WIDTH + 301) & 0xff;
        check(interpolated > 0 && interpolated < 255, "Bilinear produces intermediate Bayer-like samples");
        Arrays.fill(fixture, (byte) 0);
        resampler.render(raw, checker, target, null);
        check(target.position() == OUTPUT_PIXELS && target.get(217 * OUTPUT_WIDTH + 301) == gray(0)
                && target.get(OUTPUT_PIXELS) == 0x13572468, "Reuse output and tap tables without writing beyond the Output");
    }

    private static void checkSample(IntBuffer target, ZoomViewport r, int x, int y, byte[] raw, int[] gamma) {
        double value;
        if (r.scale() < 1) {
            double left = r.rawX(x), right = r.rawX(x + 1), top = r.rawY(y), bottom = r.rawY(y + 1);
            double weighted = 0;
            for (int sy = (int) top; sy < bottom; sy++) {
                for (int sx = (int) left; sx < right; sx++) {
                    weighted += (raw[sy * RAW_WIDTH + sx] & 0xff) * (Math.min(sx + 1, right) - Math.max(sx, left))
                            * (Math.min(sy + 1, bottom) - Math.max(sy, top));
                }
            }
            value = weighted / ((right - left) * (bottom - top));
        } else {
            double sx = r.rawX(x + 0.5) - 0.5, sy = r.rawY(y + 0.5) - 0.5;
            int ix = (int) sx, iy = (int) sy;
            double fx = sx - ix, fy = sy - iy;
            int i = iy * RAW_WIDTH + ix;
            value = (raw[i] & 0xff) * (1 - fx) * (1 - fy) + (raw[i + 1] & 0xff) * fx * (1 - fy)
                    + (raw[i + RAW_WIDTH] & 0xff) * (1 - fx) * fy + (raw[i + RAW_WIDTH + 1] & 0xff) * fx * fy;
        }
        int rounded = (int) Math.round(value);
        check(target.get(y * OUTPUT_WIDTH + x) == gray(gamma == null ? rounded : gamma[rounded]), "Resampling reference at " + r.scale());
    }

    private static int gray(int value) { return 0xff000000 | value * 0x010101; }

    private static void near(double actual, double expected) {
        check(Math.abs(actual - expected) < 1e-8, actual + " does not match " + expected);
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
