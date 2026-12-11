package com.jun1wata.astrocameravr;

import java.util.Locale;

final class FixedRgbPreview {
    // The preceding 64/R, 64/G, 64/B candidate divided by its largest value, 64/43.
    static final double RED = 43.0 / 82, GREEN = 43.0 / 107, BLUE = 1.0;
    static final int LUT_LENGTH = 3 * 256;
    static final String COEFFICIENTS = String.format(Locale.ROOT, "%.9f,%.9f,%.9f", RED, GREEN, BLUE);

    private FixedRgbPreview() {}

    static void compose(int gammaHundredths, int[] output) {
        compose(new PreviewGamma.Settings(0, PreviewGamma.CONTRAST_DEFAULT, gammaHundredths), output);
    }

    static void compose(PreviewGamma.Settings settings, int[] output) {
        double exponent = 100.0 / settings.gamma();
        fill(output, 0, RED, exponent, settings);
        fill(output, 256, GREEN, exponent, settings);
        fill(output, 512, BLUE, exponent, settings);
    }

    private static void fill(int[] output, int offset, double gain, double exponent, PreviewGamma.Settings settings) {
        for (int input = 0; input < 256; input++) {
            output[offset + input] = settings.sample(input * gain, exponent);
        }
    }
}
