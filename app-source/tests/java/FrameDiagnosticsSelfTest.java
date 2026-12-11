package com.jun1wata.astrocameravr;

import java.nio.ByteBuffer;
import java.util.Arrays;

public final class FrameDiagnosticsSelfTest {
    public static void main(String[] args) {
        byte[] raw = {0, 64, (byte) 128, (byte) 255, 99};
        ByteBuffer direct = ByteBuffer.allocateDirect(raw.length);
        direct.put(raw);
        for (ByteBuffer input : new ByteBuffer[]{direct, direct.asReadOnlyBuffer(), ByteBuffer.wrap(raw)}) {
            input.position(2);
            if (FrameDiagnostics.crc32(input, 4) != 0x475f251aL) throw new AssertionError("CRC32 payload");
            if (input.position() != 2 || input.limit() != 5) throw new AssertionError("CRC32 cursor");
            byte[] actual = new byte[5];
            input.duplicate().position(0).get(actual);
            if (!Arrays.equals(raw, actual)) throw new AssertionError("CRC32 mutated RAW data");
        }
        if (FrameDiagnostics.argb((byte) 128, (byte) 128, (byte) 128) != 0xff808080
                || FrameDiagnostics.argb(0x11, 0x22, 0x33) != 0xff332211) {
            throw new AssertionError("Grayscale or BGR mapping");
        }
        System.out.println("FrameDiagnostics: preserved RAW CRC32 payload, untouched cursor and RAW, grayscale/BGR PASS");
    }
}
