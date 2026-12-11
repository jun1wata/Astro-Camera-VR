package com.jun1wata.astrocameravr;

import java.util.Arrays;

public final class FixedRgbPreviewSelfTest {
    public static void main(String[] args) {
        check(FixedRgbPreview.COEFFICIENTS.equals("0.524390244,0.401869159,1.000000000"), "requested coefficients");
        double[] gains = {FixedRgbPreview.RED, FixedRgbPreview.GREEN, FixedRgbPreview.BLUE};
        double[] preceding = {64.0 / 82, 64.0 / 107, 64.0 / 43};
        int[] combined = new int[FixedRgbPreview.LUT_LENGTH];
        PreviewGamma gammaOnly = new PreviewGamma();
        FixedRgbPreview.compose(100, combined);
        int[] atIdentityGamma = combined.clone();
        check(combined[82] == 43 && combined[256 + 107] == 43 && combined[512 + 43] == 43, "reference medians");
        int count = 0;
        for (int c = 0; c < gains.length; c++) {
            check(Math.abs(gains[c] - preceding[c] / preceding[2]) < 1e-15, "same relative RGB balance");
            for (int input = 0; input < 256; input++) {
                int corrected = atIdentityGamma[256 * c + input];
                check(corrected <= input && (input == 255 || corrected < 255), "no new RGB saturation");
            }
        }
        for (int setting = PreviewGamma.MIN; setting <= PreviewGamma.MAX; setting++) {
            gammaOnly.update(setting);
            FixedRgbPreview.compose(setting, combined);
            for (int c = 0; c < gains.length; c++) {
                int previous = -1;
                for (int input = 0; input < 256; input++) {
                    int actual = combined[256 * c + input];
                    double continuous = Math.pow(input / 255.0 * gains[c], 100.0 / setting) * 255;
                    check(actual == Math.round(continuous), "single rounding");
                    check(actual >= previous && actual <= gammaOnly.lut()[input], "monotonic and no RGB-added saturation");
                    if (c == 2) check(actual == gammaOnly.lut()[input], "unity channel matches existing Gamma");
                    previous = actual;
                    count++;
                }
            }
        }
        FixedRgbPreview.compose(200, combined);
        check(combined[1] == 12 && combined[256 + 1] == 10, "preserve fractional RGB before Gamma");
        FixedRgbPreview.compose(100, combined);
        check(Arrays.equals(combined, atIdentityGamma), "same Gamma recreates identical LUT");
        System.out.println("FixedRgbPreview: 768 RGB inputs and " + count
                + " combined values PASS; unity channel preserves existing Gamma; no intermediate rounding.");
    }

    private static void check(boolean passed, String label) {
        if (!passed) throw new AssertionError(label);
    }
}
