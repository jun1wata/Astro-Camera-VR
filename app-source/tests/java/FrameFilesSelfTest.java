package com.jun1wata.astrocameravr;

import android.content.Context;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

public final class FrameFilesSelfTest {
    private static final int[] RAMP16 = {0, 1, 127, 128, 255, 256, 257, 1023, 4095, 16383, 32767, 32768, 65534, 65535};

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[0]);
        Path root = Files.createTempDirectory(output, "frames-rgb-");
        Context context = new Context() {
            @Override public File getFilesDir() { return root.toFile(); }
        };
        int complete = 0;
        var missingCfa = FrameFormat.packed(2, 2, 8, 1, new FrameFormat.Rect(0, 0, 2, 2),
                1, 1, null, null, 0);
        var unclassified = new ArrayBlockingQueue<FrameFiles.Result>(1);
        byte[] pattern = {0, 1, 127, (byte) 255};
        FrameFiles.save(context, pattern, missingCfa,
                new FrameFiles.Capture(Instant.EPOCH, "fixture-color", 100, 0, 0, 0, 1, false, true),
                ignored -> {}, unclassified::add);
        var saved = unclassified.poll(10, TimeUnit.SECONDS);
        assert saved != null && saved.complete();
        Path fallbackFiles = root.resolve("frames").resolve(saved.id());
        assert Arrays.equals(pattern, Files.readAllBytes(Path.of(fallbackFiles + ".raw")));
        assert SavedPng.header(Path.of(fallbackFiles + ".png")).type() == PngEncoder.GRAY;
        assert Files.readString(Path.of(fallbackFiles + ".txt")).contains("rawLayout=BAYER_UNKNOWN");
        for (String extension : new String[]{".raw", ".png", ".txt"}) Files.delete(Path.of(fallbackFiles + extension));
        Path first = null;
        byte[] firstPng = null;
        for (int bits : new int[]{8, 16}) {
            for (var bayer : BayerDetection.Pattern.values()) {
                var format = bayerFormat(13, 11, bits, bayer);
                byte[] mosaic = new byte[format.payloadBytes()];
                for (int i = 0; i < 13 * 11; i++) {
                    int sample = bits == 8 ? (i * 113 + i / 13 * 29 + 7) & 255 : RAMP16[i % RAMP16.length];
                    mosaic[i * (bits / 8)] = (byte) sample;
                    if (bits == 16) mosaic[i * 2 + 1] = (byte) (sample >>> 8);
                }
                if (bits == 8) checkLiveFixture(output, mosaic, bayer);
                Path file = verifyPair(context, format, mosaic, true, ++complete);
                if (first == null) { first = file; firstPng = Files.readAllBytes(file); }
            }
            var white = bayerFormat(2, 2, bits, BayerDetection.Pattern.RGGB);
            byte[] max = new byte[white.payloadBytes()];
            Arrays.fill(max, (byte) 255);
            verifyPair(context, white, max, true, ++complete);
            var sourcePhase = FrameFormat.packed(13, 11, bits, 1, new FrameFormat.Rect(1, 1, 13, 11), 1, 1,
                    BayerDetection.Pattern.RGGB, BayerDetection.Basis.SENSOR, 0);
            byte[] offsetInput = new byte[sourcePhase.payloadBytes()];
            new Random(718 + bits).nextBytes(offsetInput);
            verifyPair(context, sourcePhase, offsetInput, true, ++complete);
            for (int width : new int[]{2892, 3856}) {
                var format = bayerFormat(width, 2180, bits, BayerDetection.Pattern.RGGB);
                byte[] fixture = new byte[format.payloadBytes()];
                new Random(585 + bits).nextBytes(fixture); // Same default-ROI fixture as Stage 2.2.4.
                Path png = verifyPair(context, format, fixture, false, ++complete);
                System.out.println("RAW regression fixture RAW" + bits + " " + width + "x2180 " + png.getFileName());
                var preview = new PreviewGamma();
                for (var tone : new PreviewGamma.Settings[]{new PreviewGamma.Settings(45, 170, 155),
                        new PreviewGamma.Settings(-60, 55, 80)}) {
                    preview.update(tone);
                    byte[] display = new byte[8];
                    for (int i = 0; i < display.length; i++) display[i] = fixture[i * (bits / 8) + bits / 8 - 1];
                    Raw8HalfPreview.copyArgb(java.nio.ByteBuffer.wrap(display), 4, 2,
                            java.nio.IntBuffer.allocate(2), preview.lut());
                    var repeated = save(context, format, fixture, ++complete, new ArrayList<>());
                    assert repeated.complete();
                    Path dir = png.getParent();
                    String stem = png.getFileName().toString().replace(".png", "");
                    assert Files.mismatch(png, dir.resolve(repeated.id() + ".png")) == -1;
                    assert Files.mismatch(dir.resolve(stem + ".raw"), dir.resolve(repeated.id() + ".raw")) == -1;
                    System.out.println("Tone/save bytes match RAW" + bits + " " + width + "x2180 " + tone);
                }
            }
        }

        byte[] bgr = {0, 0, (byte) 255, 0, (byte) 255, 0, (byte) 255, 0, 0, 5, 5, 5};
        var fallback = FrameFormat.packed(2, 2, 8, 3, null, 1, 1, null, null, 0);
        Path png = verifyPair(context, fallback, bgr, false, ++complete);
        assert Arrays.equals(new int[]{0xffff0000, 0xff00ff00, 0xff0000ff, 0xff050505},
                ImageIO.read(png.toFile()).getRGB(0, 0, 2, 2, null, 0, 2));
        assert Arrays.equals(firstPng, Files.readAllBytes(first));

        var unknown = FrameFormat.packed(2, 2, 8, 1, null, 1, 1, null, null, 0);
        assert !save(context, unknown, new byte[4], 90, new ArrayList<>()).complete();
        assert !save(context, fallback, new byte[1], 91, new ArrayList<>()).complete();
        try (var files = Files.list(root.resolve("frames"))) { assert files.count() == 3L * complete; }
        System.out.println("FrameFilesSelfTest PASS: 8/16-bit independent Bayer reference and RGB PNG all samples; RAW bytes unchanged; source phase, metadata, rollback and unique groups");
    }

    static FrameFormat bayerFormat(int w, int h, int bits, BayerDetection.Pattern pattern) {
        return FrameFormat.packed(w, h, bits, 1, new FrameFormat.Rect(w == 2892 ? 482 : 0, 0, w, h), 1, 1,
                pattern, BayerDetection.Basis.OUTPUT, 0).withGenerations(41, 3);
    }

    static FrameFiles.Result save(Context context, FrameFormat format, byte[] input, int frame, ArrayList<String> logs)
            throws Exception {
        var capture = new FrameFiles.Capture(Instant.parse("2026-12-08T00:00:00Z"), "QHY5III585C", 20000, 20, 20, 42, frame);
        var queue = new ArrayBlockingQueue<FrameFiles.Result>(1);
        FrameFiles.save(context, input, format, capture, logs::add, queue::add);
        var result = queue.poll(60, TimeUnit.SECONDS);
        assert result != null : "save did not finish";
        return result;
    }

    private static Path verifyPair(Context context, FrameFormat format, byte[] mosaic, boolean independent, int frame)
            throws Exception {
        byte[] original = mosaic.clone();
        var logs = new ArrayList<String>();
        var result = save(context, format, mosaic, frame, logs);
        assert result.complete() && result.raw() && result.png() : result.error();
        var dir = context.getFilesDir().toPath().resolve("frames");
        Path png = dir.resolve(result.id() + ".png");
        assert Arrays.equals(mosaic, original);
        assert Arrays.equals(Files.readAllBytes(dir.resolve(result.id() + ".raw")), original);
        var header = SavedPng.header(png);
        int w = format.width(), h = format.height(), bits = format.bits();
        assert header.width() == w && header.height() == h && header.bits() == bits && header.type() == 2;
        var picture = ImageIO.read(png.toFile());
        var raster = picture.getRaster();
        assert picture.getWidth() == w && picture.getHeight() == h && !picture.getColorModel().hasAlpha();
        assert raster.getNumBands() == 3 && Arrays.equals(raster.getSampleModel().getSampleSize(), new int[]{bits, bits, bits});

        var packed = new StillRgb(original, format, "QHY5III585C");
        byte[] scanline = new byte[1 + w * 3 * (bits / 8)];
        int[] imageRow = new int[w * 3];
        int maxError = 0, mismatches = 0, lowByteCount = 0;
        String phase = independent ? (format.bayerBasis() == BayerDetection.Basis.SENSOR ? "BGGR" : format.bayer().name()) : null;
        for (int y = 0; y < h; y++) {
            packed.writeScanline(y, scanline);
            raster.getPixels(0, y, w, 1, imageRow);
            for (int i = 0; i < imageRow.length; i++) {
                int expected = bits == 8 ? scanline[1 + i] & 255
                        : ((scanline[1 + 2 * i] & 255) << 8) | (scanline[2 + 2 * i] & 255);
                int error = Math.abs(expected - imageRow[i]);
                if (independent) error = Math.max(error, Math.abs(expected - reference(original, w, h, bits, phase, i / 3, y, i % 3)));
                if (error != 0) mismatches++;
                maxError = Math.max(maxError, error);
                if (bits == 16 && (imageRow[i] & 255) != 0) lowByteCount++;
            }
        }
        assert mismatches == 0 && maxError == 0 : mismatches + " " + maxError + " " + png;
        assert bits == 8 || lowByteCount > 0;
        String metadata = Files.readString(dir.resolve(result.id() + ".txt"));
        assert metadata.contains("shotId=" + result.id()) && metadata.contains("pngBitDepth=" + bits);
        assert metadata.contains("pngLayout=RGB\npngChannels=3\npngColorType=2") && metadata.contains("pngGammaApplied=false");
        assert metadata.contains("pngDebayered=" + (format.channels() == 1));
        if (format.channels() == 1) {
            assert metadata.contains("rawLayout=BAYER") && metadata.contains("pngRgbGains=0.524390244,0.401869159,1.000000000");
            assert metadata.contains("pngInputBayer=" + packed.bayer()) && metadata.contains("pngDebayerMethod=BILINEAR_REFLECT");
            assert metadata.contains("connectionGeneration=" + format.connectionGeneration());
        }
        assert logs.size() == 2 && logs.get(0).contains("pngEncodeUs=") && logs.get(1).contains("complete=true");
        if (w >= 2892) {
            System.out.printf("RGB%d %dx%d samples=%d mismatches=%d maxError=%d nonzeroLowBytes=%d%n",
                    bits, w, h, (long) w * h * 3, mismatches, maxError, lowByteCount);
            System.out.println(logs.get(0));
        }
        return png;
    }

    private static int reference(byte[] raw, int w, int h, int bits, String phase, int x, int y, int channel) {
        char target = "RGB".charAt(channel);
        int sample;
        if (site(phase, x, y) == target) sample = read(raw, y * w + x, bits);
        else {
            int sum = 0, count = 0;
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                int px = reflect(x + dx, w), py = reflect(y + dy, h);
                if (site(phase, px, py) == target) {
                    sum += read(raw, py * w + px, bits);
                    count++;
                }
            }
            sample = (sum + count / 2) / count;
        }
        return switch (channel) { case 0 -> (86 * sample + 82) / 164; case 1 -> (86 * sample + 107) / 214; default -> sample; };
    }

    private static char site(String phase, int x, int y) { return phase.charAt(2 * (y & 1) + (x & 1)); }
    private static int reflect(int v, int end) { return Math.min(Math.abs(v), 2 * (end - 1) - v); }
    private static int read(byte[] raw, int i, int bits) {
        return bits == 8 ? raw[i] & 255 : (raw[2 * i] & 255) | ((raw[2 * i + 1] & 255) << 8);
    }

    private static void checkLiveFixture(Path output, byte[] raw, BayerDetection.Pattern pattern) throws IOException {
        var bytes = new byte[13 * 11 * 3];
        var row = new int[13 * 3];
        for (int y = 0; y < 11; y++) {
            StillRgb.debayerRow(raw, 13, 11, 8, pattern, y, row);
            for (int i = 0; i < row.length; i++) bytes[y * row.length + i] = (byte) row[i];
        }
        Files.write(output.resolve("still-rgb8-" + pattern.ordinal() + ".bin"), bytes);
    }
}
