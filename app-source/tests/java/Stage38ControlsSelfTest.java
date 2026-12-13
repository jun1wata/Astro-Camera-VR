package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;

public final class Stage38ControlsSelfTest {
    public static void main(String[] args) {
        checkRanges();
        checkArrowSteps();
        checkQueue();
        checkGamma();
        System.out.println("Stage38Controls: SDK range, latest-only IPC, Gamma LUT, Stage 3.7 identity and RAW preservation PASS");
    }

    private static void checkRanges() {
        SdkControlRange exposure = SdkControlRange.from(new double[]{1, 300_000_000, 1});
        check(exposure != null && exposure.sliderMax() == 1000, "Exposure slider range");
        check(exposure.valueAt(0, true) == 1 && exposure.valueAt(1000, true) == 300_000_000, "Exposure endpoints");
        double previous = 0;
        for (int progress = 0; progress <= exposure.sliderMax(); progress++) {
            double value = exposure.valueAt(progress, true);
            check(exposure.contains(value) && value >= previous, "Exposure monotonic and snapped");
            previous = value;
        }
        int aroundTwentyMs = exposure.progressFor(20_000, true);
        check(Math.abs(exposure.valueAt(aroundTwentyMs, true) - 20_000) < 400, "Exposure slider near 20ms");

        SdkControlRange gain = SdkControlRange.from(new double[]{0, 230, 1});
        check(gain != null && gain.sliderMax() == 230, "Gain step count");
        for (int step = 0; step <= 230; step++) check(gain.valueAt(step, false) == step, "Gain SDK step");
        check(!gain.contains(-1) && !gain.contains(231) && !gain.contains(0.5), "Invalid SDK readback or setting");
        check(!SdkControlRange.sameValue(20_000, 20_001), "Readback mismatch");
        check(SdkControlRange.from(new double[]{0, 1, 0}) != null, "Continuous range");
        check(SdkControlRange.from(new double[]{0, 5, Double.NaN}) == null, "Malformed range");
    }

    private static void checkArrowSteps() {
        var exposure = SdkControlRange.from(new double[]{1, 300_000_000, 1});
        var gain = SdkControlRange.from(new double[]{0, 230, 1});
        var offset = SdkControlRange.from(new double[]{0, 255, 1});
        check(SdkControlRange.nudge(20_000,100,1,900_000_000,exposure)==20_100, "Exposure +100us");
        check(SdkControlRange.nudge(20_000,-100,1,900_000_000,exposure)==19_900, "Exposure -100us");
        check(SdkControlRange.nudge(50,-100,1,900_000_000,exposure)==1, "Exposure lower limit");
        check(SdkControlRange.nudge(20,1,0,230,gain)==21, "Gain +1");
        check(SdkControlRange.nudge(20,-1,0,230,gain)==19, "Gain -1");
        check(SdkControlRange.nudge(21,1,0,255,offset)==22, "Offset +1");
        check(SdkControlRange.nudge(21,-1,0,255,offset)==20, "Offset -1");
        check(SdkControlRange.nudge(255,1,0,255,offset)==255, "Offset upper limit");
        check(SdkControlRange.nudge(0,-1,0,255,offset)==0, "Offset lower limit");
        check(SdkControlRange.nudge(20_000,100,1,900_000_000,null)==20_100, "Offline exposure edit");
        check(SdkControlRange.nudge(0,-1,0,Double.MAX_VALUE,null)==0, "Offline nonnegative gain");
        System.out.println("PASS exposure/gain/offset arrow increments and range limits");
    }

    private static void checkQueue() {
        LiveControlQueue queue = new LiveControlQueue();
        queue.offer(LiveControlQueue.EXPOSURE, 20_000);
        LiveControlQueue.Request first = queue.take();
        check(first != null && first.exposure() == 20_000 && Double.isNaN(first.gain()), "First request");
        for (int i = 1; i <= 10_000; i++) {
            queue.offer(LiveControlQueue.EXPOSURE, i);
            queue.offer(LiveControlQueue.GAIN, i % 230);
            queue.offer(LiveControlQueue.OFFSET, i % 256);
            queue.offer(LiveControlQueue.GAMMA, 20 + i % 281);
            check(queue.take() == null, "At most one request in flight");
        }
        check(!queue.complete(first.token() + 1) && queue.complete(first.token()), "Acknowledge matching token only");
        LiveControlQueue.Request latest = queue.take();
        check(latest != null && latest.exposure() == 10_000 && latest.gain() == 10_000 % 230
                && latest.gamma() == 20 + 10_000 % 281 && latest.offset() == 10_000 % 256, "Only latest value for each control");
        queue.offer(LiveControlQueue.EXPOSURE, 35_000);
        queue.discardPending();
        check(queue.complete(latest.token()) && queue.take() == null, "STOP discards waiting edits");
        queue.clear();
        queue.offer(LiveControlQueue.GAIN, 45);
        LiveControlQueue.Request nextTrial = queue.take();
        check(!queue.complete(latest.token()) && queue.complete(nextTrial.token()), "Late reply after restart ignored");
    }

    private static void checkGamma() {
        PreviewGamma gamma = new PreviewGamma();
        int[] lut = gamma.lut();
        check(!gamma.update(100), "Unchanged gamma skips LUT update");
        for (int i = 0; i < 256; i++) check(lut[i] == i, "Identity LUT");

        // Each column contains one 2×2 block with a known Stage 3.7 output value.
        int width = 512, height = 2;
        byte[] samples = new byte[width * height];
        for (int gray = 0; gray < 256; gray++) {
            Arrays.fill(samples, 2 * gray, 2 * gray + 2, (byte) gray);
            Arrays.fill(samples, width + 2 * gray, width + 2 * gray + 2, (byte) gray);
        }
        byte[] original = samples.clone();
        ByteBuffer raw = ByteBuffer.wrap(samples);
        raw.position(17);
        IntBuffer baseline = IntBuffer.allocate(256);
        IntBuffer output = IntBuffer.allocate(256);
        Raw8HalfPreview.copyArgb(raw, width, height, baseline);
        Raw8HalfPreview.copyArgb(raw, width, height, output, lut);
        check(Arrays.equals(baseline.array(), output.array()), "Gamma 1.0 byte-identical to Stage 3.7");

        for (int hundredths : new int[]{20, 77, 140, 200, 300, 100}) {
            check(gamma.update(hundredths) && gamma.lut() == lut, "Reuse LUT storage when values change");
            Raw8HalfPreview.copyArgb(raw, width, height, output, lut);
            for (int gray = 0; gray < 256; gray++) {
                int value = (int) Math.round(255 * Math.pow(gray / 255.0, 1.0 / (hundredths / 100.0)));
                check(lut[gray] == value && output.get(gray) == (0xff000000 | value * 0x010101), "Gamma formula");
            }
        }
        check(raw.position() == 17 && Arrays.equals(original, samples), "Gamma does not alter RAW or its cursor");
        gamma.update(200);
        Raw8HalfPreview.copyArgb(ByteBuffer.wrap(new byte[]{0, 0, 0, (byte) 255}), 2, 2, output, lut);
        check(output.get(0) == 0xff808080, "Gamma is applied after the box average");
    }

    private static void check(boolean correct, String description) {
        if (!correct) throw new AssertionError(description);
    }
}
