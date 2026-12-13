package com.jun1wata.astrocameravr;

/** QHY SDK Image Data Structure: RAW16/MONO16 is one little-endian unsigned sample per pixel. */
final class Raw16Samples {
    static boolean available(boolean baselineLayoutKnown, boolean sdkSupports16, boolean baseline,
                             boolean trialPassed, boolean confirmedSensorLayout) {
        return sdkSupports16 && (baseline ? baselineLayoutKnown : trialPassed && confirmedSensorLayout);
    }

    static boolean trialLayoutUnchanged(boolean monochrome, BayerDetection.Pattern sensorBayer,
                                         int colorFlag, int bayerFlag) {
        // QHYCCD_MONO=3, QHYCCD_COLOR=4. Do not infer a phase from display mode or the model name.
        return monochrome ? colorFlag == 3
                : colorFlag == 4 && sensorBayer != null && sensorBayer == BayerDetection.Pattern.fromSdk(bayerFlag);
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
