package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Locale;

public final class PreviewToneSelfTest {
    public static void main(String[] args) throws Exception {
        var preview = new PreviewGamma();
        int[] mono = preview.lut();
        int[] rgb = new int[FixedRgbPreview.LUT_LENGTH];
        double[] gains = {43.0 / 82, 43.0 / 107, 1.0};
        for (int gamma = PreviewGamma.MIN; gamma <= PreviewGamma.MAX; gamma++) {
            var tone = new PreviewGamma.Settings(0, 100, gamma);
            verify(preview, rgb, gains, tone);
            for (int dn = 0; dn < 256; dn++) {
                assert mono[dn] == (int) Math.round(255.0 * Math.pow(dn / 255.0, 100.0 / gamma));
                for (int channel = 0; channel < 3; channel++) {
                    assert rgb[channel * 256 + dn] == (int) Math.round(
                            255.0 * Math.pow(dn * gains[channel] / 255.0, 100.0 / gamma));
                }
            }
        }
        for (var tone : new PreviewGamma.Settings[]{new PreviewGamma.Settings(128, 100, 100),
                new PreviewGamma.Settings(-128, 100, 100), new PreviewGamma.Settings(0, 10, 100),
                new PreviewGamma.Settings(0, 400, 100), new PreviewGamma.Settings(17, 185, 172),
                new PreviewGamma.Settings(-57, 65, 84)}) verify(preview, rgb, gains, tone);
        assert preview.lut() == mono && mono.length == 256;
        assert reference(255, new PreviewGamma.Settings(128, 100, 100)) == 255;
        assert reference(0, new PreviewGamma.Settings(-128, 100, 100)) == 0;
        assert reference(50, new PreviewGamma.Settings(0, 10, 100)) > 50;
        assert reference(200, new PreviewGamma.Settings(0, 400, 100)) == 255;
        for (var invalid : new PreviewGamma.Settings[]{new PreviewGamma.Settings(-129, 100, 100),
                new PreviewGamma.Settings(129, 100, 100), new PreviewGamma.Settings(0, 12, 100),
                new PreviewGamma.Settings(0, 405, 100), new PreviewGamma.Settings(0, 100, 301)}) {
            int[] before = mono.clone();
            try {
                preview.update(invalid);
                throw new AssertionError("out-of-range tone accepted");
            } catch (IllegalArgumentException expected) {
                assert Arrays.equals(before, mono);
            }
        }
        checkQueue();
        byte[] raw = {10, 30, 50, 70};
        var view = ZoomViewport.centered(.5, 1, 1, 2, 2, 1, 1);
        IntBuffer output = IntBuffer.allocate(1);
        var tone = new PreviewGamma.Settings(17, 185, 172);
        preview.update(tone);
        new ZoomResampler().render(ByteBuffer.wrap(raw), view, output, preview.lut());
        assert output.get(0) == (0xff000000 | reference(40, tone) * 0x010101);
        assert Arrays.equals(raw, new byte[]{10, 30, 50, 70});

        for (var settings : new PreviewGamma.Settings[]{new PreviewGamma.Settings(0, 100, 160), tone}) {
            verify(preview, rgb, gains, settings);
            byte[] fixture = new byte[mono.length + rgb.length];
            for (int i = 0; i < mono.length; i++) fixture[i] = (byte) mono[i];
            for (int i = 0; i < rgb.length; i++) fixture[mono.length + i] = (byte) rgb[i];
            Files.write(Path.of(args[0], settings.brightness() == 0 ? "tone-neutral.bin" : "tone-adjusted.bin"), fixture);
        }
        measure(preview, rgb);
        System.out.println("PreviewTone PASS: 281 Gamma settings and all 256 levels, combined mono/color LUT, clipping, no extra quantization, latest IPC, buffer reuse and unchanged RAW");
    }

    private static void verify(PreviewGamma preview, int[] rgb, double[] gains, PreviewGamma.Settings tone) {
        preview.update(tone);
        assert !preview.update(tone) && preview.settings().equals(tone);
        FixedRgbPreview.compose(tone, rgb);
        int previous = 0;
        for (int dn = 0; dn < 256; dn++) {
            int value = preview.lut()[dn];
            assert value == reference(dn, tone) && value >= previous && value <= 255;
            previous = value;
            for (int channel = 0; channel < 3; channel++) {
                assert rgb[channel * 256 + dn] == reference(dn * gains[channel], tone);
            }
        }
    }

    static int reference(double input, PreviewGamma.Settings tone) {
        double linear = tone.contrast() * (input - 127.5) / 100.0 + 127.5 + tone.brightness();
        double range = Math.min(255, Math.max(0, linear));
        return (int) Math.floor(255 * Math.pow(range / 255.0, 100.0 / tone.gamma()) + 0.5);
    }

    private static void checkQueue() {
        var queue = new LiveControlQueue();
        queue.offerTone(PreviewGamma.Settings.DEFAULTS);
        var current = queue.take();
        for (int i = 0; i < 1_000; i++) {
            queue.offerTone(new PreviewGamma.Settings(i % 257 - 128, 10 + 5 * (i % 79), 20 + i % 281));
            assert queue.take() == null;
        }
        assert !queue.complete(current.token() + 1) && queue.complete(current.token());
        var latest = queue.take();
        assert latest.brightness() == 999 % 257 - 128 && latest.contrast() == 10 + 5 * (999 % 79);
        assert latest.gamma() == 20 + 999 % 281 && Double.isNaN(latest.exposure()) && Double.isNaN(latest.gain());
        assert queue.complete(latest.token()) && queue.take() == null;
    }

    private static void measure(PreviewGamma preview, int[] rgb) {
        var first = new PreviewGamma.Settings(17, 185, 172);
        var second = new PreviewGamma.Settings(-57, 65, 84);
        long[] durations = new long[1_000];
        for (int i = -1000; i < durations.length; i++) {
            var tone = (i & 1) == 0 ? first : second;
            long start = System.nanoTime();
            preview.update(tone);
            FixedRgbPreview.compose(tone, rgb);
            if (i >= 0) durations[i] = System.nanoTime() - start;
        }
        Arrays.sort(durations);
        System.out.printf(Locale.ROOT, "HOST tone LUT generation medianUs=%.3f p95Us=%.3f updates=%d%n",
                (durations[499] + durations[500]) / 2_000.0, durations[949] / 1_000.0, durations.length);
    }
}
