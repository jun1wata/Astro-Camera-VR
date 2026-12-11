package com.jun1wata.astrocameravr;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

final class SavedFileOps {
    enum Status { SUCCESS, FAILED, COPY_SOURCE_REMAINS, METADATA_CLEANUP_FAILED, UNPROCESSED }
    enum Kind { PNG, RAW, METADATA }
    record Result(String name, Status status, String reason, boolean verified) {}
    record Target(String uri, String name) {}
    interface Store {
        Target create(String displayName, Kind kind) throws IOException;
        InputStream read(Target target) throws IOException;
        OutputStream write(Target target) throws IOException;
        void publish(Target target) throws IOException;
        void discard(Target target) throws IOException;
    }
    interface Remove { void remove(Path path) throws IOException; }
    record Fingerprint(long size, String sha256) {}

    static List<Result> execute(List<SavedFrames.Entry> entries, Store moveTo, Consumer<String> log) {
        var results = new ArrayList<Result>(entries.size());
        for (SavedFrames.Entry entry : entries) {
            Result result;
            if (Thread.currentThread().isInterrupted()) result = new Result(entry.name(), Status.UNPROCESSED, "中断", false);
            else result = moveTo == null ? delete(entry, Files::delete) : move(entry, moveTo, Files::delete, log);
            log.accept((moveTo == null ? "SAVED_DELETE_RESULT " : "SAVED_MOVE_RESULT ") + result);
            results.add(result);
        }
        return List.copyOf(results);
    }

    static Result delete(SavedFrames.Entry entry, Remove remove) {
        try {
            checkSource(entry);
            remove.remove(entry.path());
        } catch (IOException | RuntimeException e) {
            return new Result(entry.name(), Status.FAILED, e.toString(), false);
        }
        return cleanup(entry, remove, false);
    }

    static Result move(SavedFrames.Entry entry, Store store, Remove remove, Consumer<String> log) {
        var targets = new ArrayList<Target>(2);
        boolean verified = false;
        try {
            checkSource(entry);
            if (!entry.issue().isEmpty()) throw new IOException(entry.issue());
            if (entry.raw() && (!SavedFrames.regular(entry.marker()) || entry.metadata() == null)) {
                throw new IOException("対応するRAWメタデータがありません");
            }
            // The provider allocates a new row. A shared unique stem keeps RAW and TXT paired.
            String requested = entry.raw() ? entry.stem() + "-" + UUID.randomUUID().toString().substring(0, 12) + ".raw"
                    : entry.name();
            Fingerprint original = transfer(entry.path(), requested, entry.raw() ? Kind.RAW : Kind.PNG, store, targets, log);
            Fingerprint marker = null;
            if (entry.raw()) {
                String actual = targets.get(0).name();
                if (!actual.endsWith(".raw")) throw new IOException("RAW移動先の拡張子が一致しません");
                String name = actual.substring(0, actual.length() - 4) + ".txt";
                marker = transfer(entry.marker(), name, Kind.METADATA, store, targets, log);
                if (!targets.get(1).name().equals(name)) throw new IOException("RAWとTXTの移動先名を揃えられません");
            }
            if (!original.equals(fingerprint(entry.path()))
                    || (marker != null && !marker.equals(fingerprint(entry.marker())))) {
                throw new IOException("コピー中に移動元が変化しました");
            }
            for (Target target : targets) {
                store.publish(target);
                log.accept("SAVED_MOVE_PUBLISHED uri=" + target.uri() + " file=" + target.name());
            }
            verified = true;
            try {
                remove.remove(entry.path());
                log.accept("SAVED_MOVE_SOURCE_REMOVED file=" + entry.name());
            } catch (IOException | RuntimeException e) {
                return new Result(entry.name(), Status.COPY_SOURCE_REMAINS, e.toString(), true);
            }
            return cleanup(entry, remove, true);
        } catch (IOException | RuntimeException e) {
            return new Result(entry.name(), Status.FAILED, e.toString(), verified);
        } finally {
            if (!verified) {
                for (Target target : targets) {
                    try { store.discard(target); }
                    catch (IOException | RuntimeException e) {
                        log.accept("SAVED_MOVE_CLEANUP_FAILED uri=" + target.uri() + " reason=" + e);
                    }
                }
            }
        }
    }

    private static Fingerprint transfer(Path source, String name, Kind kind, Store store, List<Target> targets,
                                        Consumer<String> log) throws IOException {
        Fingerprint original = fingerprint(source);
        Target target = store.create(name, kind);
        targets.add(target);
        log.accept("SAVED_MOVE_DESTINATION source=" + source.getFileName() + " destination=" + target.name()
                + " uri=" + target.uri() + " pending=true kind=" + kind);
        try (var in = Files.newInputStream(source, LinkOption.NOFOLLOW_LINKS); var out = store.write(target)) {
            stream(in, out);
        }
        Fingerprint copy;
        try (var in = store.read(target)) { copy = stream(in, null); }
        log.accept("SAVED_MOVE_VERIFY source=" + source.getFileName() + " destination=" + target.name()
                + " uri=" + target.uri() + " sourceBytes=" + original.size() + " destinationBytes=" + copy.size()
                + " sourceSha256=" + original.sha256() + " destinationSha256=" + copy.sha256()
                + " matched=" + original.equals(copy));
        if (!original.equals(copy)) throw new IOException("移動先の容量またはSHA-256が一致しません");
        return original;
    }

    private static Fingerprint fingerprint(Path path) throws IOException {
        if (!SavedFrames.regular(path)) throw new IOException("ファイルが存在しません: " + path.getFileName());
        try (var in = Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS)) { return stream(in, null); }
    }

    private static Fingerprint stream(InputStream in, OutputStream out) throws IOException {
        MessageDigest hash;
        try { hash = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException e) { throw new IOException(e); }
        byte[] buffer = new byte[64 * 1024];
        long total = 0;
        int size;
        while ((size = in.read(buffer)) != -1) {
            SavedFrames.interrupted();
            total += size;
            if (total > SavedFrames.MAX_FILE_BYTES) throw new IOException("ファイル容量上限");
            if (out != null) out.write(buffer, 0, size);
            hash.update(buffer, 0, size);
        }
        var hex = new StringBuilder(64);
        for (byte value : hash.digest()) hex.append(Character.forDigit((value & 255) >>> 4, 16))
                .append(Character.forDigit(value & 15, 16));
        return new Fingerprint(total, hex.toString());
    }

    private static void checkSource(SavedFrames.Entry entry) throws IOException {
        if (!SavedFrames.regular(entry.path()) || Files.size(entry.path()) != entry.bytes()) {
            throw new IOException("対象ファイルが消失、または一覧表示後に変化しました");
        }
    }

    private static Result cleanup(SavedFrames.Entry entry, Remove remove, boolean verified) {
        Path dir = entry.path().getParent();
        try {
            if (Files.notExists(dir.resolve(entry.stem() + ".raw"), LinkOption.NOFOLLOW_LINKS)
                    && Files.notExists(dir.resolve(entry.stem() + ".png"), LinkOption.NOFOLLOW_LINKS)
                    && SavedFrames.regular(entry.marker())) {
                remove.remove(entry.marker());
            }
        } catch (IOException | RuntimeException e) {
            return new Result(entry.name(), Status.METADATA_CLEANUP_FAILED, e.toString(), verified);
        }
        return new Result(entry.name(), Status.SUCCESS, "", verified);
    }

    private SavedFileOps() {}
}
