package com.jun1wata.astrocameravr;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;

public final class SavedFileOpsSelfTest {
    private static final byte[] RAW8 = {0, 1, 2, 3, 4, 5, 6, 7};
    private static final byte[] RAW16 = {0, 0, 1, 0, 0, 1, 1, 1, 2, 1, 0, 4, 0, 127, (byte) 255, (byte) 255};

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of(args[0]), "saved-file-ops-");
        var a = SavedFramesSelfTest.fixture(dir, "frame-0", false, RAW8);
        var b = SavedFramesSelfTest.fixture(dir, "frame-1", true, RAW16);
        var removed = SavedFileOps.execute(List.of(entry(dir, "frame-0.raw")), null, ignored -> {});
        assert removed.get(0).status() == SavedFileOps.Status.SUCCESS;
        assert !Files.exists(a) && Files.exists(dir.resolve("frame-0.txt")) && Files.exists(dir.resolve("frame-0.png"));
        assert Files.exists(b);
        SavedFramesSelfTest.fixture(dir, "frame-0", false, RAW8);
        var png = entry(dir, "frame-0.png");
        var deletedPng = SavedFileOps.delete(png, Files::delete);
        assert deletedPng.status() == SavedFileOps.Status.SUCCESS;
        assert Files.exists(a) && Files.exists(dir.resolve("frame-0.txt"));
        for (String failure : new String[]{"insert", "write", "capacity", "hash", "metadata", "publish"}) {
            Store store = new Store(failure, a);
            var result = SavedFileOps.move(entry(dir, "frame-0.raw"), store, Files::delete, ignored -> {});
            assert result.status() == SavedFileOps.Status.FAILED : failure;
            assert Files.exists(a) && Files.exists(dir.resolve("frame-0.txt")) && store.rows.isEmpty() : failure;
        }
        var copy = new Store("", a);
        var left = SavedFileOps.move(entry(dir, "frame-0.raw"), copy, p -> { throw new IOException("source locked"); }, ignored -> {});
        assert left.status() == SavedFileOps.Status.COPY_SOURCE_REMAINS && left.verified() && Files.exists(a);
        assert copy.published.size() == 2;

        SavedFramesSelfTest.fixture(dir, "frame-0", false, RAW8);
        byte[] png8 = Files.readAllBytes(dir.resolve("frame-0.png"));
        byte[] png16 = Files.readAllBytes(dir.resolve("frame-1.png"));
        byte[] info16 = Files.readAllBytes(dir.resolve("frame-1.txt"));
        Store destination = new Store("collision", null);
        destination.names.add("frame-0.png");
        var moved = SavedFileOps.execute(SavedFrames.scan(dir, ignored -> {}), destination, ignored -> {});
        assert moved.size() == 4 && moved.stream().allMatch(r -> r.status() == SavedFileOps.Status.SUCCESS && r.verified());
        assert SavedFrames.scan(dir, ignored -> {}).isEmpty();
        assert !Files.exists(dir.resolve("frame-1.txt")) && !Files.exists(dir.resolve("frame-0.txt"));
        assert destination.published.size() == 6;
        assert destination.rows.values().stream().anyMatch(bytes -> Arrays.equals(bytes, RAW8));
        assert destination.rows.values().stream().anyMatch(bytes -> Arrays.equals(bytes, RAW16));
        assert destination.rows.values().stream().anyMatch(bytes -> Arrays.equals(bytes, png8));
        assert destination.rows.values().stream().anyMatch(bytes -> Arrays.equals(bytes, png16));
        assert destination.rows.values().stream().anyMatch(bytes -> Arrays.equals(bytes, info16));
        SavedFramesSelfTest.fixture(dir, "frame-0", false, RAW8);
        var unselected = SavedFramesSelfTest.fixture(dir, "frame-1", true, RAW16);
        List<SavedFrames.Entry> onlyFirst = SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.stem().equals("frame-0")).toList();
        assert SavedFileOps.execute(onlyFirst, null, ignored -> {}).stream().allMatch(r -> r.status() == SavedFileOps.Status.SUCCESS);
        assert !Files.exists(dir.resolve("frame-0.txt")) && Files.exists(unselected) && Files.exists(dir.resolve("frame-1.txt"));
        var missing = entry(dir, "frame-1.png");
        Files.delete(missing.path());
        var partial = SavedFileOps.execute(List.of(missing, entry(dir, "frame-1.raw")), null, ignored -> {});
        assert partial.get(0).status() == SavedFileOps.Status.FAILED;
        assert partial.get(1).status() == SavedFileOps.Status.SUCCESS;
        assert SavedFrames.scan(dir, ignored -> {}).isEmpty();
        var context = new Context() { @Override public File getFilesDir() { return dir.toFile(); } };
        for (int bits : new int[]{8, 16}) {
            var format = FrameFilesSelfTest.bayerFormat(4, 2, bits, BayerDetection.Pattern.RGGB);
            var shot = FrameFilesSelfTest.save(context, format, bits == 8 ? RAW8 : RAW16, bits, new java.util.ArrayList<>());
            assert shot.complete();
            Path frames = dir.resolve("frames");
            var item = entry(frames, shot.id() + ".png");
            byte[] original = Files.readAllBytes(item.path());
            var gallery = new Store("", item.path());
            var transfer = SavedFileOps.move(item, gallery, Files::delete, ignored -> {});
            assert transfer.status() == SavedFileOps.Status.SUCCESS && transfer.verified() && !Files.exists(item.path());
            assert gallery.rows.values().stream().anyMatch(bytes -> Arrays.equals(bytes, original));
            assert SavedFileOps.delete(entry(frames, shot.id() + ".raw"), Files::delete).status() == SavedFileOps.Status.SUCCESS;
            assert SavedFrames.scan(frames, ignored -> {}).isEmpty();
        }
        System.out.println("SavedFileOpsSelfTest PASS: selective delete, paired metadata, legacy and new RGB8/16 lossless transfers, collision and partial failure");
    }

    private static SavedFrames.Entry entry(Path dir, String name) throws Exception {
        return SavedFrames.scan(dir, ignored -> {}).stream().filter(e -> e.name().equals(name)).findFirst().orElseThrow();
    }

    private static final class Store implements SavedFileOps.Store {
        final String failure;
        final Path source;
        final HashMap<String, byte[]> rows = new HashMap<>();
        final HashSet<String> names = new HashSet<>(), published = new HashSet<>();
        int sequence;
        Store(String failure, Path source) { this.failure = failure; this.source = source; }
        @Override public SavedFileOps.Target create(String name, SavedFileOps.Kind kind) throws IOException {
            if (failure.equals("insert") || (failure.equals("metadata") && kind == SavedFileOps.Kind.METADATA)) {
                throw new IOException("provider insert failure");
            }
            if (!names.add(name)) {
                name = name.replace(".png", "-copy.png");
                assert names.add(name);
            }
            String uri = "memory:/" + sequence++;
            rows.put(uri, new byte[0]);
            return new SavedFileOps.Target(uri, name);
        }
        @Override public InputStream read(SavedFileOps.Target target) {
            assert source == null || Files.exists(source);
            byte[] read = rows.get(target.uri()).clone();
            if (failure.equals("hash")) read[0] ^= 2;
            if (failure.equals("capacity")) read = Arrays.copyOf(read, read.length - 1);
            return new ByteArrayInputStream(read);
        }
        @Override public OutputStream write(SavedFileOps.Target target) throws IOException {
            if (failure.equals("write")) throw new IOException("disk write failure");
            return new ByteArrayOutputStream() {
                @Override public void close() { rows.put(target.uri(), toByteArray()); }
            };
        }
        @Override public void publish(SavedFileOps.Target target) throws IOException {
            assert source == null || Files.exists(source);
            if (failure.equals("publish") && target.name().endsWith(".txt")) throw new IOException("provider update failure");
            published.add(target.uri());
        }
        @Override public void discard(SavedFileOps.Target target) {
            rows.remove(target.uri());
            published.remove(target.uri());
        }
    }
}
