package com.jun1wata.astrocameravr;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.CRC32;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;

/** Reads the grayscale and RGB(A) PNG variants produced by the app's save paths. */
final class SavedPng {
    private static final int IHDR = 0x49484452, IDAT = 0x49444154, IEND = 0x49454e44;
    record Header(int width, int height, int bits, int type, int components) {}
    record Pixels(Header header, int channels, byte[] samples) {}

    static Header header(Path file) throws IOException {
        try (var in = input(file)) { return header(in); }
    }

    static Pixels read(Path file, boolean legacyBayerRgba) throws IOException {
        try (var in = input(file)) {
            Header h = header(in);
            int bytes = h.bits() / 8, step = bytes * h.components(), stride = h.width() * step;
            boolean grayRgba = legacyBayerRgba && h.type() == 6;
            int channels = grayRgba ? 1 : channels(h);
            byte[] samples = new byte[h.width() * h.height() * channels * bytes];
            byte[] previous = new byte[stride], row = new byte[stride];
            int at = 0;
            var chunks = new Chunks(in);
            var inflater = new Inflater();
            try (var filtered = new DataInputStream(new InflaterInputStream(chunks, inflater))) {
                for (int y = 0; y < h.height(); y++) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
                    int filter = filtered.readUnsignedByte();
                    filtered.readFully(row);
                    unfilter(row, previous, step, filter);
                    for (int x = 0; x < stride; x += step) {
                        if (bytes == 2) {
                            for (int c = 0; c < channels; c++) {
                                int sample = x + c * 2;
                                samples[at++] = row[sample + 1]; // Read samples in host-independent little-endian order.
                                samples[at++] = row[sample];
                            }
                        } else if (channels == 1) {
                            if (grayRgba && (row[x] != row[x + 1] || row[x] != row[x + 2])) {
                                byte[] rgb = new byte[h.width() * h.height() * 3];
                                for (int i = 0; i < at; i++) {
                                    rgb[i * 3] = rgb[i * 3 + 1] = rgb[i * 3 + 2] = samples[i];
                                }
                                samples = rgb;
                                at *= 3;
                                channels = 3;
                                grayRgba = false;
                                System.arraycopy(row, x, samples, at, 3);
                                at += 3;
                            } else {
                                samples[at++] = row[x];
                            }
                        } else {
                            System.arraycopy(row, x, samples, at, 3);
                            at += 3;
                        }
                    }
                    byte[] swap = previous;
                    previous = row;
                    row = swap;
                }
                if (filtered.read() != -1 || inflater.getRemaining() != 0) throw new IOException("PNG has excess pixel data");
                chunks.finish();
            } finally {
                inflater.end();
            }
            return new Pixels(h, channels, samples);
        }
    }

    private static DataInputStream input(Path file) throws IOException {
        return new DataInputStream(new BufferedInputStream(Files.newInputStream(file)));
    }

    private static Header header(DataInputStream in) throws IOException {
        if (in.readLong() != 0x89504e470d0a1a0aL || in.readInt() != 13 || in.readInt() != IHDR) {
            throw new IOException("Invalid PNG signature or IHDR");
        }
        byte[] data = new byte[13];
        in.readFully(data);
        CRC32 crc = crc(IHDR);
        crc.update(data);
        if (in.readInt() != (int) crc.getValue()) throw new IOException("PNG header CRC");
        var fields = java.nio.ByteBuffer.wrap(data);
        int width = fields.getInt(), height = fields.getInt(), bits = fields.get() & 255, type = fields.get() & 255;
        int components = switch (type) { case 0 -> 1; case 2 -> 3; case 4 -> 2; case 6 -> 4; default -> 0; };
        if (!SavedFrames.dimensions(width, height) || components == 0
                || (bits != 8 && !(bits == 16 && (type == 0 || type == PngEncoder.RGB)))
                || fields.get() != 0 || fields.get() != 0 || fields.get() != 0 || (long) width * components * (bits / 8) > 65536) {
            throw new IOException("Unsupported PNG format");
        }
        return new Header(width, height, bits, type, components);
    }

    static int channels(Header h) { return h.type() == 0 || h.type() == 4 ? 1 : 3; }

    private static void unfilter(byte[] row, byte[] prev, int stride, int filter) throws IOException {
        if (filter > 4) throw new IOException("PNG filter");
        if (filter == 0) return;
        for (int i = 0; i < row.length; i++) {
            int a = i >= stride ? row[i - stride] & 255 : 0;
            int b = prev[i] & 255;
            int c = i >= stride ? prev[i - stride] & 255 : 0;
            int predictor = switch (filter) {
                case 1 -> a;
                case 2 -> b;
                case 3 -> (a + b) / 2;
                default -> paeth(a, b, c);
            };
            row[i] = (byte) (row[i] + predictor);
        }
    }

    private static int paeth(int a, int b, int c) {
        int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
        return pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
    }

    private static CRC32 crc(int type) {
        var crc = new CRC32();
        for (int shift = 24; shift >= 0; shift -= 8) crc.update(type >>> shift);
        return crc;
    }

    private static final class Chunks extends InputStream {
        private final DataInputStream source;
        private int length, type;
        private CRC32 crc;

        Chunks(DataInputStream source) throws IOException {
            this.source = source;
            next();
            while (type != IDAT) {
                if (type == IEND) throw new IOException("No PNG pixels");
                ancillary();
            }
        }

        private void next() throws IOException {
            length = source.readInt();
            type = source.readInt();
            if (length < 0 || length > SavedFrames.MAX_FILE_BYTES) throw new IOException("PNG chunk limit");
            crc = crc(type);
        }

        private void endChunk() throws IOException {
            if (source.readInt() != (int) crc.getValue()) throw new IOException("PNG chunk CRC");
        }

        @Override public int read() throws IOException {
            byte[] single = new byte[1];
            return read(single, 0, 1) < 0 ? -1 : single[0] & 255;
        }

        @Override public int read(byte[] data, int offset, int size) throws IOException {
            if (size == 0) return 0;
            while (type == IDAT && length == 0) {
                endChunk();
                next();
            }
            if (type != IDAT) return -1;
            return readChunk(data, offset, Math.min(size, length));
        }

        private int readChunk(byte[] data, int offset, int size) throws IOException {
            int got = source.read(data, offset, size);
            if (got < 0) throw new EOFException("PNG chunk truncated");
            crc.update(data, offset, got);
            length -= got;
            return got;
        }

        private void ancillary() throws IOException {
            if ((type & 0x20000000) == 0) throw new IOException("Unsupported PNG critical chunk");
            byte[] data = new byte[8192];
            while (length != 0) readChunk(data, 0, Math.min(length, data.length));
            endChunk();
            next();
        }

        void finish() throws IOException {
            if (read() != -1) throw new IOException("Trailing compressed pixel data");
            while (type != IEND) ancillary();
            if (length != 0) throw new IOException("Invalid PNG end");
            endChunk();
            if (source.read() != -1) throw new IOException("Data after PNG end");
        }
    }

    private SavedPng() {}
}
