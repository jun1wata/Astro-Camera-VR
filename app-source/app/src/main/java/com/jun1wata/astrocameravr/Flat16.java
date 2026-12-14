package com.jun1wata.astrocameravr;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.zip.CheckedInputStream;
import java.util.zip.CheckedOutputStream;
import java.util.zip.CRC32;
import java.nio.ByteOrder;
import java.nio.ShortBuffer;

/** Reusable calibration for raw 16-bit data. Never modifies camera or preview buffers. */
final class Flat16 {
    static final int FRAMES = 20;
    static final int MAX_PIXELS = 8_500_000;
    private static final int Q = 16384;
    // QHY585 RAW16 reaches 65520. Start rejecting near the top, not only at 65535.
    private static final int NEAR_CLIP = 64224;
    enum Problem { FLAT_DIM, FLAT_CLIPPED, FLAT_UNEVEN, LIGHT_CHANGED }
    static final class Rejected extends Exception {
        final Problem problem;
        Rejected(Problem problem) { super(problem.name()); this.problem = problem; }
    }
    // Geometry and sampling only. Exposure, gain and offset do not affect compatibility.
    record Key(int w, int h, int x, int y, int binX, int binY, int readMode, int pattern) {}
    private final Key key;
    private final char[] factors;
    private Flat16(Key key, char[] factors) {
        this.key = key;
        this.factors = factors;
    }
    boolean matches(Key other) { return key.equals(other); }
    boolean matchesRoi(RoiChoices.Option option, int binX, int binY, int readMode) {
        return key.w() == option.size().width() && key.h() == option.size().height()
                && key.x() == option.x() && key.y() == option.y()
                && key.binX() == binX && key.binY() == binY && key.readMode() == readMode;
    }

    private static final int CACHE_MAGIC = 0x41564631; // AVF1
    record Cached(Flat16 master, String png) {}

    void save(OutputStream stream, String cameraId, String png) throws IOException {
        var crc = new CRC32();
        var out = new DataOutputStream(new CheckedOutputStream(stream, crc));
        out.writeInt(CACHE_MAGIC);
        out.writeUTF(cameraId);
        out.writeUTF(png);
        for (int field : new int[]{key.w(), key.h(), key.x(), key.y(), key.binX(),
                key.binY(), key.readMode(), key.pattern()}) out.writeInt(field);
        byte[] block = new byte[8192];
        for (int i = 0; i < factors.length;) {
            int points = Math.min(block.length / 2, factors.length - i);
            for (int p = 0; p < points * 2;) {
                int factor = factors[i++];
                block[p++] = (byte)(factor >>> 8);
                block[p++] = (byte)factor;
            }
            out.write(block, 0, points * 2);
        }
        out.writeInt((int)crc.getValue());
        out.flush();
    }

    static Cached load(InputStream stream, String cameraId) throws IOException {
        return load(stream,cameraId,MAX_PIXELS);
    }
    static Cached load(InputStream stream, String cameraId,int limit) throws IOException {
        var crc = new CRC32();
        var in = new DataInputStream(new CheckedInputStream(stream, crc));
        if (in.readInt() != CACHE_MAGIC) throw new IOException("flat cache format");
        if (cameraId.isEmpty() || !cameraId.equals(in.readUTF())) return null;
        String png = in.readUTF();
        var key = new Key(in.readInt(), in.readInt(), in.readInt(), in.readInt(), in.readInt(),
                in.readInt(), in.readInt(), in.readInt());
        long size = (long)key.w() * key.h();
        if (key.w() < 2 || key.h() < 2 || size > limit || key.x() < 0 || key.y() < 0
                || key.binX() <= 0 || key.binY() <= 0 || key.readMode() < 0
                || (key.pattern() != 0 && (key.pattern() < 8 || key.pattern() > 11)))
            throw new IOException("flat cache geometry");
        char[] factors = new char[(int)size];
        byte[] block = new byte[8192];
        for (int i = 0; i < factors.length;) {
            int points = Math.min(block.length / 2, factors.length - i);
            in.readFully(block, 0, points * 2);
            for (int p = 0; p < points * 2;) {
                int factor = ((block[p++] & 255) << 8) | (block[p++] & 255);
                if (factor == 0) throw new IOException("flat cache coefficient");
                factors[i++] = (char)factor;
            }
        }
        int calculated = (int)crc.getValue();
        if (in.readInt() != calculated || in.read() != -1) throw new IOException("flat cache checksum");
        return new Cached(new Flat16(key, factors), png);
    }

    static final class Stack {
        final Key key;
        private final int[] sum;
        private final short[] scratch;
        private final double[] referenceLight;
        private final int planes;
        int count;

        Stack(Key key) { this(key,MAX_PIXELS); }
        Stack(Key key,int limit) {
            int size = Math.multiplyExact(key.w(), key.h());
            if (key.w() < 2 || key.h() < 2 || size > limit) {
                throw new IllegalArgumentException("flat format");
            }
            this.key = key;
            sum = new int[size];
            scratch = new short[key.w()];
            planes = key.pattern() == 0 ? 1 : 4;
            referenceLight = new double[planes];
        }

        void add(ByteBuffer data) throws Rejected { add(data, 16); }

        void add(ByteBuffer data, int bits) throws Rejected {
            if (count >= FRAMES) throw new IllegalStateException("stack finished");
            ByteBuffer copy = data.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            copy.clear();
            ShortBuffer samples = copy.asShortBuffer();
            long[] light = new long[planes];
            int stride = key.w() * 2;
            int[] measured = new int[planes], clipped = new int[planes];
            // Step by 32 rows/columns, keep adjacent sites to sample all Bayer planes.
            for (int y = 0; y < key.h(); y += 32) {
                for (int x = 0; x < key.w(); x += 32) {
                    for (int k = 0; k < planes; k++) {
                        int ix = x + (k & 1), iy = y + (k >> 1);
                        if (ix >= key.w() || iy >= key.h()) continue;
                        int i = iy * (stride / 2) + ix;
                        int raw = bits == 8 ? (copy.get(i) & 255) * 257 : samples.get(i) & 65535;
                        measured[k]++;
                        if (raw >= NEAR_CLIP) clipped[k]++;
                        light[k] += raw;
                    }
                }
            }
            for (int k = 0; k < planes; k++) {
                double mean = (double)light[k] / measured[k];
                if (clipped[k] * 200 > measured[k] || mean > 52000) throw new Rejected(Problem.FLAT_CLIPPED);
                if (mean < 2500) throw new Rejected(Problem.FLAT_DIM);
                if (count != 0 && Math.abs(mean - referenceLight[k]) > Math.max(96, referenceLight[k] * .08))
                    throw new Rejected(Problem.LIGHT_CHANGED);
                if (count == 0) referenceLight[k] = mean;
            }
            for (int y = 0, i = 0; y < key.h(); y++) {
                if (bits == 16) samples.get(scratch);
                for (int x = 0; x < scratch.length; x++, i++)
                    sum[i] += bits == 8 ? (copy.get(i) & 255) * 257 : scratch[x] & 65535;
            }
            count++;
        }

        byte[] averageRaw() {
            return averageRaw(16);
        }

        byte[] averageRaw(int bits) {
            if (count != FRAMES) throw new IllegalStateException("stack unfinished");
            int bpp = bits / 8;
            byte[] bytes = new byte[Math.multiplyExact(sum.length, bpp)];
            for (int i = 0, j = 0; i < sum.length; i++, j += bpp) {
                int value = (sum[i] + FRAMES / 2) / FRAMES;
                bytes[j] = (byte)(bits == 8 ? (value + 128) / 257 : value);
                if (bits == 16) bytes[j + 1] = (byte)(value >>> 8);
            }
            return bytes;
        }

        Flat16 buildFlat() throws Rejected {
            if (count != FRAMES) throw new IllegalStateException("not a completed flat stack");
            long[] total = new long[planes];
            int[] valid = new int[planes];
            for (int y = 0, i = 0; y < key.h(); y++) {
                for (int x = 0; x < key.w(); x++, i++) {
                    int k = plane(x, y);
                    int raw = (sum[i] + FRAMES / 2) / FRAMES;
                    int signal = raw;
                    if (signal > 64 && raw < NEAR_CLIP) { total[k] += signal; valid[k]++; }
                }
            }
            double[] mean = new double[planes];
            for (int k = 0; k < planes; k++) {
                if (valid[k] == 0) throw new Rejected(Problem.FLAT_DIM);
                mean[k] = (double)total[k] / valid[k];
            }
            char[] coefficients = new char[sum.length];
            int unusable = 0;
            for (int y = 0, i = 0; y < key.h(); y++) {
                for (int x = 0; x < key.w(); x++, i++) {
                    int raw = (sum[i] + FRAMES / 2) / FRAMES;
                    int signal = raw;
                    double max = mean[plane(x, y)];
                    if (signal < Math.max(64, max * .25) || raw >= NEAR_CLIP) {
                        unusable++;
                        coefficients[i] = Q; // Isolated bad sites stay unchanged.
                    } else {
                        coefficients[i] = (char)Math.min(65535, Math.round(Q * max / signal));
                    }
                }
            }
            if (unusable * 200L > sum.length) throw new Rejected(Problem.FLAT_UNEVEN);
            return new Flat16(key, coefficients);
        }

        private int plane(int x, int y) { return planes == 1 ? 0 : ((y & 1) << 1) | (x & 1); }
    }

    /** Consumer-owned scratch arrays avoid per-frame allocations proportional to the ROI. */
    int sample8(int index,int value){return Applier.corrected(value,factors[index],255);}
    int sample16(int index,int value){return Applier.corrected(value,factors[index],65535);}
    final class Applier {
        private final short[] line = new short[key.w()];
        private byte[] displayLine;
        private static int corrected(int sample, int factor, int max) {
            int result = (sample >>> 14) * factor + (((sample & 16383) * factor + 8192) >>> 14);
            return Math.min(max, result);
        }
        void display8(ByteBuffer source, ByteBuffer target) {
            ByteBuffer in = source.duplicate();
            in.clear();
            target.clear();
            if (displayLine == null) displayLine = new byte[key.w()];
            for (int y = 0, i = 0; y < key.h(); y++) {
                in.get(displayLine);
                for (int x = 0; x < displayLine.length; x++, i++)
                    displayLine[x] = (byte)corrected(displayLine[x] & 255, factors[i], 255);
                target.put(displayLine);
            }
            target.flip();
        }
        void display16(ByteBuffer source, ByteBuffer target, int shift) {
            ByteBuffer copy = source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
            copy.clear();
            ShortBuffer in = copy.asShortBuffer();
            target.clear();
            if (displayLine == null) displayLine = new byte[key.w()];
            for (int y = 0, i = 0; y < key.h(); y++) {
                in.get(line);
                for (int x = 0; x < line.length; x++, i++)
                    displayLine[x] = (byte)Math.min(255, corrected(line[x] & 65535, factors[i], 65535) >>> shift);
                target.put(displayLine);
            }
            target.flip();
        }
        void apply(ByteBuffer pixels) { apply(pixels, 16); }
        void apply(ByteBuffer pixels, int bits) {
            if (bits == 8) {
                ByteBuffer bytes = pixels.duplicate();
                int start = bytes.position();
                for (int i = 0; i < factors.length; i++) bytes.put(start + i, (byte)sample8(i, bytes.get(start + i) & 255));
                return;
            }
            ShortBuffer input = pixels.duplicate().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer();
            ShortBuffer output = input.duplicate();
            for (int y = 0, i = 0; y < key.h(); y++) {
                input.get(line);
                for (int x = 0; x < line.length; x++, i++) {
                    int sample = line[x] & 65535;
                    line[x] = (short)corrected(sample, factors[i], 65535);
                }
                output.put(line);
            }
        }
    }
}