package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.util.zip.CRC32;

final class FrameDiagnostics {
    static long crc32(ByteBuffer frame, int size) {
        CRC32 crc = new CRC32();
        ByteBuffer pixels = frame.duplicate();
        pixels.position(0);
        pixels.limit(size);
        crc.update(pixels);
        return crc.getValue();
    }

    // QHY Basic_Live uses BGR for color. RAW8 keeps each Bayer sample as gray.
    static int argb(int b, int g, int r) {
        return 0xff000000 | (r & 255) << 16 | (g & 255) << 8 | (b & 255);
    }

    private FrameDiagnostics() {}
}
