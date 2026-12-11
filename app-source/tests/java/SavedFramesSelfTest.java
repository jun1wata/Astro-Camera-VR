package com.jun1wata.astrocameravr;

import android.content.Context;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.IntBuffer;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import javax.imageio.ImageIO;

public final class SavedFramesSelfTest {
    private static final String CURRENT = "frame-2d691071-988d-4981-a9d9-ff9da60c331d";

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of(args[0]), "saved-frames-");
        byte[] raw8 = {0, 10, (byte) 255, 13, 14, (byte) 255, (byte) 128, 42};
        byte[] raw16 = {0, 0, (byte) 255, 0, 0, 1, 1, 1, 47, (byte) 128, 0, 64, (byte) 254, (byte) 255, (byte) 255, (byte) 255};
        Path eight = fixture(dir, "frame-0", false, raw8);
        Path sixteen = fixture(dir, CURRENT, true, raw16);
        Files.setLastModifiedTime(eight, FileTime.from(Instant.parse("2027-01-01T00:00:00Z")));
        Path loose = png8(dir.resolve("loose.png"), raw8);
        Files.setLastModifiedTime(loose, FileTime.from(Instant.parse("2020-01-01T00:00:00Z")));
        Files.write(dir.resolve("frame-10000000-1000-1000-1000-100000000000.raw"), raw8);
        Files.write(dir.resolve("write.raw.tmp"), raw8);
        var entries = SavedFrames.scan(dir, ignored -> {});
        var sha256 = MessageDigest.getInstance("SHA-256");
        var hashes = new java.util.HashMap<Path, byte[]>();
        try (var files = Files.list(dir)) {
            for (Path file : files.toList()) hashes.put(file, sha256.digest(Files.readAllBytes(file)));
        }
        assert entries.size() == 5;
        assert entries.get(0).stem().equals(CURRENT) && entries.get(1).stem().equals(CURRENT);
        assert entries.get(2).stem().equals("frame-0") && entries.get(3).stem().equals("frame-0");
        assert !entries.get(4).capturedTime();
        var a = SavedFrames.read(entries.get(0));
        var b = SavedFrames.read(entries.get(1));
        assert a.bits() == 16 && a.channels() == 1 && a.bayer() == BayerDetection.Pattern.RGGB;
        assert Arrays.equals(a.pixels(), raw16) && Arrays.equals(b.pixels(), raw16);
        byte[] top = {0, 0, 1, 1, (byte) 128, 64, (byte) 255, (byte) 255};
        assert Arrays.equals(a.displaySamples(), top) && Arrays.equals(b.displaySamples(), top);
        var c = SavedFrames.read(entries.get(2));
        var d = SavedFrames.read(entries.get(3));
        assert c.bits() == 8 && c.channels() == 1 && c.bayer() == BayerDetection.Pattern.RGGB;
        assert Arrays.equals(c.pixels(), raw8) && Arrays.equals(d.pixels(), raw8);
        assert SavedFrames.read(entries.get(4)).bayer() == null;
        assert Files.size(sixteen) == 16;
        for (double zoom : new double[]{0.5, 1.0, 4.0}) {
            assert Arrays.equals(render(a, zoom), render(b, zoom));
            assert Arrays.equals(render(c, zoom), render(d, zoom));
            var viewport = ZoomViewport.centered(zoom, 2, 1, 4, 2, 2, 1);
            assert new ZoomCenter.Picture(0, 0, 400, 200, viewport).pick(200, 100).equals(new ZoomCenter.RawPoint(2, 1));
        }
        var fit = RoiChoices.fit(4, 2, 1446, 1090);
        assert fit.width() == 1446 && fit.height() == 723;
        for (var item : hashes.entrySet()) {
            assert Arrays.equals(item.getValue(), sha256.digest(Files.readAllBytes(item.getKey()))) : item.getKey();
        }
        byte[] large = new byte[267 * 152 * 2];
        new java.util.Random(585).nextBytes(large);
        Path largePng = dir.resolve("large.png");
        png16(largePng, large, 267, 152);
        assert Arrays.equals(SavedPng.read(largePng, true).samples(), large);

        var misleading = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 2; y++) for (int x = 0; x < 4; x++) misleading.setRGB(x, y, 0xff303030);
        misleading.setRGB(3, 1, 0xff210a30); // Match gray first, then prove this is actual RGB.
        ImageIO.write(misleading, "png", loose.toFile());
        Files.copy(dir.resolve("frame-0.txt"), dir.resolve("loose.txt"));
        var ambiguous = SavedFrames.read(find(dir, loose));
        assert ambiguous.channels() == 3 && ambiguous.bayer() == null;
        assert Arrays.equals(new byte[]{48, 48, 48}, Arrays.copyOf(ambiguous.pixels(), 3));

        modern(dir, 8);
        modern(dir, 16);

        var validPng = dir.resolve(CURRENT + ".png");
        byte[] broken = Files.readAllBytes(validPng);
        broken[broken.length - 5] ^= 1;
        Files.write(validPng, broken);
        rejects(SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.path().equals(validPng)).findFirst().orElseThrow());
        Files.write(eight, new byte[7]);
        rejects(SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.path().equals(eight)).findFirst().orElseThrow());
        for (String field : new String[]{"width=0", "bits=12"}) {
            fixture(dir, "frame-0", false, raw8);
            Path meta = dir.resolve("frame-0.txt");
            Files.writeString(meta, Files.readString(meta).replace(field.startsWith("width") ? "width=4" : "bits=8", field));
            rejects(SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.path().equals(eight)).findFirst().orElseThrow());
        }
        Files.delete(dir.resolve("frame-0.txt"));
        rejects(SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.path().equals(eight)).findFirst().orElseThrow());
        System.out.println("SavedFramesSelfTest PASS: legacy RAW/PNG 8/16, new RGB8/16 preview/Gamma without second correction, ambiguous RGB, SHA-256, CRC and metadata");
    }

    static Path fixture(Path dir, String stem, boolean sixteen, byte[] raw) throws Exception {
        Path data = Files.write(dir.resolve(stem + ".raw"), raw);
        Files.writeString(dir.resolve(stem + ".txt"), "trial=1 frame=2 width=4 height=2 bits="
                + (sixteen ? 16 : 8) + " channels=1 bytes=" + raw.length + " layout=RAW Bayer samples bayer=RGGB"
                + "\nshotId=" + stem + "\ncameraModel=QHY5III585C\nacquiredUtc="
                + (sixteen ? "2026-12-08T10:00:00Z" : "2026-12-07T10:00:00Z")
                + "\nrawByteOrder=" + (sixteen ? "little-endian" : "not_applicable"));
        Path png = dir.resolve(stem + ".png");
        if (sixteen) png16(png, raw, 4, 2);
        else png8(png, raw);
        return data;
    }

    private static Path png8(Path file, byte[] raw) throws IOException {
        var image = new BufferedImage(4, 2, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < raw.length; i++) image.setRGB(i % 4, i / 4, 0xff000000 | (raw[i] & 255) * 0x010101);
        assert ImageIO.write(image, "png", file.toFile());
        return file;
    }

    private static void png16(Path path, byte[] raw, int w, int h) throws IOException {
        var image = new BufferedImage(w, h, BufferedImage.TYPE_USHORT_GRAY);
        short[] values = new short[w * h];
        for (int i = 0; i < values.length; i++) values[i] = (short) ((raw[2 * i] & 255) | ((raw[2 * i + 1] & 255) << 8));
        image.getRaster().setDataElements(0, 0, w, h, values);
        assert ImageIO.write(image, "png", path.toFile());
    }

    private static void modern(Path root, int bits) throws Exception {
        var context = new Context() { @Override public File getFilesDir() { return root.toFile(); } };
        var format = FrameFilesSelfTest.bayerFormat(4, 2, bits, BayerDetection.Pattern.RGGB);
        byte[] raw = new byte[format.payloadBytes()];
        new java.util.Random(425 + bits).nextBytes(raw);
        var capture = FrameFilesSelfTest.save(context, format, raw, bits, new java.util.ArrayList<>());
        assert capture.complete();
        Path dir = root.resolve("frames");
        Path png = dir.resolve(capture.id() + ".png"), marker = dir.resolve(capture.id() + ".txt");
        var sha = MessageDigest.getInstance("SHA-256");
        byte[] hash = sha.digest(Files.readAllBytes(png));
        var entry = find(dir, png);
        var image = SavedFrames.read(entry);
        assert entry.channels() == 3 && image.channels() == 3 && image.bayer() == null && image.bits() == bits;
        assert SavedFrames.read(find(dir, dir.resolve(capture.id() + ".raw"))).bayer() == BayerDetection.Pattern.RGGB;
        var raster = ImageIO.read(png.toFile()).getRaster();
        var viewport = ZoomViewport.centered(0.5, 2, 1, 4, 2, 4, 2); // Fit puts all source samples on a 1:1 raster here.
        var renderer = new SavedStillRenderer(image);
        var color = renderer.render(viewport, true, PreviewGamma.Settings.DEFAULTS);
        var gammaMono = renderer.render(viewport, false, new PreviewGamma.Settings(0, 100, 180));
        var tone = new PreviewGamma.Settings(-21, 145, 180);
        var adjusted = renderer.render(viewport, true, tone);
        var adjustedMono = renderer.render(viewport, false, tone);
        var restored = renderer.render(viewport, true, PreviewGamma.Settings.DEFAULTS);
        var adjustedAgain = renderer.render(viewport, true, tone);
        var gamma = new PreviewGamma();
        gamma.update(180);
        byte[] samples = image.pixels();
        byte[] display = image.displaySamples();
        for (int i = 0; i < 8; i++) {
            int rgb = 0xff000000;
            for (int channel = 0; channel < 3; channel++) {
                int at = i * 3 + channel;
                int sample = bits == 8 ? samples[at] & 255 : (samples[2 * at] & 255) | ((samples[2 * at + 1] & 255) << 8);
                assert sample == raster.getSample(i % 4, i / 4, channel);
                int high = sample >>> (bits - 8);
                assert (display[at] & 255) == high;
                rgb |= high << (16 - 8 * channel);
            }
            assert color.getPixel(i % 4, i / 4) == rgb;
            assert restored.getPixel(i % 4, i / 4) == rgb;
            int expectedColor = 0xff000000;
            for (int shift : new int[]{16, 8, 0}) {
                expectedColor |= PreviewToneSelfTest.reference((rgb >>> shift) & 255, tone) << shift;
            }
            assert adjusted.getPixel(i % 4, i / 4) == expectedColor;
            assert adjustedAgain.getPixel(i % 4, i / 4) == expectedColor;
            int gray = (77 * ((rgb >>> 16) & 255) + 150 * ((rgb >>> 8) & 255) + 29 * (rgb & 255) + 128) >> 8;
            assert gammaMono.getPixel(i % 4, i / 4) == (0xff000000 | gamma.lut()[gray] * 0x010101);
            assert adjustedMono.getPixel(i % 4, i / 4)
                    == (0xff000000 | PreviewToneSelfTest.reference(gray, tone) * 0x010101);
        }
        Path plain = Files.copy(png, dir.resolve("plain-" + bits + ".png"));
        assert SavedFrames.read(find(dir, plain)).channels() == 3;
        String modern = Files.readString(marker);
        Files.writeString(marker, modern.replace("pngLayout=RGB", "pngLayout=UNKNOWN"));
        assert SavedFrames.read(find(dir, png)).bayer() == null; // Type 2 takes priority even with a RAW Bayer marker.
        Files.writeString(marker, modern.replace("pngChannels=3", "pngChannels=1"));
        rejects(find(dir, png));
        assert Arrays.equals(hash, sha.digest(Files.readAllBytes(png)));
    }

    private static SavedFrames.Entry find(Path dir, Path path) throws IOException {
        return SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.path().equals(path)).findFirst().orElseThrow();
    }

    private static int[] render(SavedFrames.Image image, double zoom) {
        var viewport = ZoomViewport.centered(zoom, 2, 1, image.width(), image.height(), 2, 1);
        var output = IntBuffer.allocate(2);
        new ZoomResampler().render(ByteBuffer.wrap(image.displaySamples()), viewport, output, null);
        return output.array();
    }

    private static void rejects(SavedFrames.Entry entry) {
        try {
            SavedFrames.read(entry);
            throw new AssertionError("accepted " + entry.name());
        } catch (IOException expected) {
            assert !expected.getMessage().isEmpty();
        }
    }
}
