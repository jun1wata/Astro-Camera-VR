package com.jun1wata.astrocameravr;

import android.content.Context;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import javax.imageio.ImageIO;

public final class MonoCameraSelfTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of(args[0]), "mono-camera-");
        Context context = new Context() {
            @Override public File getFilesDir() { return root.toFile(); }
        };
        int[] bins = new int[768];
        byte[] image = new byte[17 * 17];
        image[16] = image[16 * 17] = (byte) 255;
        image[16 * 17 + 16] = 80;
        assert MonoHistogram.sample(ByteBuffer.wrap(image), 17, 17, bins) == 4;
        assert bins[0] == 1 && bins[255] == 2 && bins[80] == 1 && bins[511] == 0;
        assert MonoHistogram.sample(ByteBuffer.wrap(image), 18, 17, bins) == 0;

        for (int bits : new int[]{8, 16}) {
            int w = 67, h = 51;
            var format = FrameFormat.packed(w, h, bits, 1, null, 1, 1, null, null, 0);
            byte[] input = new byte[format.payloadBytes()];
            new Random(784 + bits).nextBytes(input);
            byte[] copy = input.clone();
            var converter = new StillRgb(input, format, "QHY5III585M", true);
            assert converter.arrayBytes() == 0 && converter.bayer() == null && !converter.corrected();
            var queue = new ArrayBlockingQueue<FrameFiles.Result>(1);
            FrameFiles.save(context, input, format, new FrameFiles.Capture(Instant.EPOCH, "QHY5III585M", 20, 1, 0, 1, 1, true),
                    ignored -> {}, queue::add);
            var saved = queue.poll(30, TimeUnit.SECONDS);
            assert saved != null && saved.complete();
            Path dir = root.resolve("frames");
            var png = dir.resolve(saved.id() + ".png");
            assert SavedPng.header(png).type() == 0 && SavedPng.header(png).bits() == bits;
            assert Arrays.equals(copy, Files.readAllBytes(dir.resolve(saved.id() + ".raw"))) && Arrays.equals(input, copy);
            var raster = ImageIO.read(png.toFile()).getRaster();
            assert raster.getNumBands() == 1;
            for (int i = 0; i < w * h; i++) {
                int sample = bits == 8 ? input[i] & 255 : (input[i * 2] & 255) | ((input[i * 2 + 1] & 255) << 8);
                assert raster.getSample(i % w, i / w, 0) == sample;
            }
            for (var entry : SavedFrames.scan(dir, ignored -> {})) {
                if (!entry.stem().equals(saved.id())) continue;
                var decoded = SavedFrames.read(entry);
                assert decoded.bayer() == null && decoded.channels() == 1 && Arrays.equals(decoded.pixels(), input);
                var viewport = ZoomViewport.centered(0.5, w / 2, h / 2, w, h, w, h);
                var renderer = new SavedStillRenderer(decoded);
                var preview = renderer.render(viewport, true, PreviewGamma.Settings.DEFAULTS);
                var tone = new PreviewGamma.Settings(52, 70, 160);
                var adjusted = renderer.render(viewport, true, tone);
                var restored = renderer.render(viewport, true, PreviewGamma.Settings.DEFAULTS);
                for (int i = 0; i < w * h; i++) {
                    int dn = input[bits == 8 ? i : i * 2 + 1] & 255;
                    assert preview.getPixel(i % w, i / w) == (0xff000000 | dn * 0x010101);
                    assert restored.getPixel(i % w, i / w) == preview.getPixel(i % w, i / w);
                    assert adjusted.getPixel(i % w, i / w)
                            == (0xff000000 | PreviewToneSelfTest.reference(dn, tone) * 0x010101);
                }
                var center = new ZoomCenter.Picture(0, 0, w, h, viewport).pick(25, 15);
                assert center != null && center.x() == 25 && center.y() == 15;
            }
            assert Arrays.equals(copy, Files.readAllBytes(dir.resolve(saved.id() + ".raw")));
        }
        var color = FrameFilesSelfTest.bayerFormat(4, 2, 8, BayerDetection.Pattern.GRBG);
        assert !new StillRgb(new byte[color.payloadBytes()], color, "QHY5III678C").corrected();
        assert PreviewDisplayMode.COLOR.applied(false) == PreviewDisplayMode.MONO;
        System.out.println("MonoCameraSelfTest PASS: histogram, PNG8/16 type 0 exact, RAW unchanged, mono PREVIEW and identity RGB profile");
    }
}
