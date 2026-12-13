package com.jun1wata.astrocameravr;

import java.util.Arrays;

public final class Raw16SamplesSelfTest {
    public static void main(String[] args) {
        int[] values = {0, 1, 255, 256, 4095, 16383, 65535};
        byte[] bytes = new byte[values.length * 2];
        for (int i = 0; i < values.length; i++) {
            bytes[2 * i] = (byte) values[i];
            bytes[2 * i + 1] = (byte) (values[i] >>> 8);
            assert Raw16Samples.littleEndian(bytes, 2 * i) == values[i];
        }
        byte[] original = bytes.clone();
        byte[] preview = Raw16Samples.displayPlane(bytes);
        for (int i = 0; i < values.length; i++) assert (preview[i] & 255) == (values[i] >>> 8);
        assert Arrays.equals(original, bytes);
        try {
            Raw16Samples.displayPlane(new byte[3]);
            throw new AssertionError("Accepted partial sample");
        } catch (IllegalArgumentException expected) { }
        assert Raw16Samples.available(true, true, true, false, false);
        assert Raw16Samples.available(true, true, false, true, true);
        assert Raw16Samples.available(false, true, false, true, true);
        assert !Raw16Samples.available(false, true, true, false, true);
        assert !Raw16Samples.available(false, true, false, true, false);
        assert !Raw16Samples.available(true, false, false, true, true);
        assert !Raw16Samples.available(true, true, false, false, true);
        assert Raw16Samples.trialLayoutUnchanged(true, null, 3, 0);
        assert !Raw16Samples.trialLayoutUnchanged(true, null, 4, 4);
        assert Raw16Samples.trialLayoutUnchanged(false, BayerDetection.Pattern.RGGB, 4, 4);
        assert !Raw16Samples.trialLayoutUnchanged(false, BayerDetection.Pattern.RGGB, 4, 3);
        assert !Raw16Samples.trialLayoutUnchanged(false, BayerDetection.Pattern.RGGB, 4, -1);
        assert !Raw16Samples.trialLayoutUnchanged(false, null, 4, 4);
        System.out.println("RAW16 byte layout, evidence gate and immutable display conversion PASS");
    }
}
