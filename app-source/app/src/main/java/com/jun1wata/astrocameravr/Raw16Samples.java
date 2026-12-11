package com.jun1wata.astrocameravr;

/** Unsigned samples from a transfer whose byte layout is established by the camera policy. */
final class Raw16Samples {
    static boolean available(boolean littleEndianLayoutKnown, boolean sdkSupports16, boolean baseline,
                             boolean trialPassed, boolean monochrome) {
        return littleEndianLayoutKnown && sdkSupports16 && (baseline || (trialPassed && monochrome));
    }

    static int littleEndian(byte[] bytes, int offset) {
        return (bytes[offset] & 0xff) | ((bytes[offset + 1] & 0xff) << 8);
    }

    static byte[] displayPlane(byte[] bytes) {
        if ((bytes.length & 1) != 0) throw new IllegalArgumentException("Incomplete RAW16 sample");
        byte[] out = new byte[bytes.length / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) (littleEndian(bytes, i * 2) >>> 8);
        return out;
    }

    private Raw16Samples() {}
}
