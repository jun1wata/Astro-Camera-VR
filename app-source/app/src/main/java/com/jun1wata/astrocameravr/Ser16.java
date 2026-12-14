package com.jun1wata.astrocameravr;

import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.nio.channels.FileChannel;
import java.util.concurrent.*;
import java.time.Instant;
import java.util.TimeZone;

/** Single camera producer, bounded pool, single disk consumer. */
final class Ser16 {
    private record Packet(ByteBuffer pixels, long utc) {}
    private final ArrayBlockingQueue<ByteBuffer> free = new ArrayBlockingQueue<>(3);
    private final ArrayBlockingQueue<Packet> ready = new ArrayBlockingQueue<>(3);
    interface Target {
        FileChannel create(String name) throws IOException;
        long space();
        void complete(String name) throws IOException;
        default String reserveStem(String stem) throws IOException { return stem; }
        default void metadata(String filename, byte[] utf8) throws IOException { throw new IOException("Settings target"); }
    }
    private final Target target;
    static void writeAll(FileChannel out, byte[] bytes) throws IOException {
        ByteBuffer data = ByteBuffer.wrap(bytes);
        while (data.hasRemaining()) if (out.write(data) <= 0) throw new IOException("SSD write");
    }
    private final String prefix;
    private final Flat16.Applier flatApplier;
    private final SerRecordingInfo recordingInfo;
    private volatile int repeats;
    volatile boolean settingsFailed;
    volatile boolean serSaved;
    private final int width, height, color, bytes;
    final int bits;
    private final Thread thread;
    private static final int CHUNK = 8192;
    private final java.util.ArrayList<long[]> times = new java.util.ArrayList<>();
    private volatile boolean closing;
    volatile String error = "";
    volatile int written;
    int dropped;
    private int count;
    private FileChannel file;

    Ser16(File directory, int width, int height, int color) throws IOException {
        this(new Target() {
            Path partial;
            public FileChannel create(String name) throws IOException {
                partial = directory.toPath().resolve(name);
                return FileChannel.open(partial, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            }
            public void complete(String name) throws IOException {
                if (name == null) Files.delete(partial);
                else Files.move(partial, directory.toPath().resolve(name));
            }
            public long space() { return directory.getUsableSpace(); }
        }, width, height, color);
    }

    Ser16(Target target, int width, int height, int color) throws IOException {
        this(target, width, height, color, null);
    }

    Ser16(Target target, int width, int height, int color, Flat16 flat) throws IOException {
        this(target, width, height, color, flat, null);
    }

    Ser16(Target target, int width, int height, int color, Flat16 flat, SerRecordingInfo info) throws IOException {
        this(target, width, height, color, flat, info, 16);
    }

    Ser16(Target target, int width, int height, int color, Flat16 flat, SerRecordingInfo info, int bits) throws IOException {
        if (bits != 8 && bits != 16) throw new IllegalArgumentException("SER pixel depth");
        this.bits = bits;
        recordingInfo = info;
        prefix = info == null ? "AVR_" + System.currentTimeMillis() + (flat == null ? "" : "_flat")
                : target.reserveStem(info.stem());
        flatApplier = flat == null ? null : flat.new Applier();
        this.target = target;
        this.width = width;
        this.height = height;
        this.color = color;
        bytes = Math.multiplyExact(Math.multiplyExact(width, height), bits / 8);
        if (target.space() < bytes + 67108864L) throw new IOException("SSD space");
        for (int i = 0; i < 3; i++) free.add(ByteBuffer.allocateDirect(bytes));
        open();
        thread = new Thread(this::writeLoop, "SER16-SSD");
        thread.start();
    }

    void settingsChanged(Instant when, long acquired, SerRecordingInfo.Settings settings) {
        if (recordingInfo != null) recordingInfo.observe(when, acquired, settings);
    }

    void repeats(int count) { repeats = count; }
    String filename() { return prefix + ".ser"; }

    private void open() throws IOException {
        file = target.create(prefix + ".ser.part");
        count = 0;
    }

    void offer(ByteBuffer source, Instant acquired) {
        if (closing || !error.isEmpty()) return;
        ByteBuffer slot = free.poll();
        if (slot == null) { dropped++; return; }
        ByteBuffer input = source.duplicate();
        input.clear().limit(bytes);
        slot.clear();
        slot.put(input);
        slot.flip();
        ready.add(new Packet(slot, 621355968000000000L + acquired.getEpochSecond()*10000000L
                + acquired.getNano()/100));
    }

    private void writeLoop() {
        try {
            while (!closing || !ready.isEmpty()) {
                Packet p = ready.poll(50, TimeUnit.MILLISECONDS);
                if (p == null) continue;
                if (count == Integer.MAX_VALUE) throw new IOException("SER frame limit");
                if (count % CHUNK == 0) times.add(new long[CHUNK]);
                if (count % 16 == 0 && target.space() < bytes*16L + 16777216L)
                    throw new IOException("SSD space");
                if (count == 0) {
                    long utc = p.utc();
                    long local = utc + TimeZone.getDefault().getOffset((utc-621355968000000000L)/10000)*10000L;
                    ByteBuffer h = ByteBuffer.allocate(178).order(ByteOrder.LITTLE_ENDIAN);
                    h.put("LUCAM-RECORDER".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                    h.putInt(0).putInt(color).putInt(0).putInt(width).putInt(height).putInt(bits).putInt(0);
                    h.position(162);
                    h.putLong(local).putLong(utc);
                    writeAll(file, h.array());
                }
                if (flatApplier != null) flatApplier.apply(p.pixels(), bits);
                while (p.pixels().hasRemaining())
                    if (file.write(p.pixels()) <= 0) throw new IOException("SSD write");
                times.get(count / CHUNK)[count % CHUNK] = p.utc();
                count++;
                free.add(p.pixels());
                written++;
            }
        } catch (Exception e) {
            error = e.toString();
        } finally {
            try { finish(); } catch (IOException | RuntimeException e) { error = e.toString(); }
        }
    }

    private void finish() throws IOException {
        if (file == null) return;
        try (FileChannel out = file) {
            file = null;
            if (count > 0) {
                out.truncate(178L + (long)count*bytes);
                out.position(out.size());
                ByteBuffer trailer = ByteBuffer.allocate(CHUNK*8).order(ByteOrder.LITTLE_ENDIAN);
                int remaining = count;
                for (long[] block : times) {
                    int n = Math.min(remaining, CHUNK);
                    trailer.clear();
                    for (int i=0; i<n; i++) trailer.putLong(block[i]);
                    trailer.flip();
                    while (trailer.hasRemaining()) if (out.write(trailer) <= 0) throw new IOException("SSD trailer");
                    remaining -= n;
                }
                out.position(38);
                writeAll(out, ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(count).array());
                out.force(true);
            }
        }
        target.complete(count == 0 ? null : filename());
        serSaved = count > 0;
        if (serSaved && recordingInfo != null) {
            long first = times.get(0)[0];
            int finalIndex = count - 1;
            long last = times.get(finalIndex / CHUNK)[finalIndex % CHUNK];
            try {
                byte[] text = recordingInfo.format(width, height, color, count, dropped, repeats,
                        first, last, !error.isEmpty(), bits).getBytes(java.nio.charset.StandardCharsets.UTF_8);
                target.metadata(prefix + ".CameraSettings.txt", text);
            } catch (IOException | RuntimeException e) {
                settingsFailed = true;
            }
        }
    }

    boolean writerRunning() { return thread.isAlive(); }

    String stop() {
        closing = true;
        try { thread.join(4000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        return "SER" + bits + " " + written + " frames / drop " + dropped + " "
                + (thread.isAlive() ? "SSD finalizing" : error.isEmpty() ? (serSaved ? filename() : "no valid frames") : error);
    }
}
