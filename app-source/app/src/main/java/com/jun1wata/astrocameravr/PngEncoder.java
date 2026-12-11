package com.jun1wata.astrocameravr;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;
import java.util.zip.DeflaterOutputStream;

final class PngEncoder {
    static final int GRAY = 0, RGB = 2;
    private static final int IDAT_BYTES = 32768;
    private static final int DEFLATE_BUFFER_BYTES = 512;

    static long workspaceBytes(int width, int bits, int channels) {
        return 1L + (long) width * channels * (bits / 8) + IDAT_BYTES + DEFLATE_BUFFER_BYTES;
    }

    static long write(OutputStream target, StillRgb rgb) throws IOException {
        long started = System.nanoTime();
        var out = new DataOutputStream(target);
        out.writeLong(0x89504e470d0a1a0aL);
        var header = new ByteArrayOutputStream(13);
        var fields = new DataOutputStream(header);
        fields.writeInt(rgb.width());
        fields.writeInt(rgb.height());
        fields.write(new byte[]{(byte) rgb.bits(), (byte) rgb.pngType(), 0, 0, 0});
        chunk(out, "IHDR", header.toByteArray(), 13);

        var blocks = new Idat(out);
        try (var compressed = new DeflaterOutputStream(blocks)) {
            byte[] scanline = new byte[Math.addExact(1, Math.multiplyExact(rgb.width(), rgb.channels() * (rgb.bits() / 8)))];
            for (int y = 0; y < rgb.height(); y++) {
                rgb.writeScanline(y, scanline); // Filter 0, R/G/B samples in network byte order.
                compressed.write(scanline);
            }
        }
        chunk(out, "IEND", new byte[0], 0);
        return System.nanoTime() - started - rgb.debayerNanos() - rgb.correctionNanos();
    }

    private static void chunk(DataOutputStream out, String type, byte[] data, int length) throws IOException {
        byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        var crc = new CRC32();
        crc.update(name);
        crc.update(data, 0, length);
        out.writeInt(length);
        out.write(name);
        out.write(data, 0, length);
        out.writeInt((int) crc.getValue());
    }

    private static final class Idat extends OutputStream {
        private final DataOutputStream out;
        private final byte[] block = new byte[IDAT_BYTES];
        private int used;

        Idat(DataOutputStream out) { this.out = out; }

        @Override public void write(int value) throws IOException {
            block[used++] = (byte) value;
            if (used == block.length) flushBlock();
        }

        @Override public void write(byte[] data, int offset, int length) throws IOException {
            while (length > 0) {
                int copied = Math.min(length, block.length - used);
                System.arraycopy(data, offset, block, used, copied);
                used += copied;
                offset += copied;
                length -= copied;
                if (used == block.length) flushBlock();
            }
        }

        @Override public void close() throws IOException { flushBlock(); }

        private void flushBlock() throws IOException {
            if (used == 0) return;
            chunk(out, "IDAT", block, used);
            used = 0;
        }
    }

    private PngEncoder() {}
}
