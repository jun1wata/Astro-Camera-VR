package com.jun1wata.astrocameravr;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.function.Consumer;

final class SavedFrames {
    static final int MAX_FILE_BYTES = FrameFormat.MAX_SDK_BYTES;
    private static final int MAX_METADATA = 16384;
    private static final Pattern FIELD = Pattern.compile("(?:^|\\s)([A-Za-z][A-Za-z0-9]*)=([^\\s]+)");
    private static final Pattern UUID_NAME = Pattern.compile("frame-[0-9a-fA-F]{8}(?:-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}");

    record PngFormat(String layout, int bits, int channels, int type) {}
    record Metadata(String shot, Instant captured, int width, int height, int bits, int channels,
                    BayerDetection.Pattern bayer, String model, String byteOrder, long bytes, PngFormat png) {
        boolean legacyBayerRgba() { return png == null && channels == 1 && bayer != null; }
    }
    record Entry(Path path, Path marker, String stem, String shot, Instant time, boolean capturedTime,
                 boolean raw, int width, int height, int bits, int channels, long bytes, Metadata metadata, String issue) {
        String name() { return path.getFileName().toString(); }
    }
    record Image(int width, int height, int bits, int channels, byte[] pixels,
                 BayerDetection.Pattern bayer, String model) {
        byte[] displaySamples() {
            if (bits == 8) return pixels;
            return Raw16Samples.displayPlane(pixels);
        }
    }

    static boolean dimensions(int w, int h) {
        return w > 0 && h > 0 && (long) w * h <= FrameFormat.MAX_PIXELS;
    }

    static boolean regular(Path path) { return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS); }

    static List<Entry> scan(Path dir, Consumer<String> log) throws IOException {
        if (Files.notExists(dir, LinkOption.NOFOLLOW_LINKS)) return List.of();
        if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) throw new IOException("保存フォルダーを確認できません");
        var grouped = new HashMap<String, List<Path>>();
        try (var children = Files.newDirectoryStream(dir)) {
            for (Path file : children) {
                interrupted();
                String name = file.getFileName().toString();
                if (!(name.endsWith(".raw") || name.endsWith(".png")) || !regular(file)) continue;
                grouped.computeIfAbsent(name.substring(0, name.length() - 4), key -> new ArrayList<>(2)).add(file);
            }
        }
        var entries = new ArrayList<Entry>();
        for (var group : grouped.entrySet()) {
            interrupted();
            String stem = group.getKey();
            Path marker = dir.resolve(stem + ".txt");
            if (UUID_NAME.matcher(stem).matches() && !regular(marker)) {
                log.accept("SAVED_METADATA ignored_incomplete=" + stem);
                continue;
            }
            Metadata meta = null;
            try {
                if (regular(marker)) meta = metadata(marker, stem);
            } catch (IOException e) {
                log.accept("SAVED_METADATA error file=" + marker.getFileName() + " reason=" + e);
            }
            log.accept("SAVED_METADATA file=" + marker.getFileName() + " valid=" + (meta != null));
            Instant time = meta != null ? meta.captured() : null;
            boolean actualTime = time != null;
            if (!actualTime) {
                time = Instant.EPOCH;
                for (Path member : group.getValue()) {
                    try {
                        Instant edited = Files.getLastModifiedTime(member, LinkOption.NOFOLLOW_LINKS).toInstant();
                        if (edited.isAfter(time)) time = edited;
                    } catch (NoSuchFileException ignored) {
                        // The file can disappear between enumeration and inspection.
                    }
                }
            }
            for (Path file : group.getValue()) {
                try {
                    entries.add(describe(file, marker, stem, meta, time, actualTime));
                } catch (NoSuchFileException ignored) {
                    // A disappearing file is removed from the next listing.
                }
            }
        }
        entries.sort(Comparator.comparing(Entry::time).reversed().thenComparing(Entry::shot)
                .thenComparing(Entry::stem).thenComparing(Entry::name));
        return List.copyOf(entries);
    }

    private static Entry describe(Path file, Path marker, String stem, Metadata m, Instant time, boolean actualTime) throws IOException {
        boolean raw = file.getFileName().toString().endsWith(".raw");
        long size = Files.size(file);
        int w = m == null ? 0 : m.width(), h = m == null ? 0 : m.height();
        int bits = m == null ? 0 : m.bits(), channels = m == null ? 0 : m.channels();
        String issue = "";
        try {
            if (size <= 0 || size > MAX_FILE_BYTES) throw new IOException("ファイル容量が範囲外です");
            if (raw) validateRaw(m, size);
            else {
                var header = SavedPng.header(file);
                validatesPng(m, header);
                w = header.width();
                h = header.height();
                bits = header.bits();
                channels = header.type() == 6 && m != null && m.legacyBayerRgba() ? 1 : SavedPng.channels(header);
            }
        } catch (IOException e) {
            issue = e.getMessage();
        }
        return new Entry(file, marker, stem, m != null ? m.shot() : stem, time, actualTime,
                raw, w, h, bits, channels, size, m, issue);
    }

    private static Metadata metadata(Path file, String stem) throws IOException {
        byte[] bytes;
        try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) { bytes = readUpTo(in, MAX_METADATA + 1); }
        if (bytes.length > MAX_METADATA) throw new IOException("メタデータ容量上限");
        var fields = new HashMap<String, String>();
        var matches = FIELD.matcher(new String(bytes, StandardCharsets.UTF_8));
        while (matches.find()) fields.putIfAbsent(matches.group(1), matches.group(2));
        int w = number(fields.get("width")), h = number(fields.get("height"));
        int bits = number(fields.get("bits")), channels = number(fields.get("channels"));
        if (!dimensions(w, h) || (bits != 8 && bits != 16) || (channels != 1 && !(channels == 3 && bits == 8))) {
            throw new IOException("寸法・ビット深度・チャンネル数が不明です");
        }
        String shot = fields.getOrDefault("shotId", stem);
        if (UUID_NAME.matcher(stem).matches() && !stem.equals(shot)) throw new IOException("撮影IDが一致しません");
        Instant time = instant(fields.get("acquiredUtc"));
        if (time == null) time = instant(fields.get("acquired"));
        BayerDetection.Pattern bayer = null;
        String phase = fields.getOrDefault("bayer", "");
        if (channels == 1 && !"MONOCHROME".equals(fields.get("cameraColor")) && !"MONO".equals(fields.get("rawLayout"))) {
            for (var pattern : BayerDetection.Pattern.values()) {
                if (pattern.name().equalsIgnoreCase(phase)) bayer = pattern;
            }
        }
        String layout = fields.getOrDefault("pngLayout", "");
        PngFormat png = ("RGB".equals(layout) || "GRAY".equals(layout))
                ? new PngFormat(layout, number(fields.get("pngBitDepth")), number(fields.get("pngChannels")),
                        number(fields.get("pngColorType"))) : null;
        return new Metadata(shot, time, w, h, bits, channels, bayer, fields.getOrDefault("cameraModel", ""),
                fields.getOrDefault("rawByteOrder", "").toLowerCase(Locale.ROOT), number(fields.get("bytes")), png);
    }

    private static int number(String text) {
        try { return Integer.parseInt(text); }
        catch (NumberFormatException e) { return -1; }
    }

    private static Instant instant(String text) {
        if (text == null) return null;
        try { return Instant.parse(text); }
        catch (DateTimeParseException e) { return null; }
    }

    private static void validateRaw(Metadata m, long size) throws IOException {
        if (m == null) throw new IOException("RAWのメタデータがありません");
        long expected = (long) m.width() * m.height() * m.channels() * (m.bits() / 8);
        if (expected != size || (m.bytes() != -1 && m.bytes() != size)) throw new IOException("RAW容量が一致しません");
        if (m.bits() == 16 && !"little-endian".equals(m.byteOrder())) throw new IOException("RAW16のバイト順が不明です");
    }

    private static void validatesPng(Metadata m, SavedPng.Header h) throws IOException {
        if (m != null && (m.width() != h.width() || m.height() != h.height() || m.bits() != h.bits())) {
            throw new IOException("PNGとメタデータの寸法またはビット深度が一致しません");
        }
        if (m != null && m.png() != null) {
            int declaredType = "RGB".equals(m.png().layout()) ? PngEncoder.RGB : PngEncoder.GRAY;
            if (m.png().bits() != h.bits() || m.png().channels() != SavedPng.channels(h)
                    || m.png().type() != declaredType || h.type() != declaredType) {
                throw new IOException("PNGとメタデータの画素形式が一致しません");
            }
        }
    }

    static Image read(Entry entry) throws IOException {
        interrupted();
        Path file = entry.path();
        if (!regular(file)) throw new IOException("画像が見つかりません");
        long length = Files.size(file);
        if (length <= 0 || length > MAX_FILE_BYTES) throw new IOException("ファイル容量が範囲外です");
        if (!entry.issue().isEmpty()) throw new IOException(entry.issue());
        Metadata m = entry.metadata();
        if (entry.raw()) {
            validateRaw(m, length);
            byte[] pixels;
            try (var in = Files.newInputStream(file, LinkOption.NOFOLLOW_LINKS)) {
                pixels = readUpTo(in, (int) length);
                if (pixels.length != length || in.read() != -1) throw new IOException("RAWが読み込み中に変化しました");
            }
            if (m.channels() == 3) {
                for (int i = 0; i < pixels.length; i += 3) {
                    byte blue = pixels[i];
                    pixels[i] = pixels[i + 2];
                    pixels[i + 2] = blue;
                }
            }
            return new Image(m.width(), m.height(), m.bits(), m.channels(), pixels, m.bayer(), m.model());
        }
        var decoded = SavedPng.read(file, m != null && m.legacyBayerRgba());
        var h = decoded.header();
        validatesPng(m, h);
        return new Image(h.width(), h.height(), h.bits(), decoded.channels(), decoded.samples(),
                m != null && decoded.channels() == 1 ? m.bayer() : null, m != null ? m.model() : "");
    }

    private static byte[] readUpTo(InputStream in, int limit) throws IOException {
        byte[] bytes = new byte[limit];
        int offset = 0;
        while (offset < limit) {
            interrupted();
            int count = in.read(bytes, offset, Math.min(65536, limit - offset));
            if (count == -1) return java.util.Arrays.copyOf(bytes, offset);
            offset += count;
        }
        return bytes;
    }

    static void interrupted() throws InterruptedIOException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
    }

    private SavedFrames() {}
}
