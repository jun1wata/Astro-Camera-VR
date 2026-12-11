package com.jun1wata.astrocameravr;

final class PreviewGamma {
    static final int MIN = 20, DEFAULT = 100, MAX = 300;
    static final int BRIGHTNESS_MIN = -128, BRIGHTNESS_MAX = 128;
    static final int CONTRAST_MIN = 10, CONTRAST_DEFAULT = 100, CONTRAST_MAX = 400, CONTRAST_STEP = 5;
    private final int[] lut = new int[256];
    private Settings settings;

    record Settings(int brightness, int contrast, int gamma) {
        static final Settings DEFAULTS = new Settings(0, CONTRAST_DEFAULT, DEFAULT);

        boolean valid() {
            return brightness >= BRIGHTNESS_MIN && brightness <= BRIGHTNESS_MAX
                    && contrast >= CONTRAST_MIN && contrast <= CONTRAST_MAX && contrast % CONTRAST_STEP == 0
                    && gamma >= MIN && gamma <= MAX;
        }

        int sample(double input, double exponent) {
            double corrected = input;
            if (brightness != 0 || contrast != CONTRAST_DEFAULT) {
                corrected = (contrast / 100.0) * (input - 127.5) + 127.5 + brightness;
                corrected = Math.max(0.0, Math.min(255.0, corrected));
            }
            return (int) Math.round(255.0 * Math.pow(corrected / 255.0, exponent));
        }
    }

    PreviewGamma() {
        update(Settings.DEFAULTS);
    }

    boolean update(int hundredths) {
        return update(new Settings(settings.brightness(), settings.contrast(), hundredths));
    }

    boolean update(Settings next) {
        if (!next.valid()) throw new IllegalArgumentException("Preview tone out of range");
        if (next.equals(settings)) return false;
        settings = next;
        boolean identity = Settings.DEFAULTS.equals(next);
        double exponent = 100.0 / next.gamma();
        for (int i = 0; i < lut.length; i++) {
            lut[i] = identity ? i : next.sample(i, exponent);
        }
        return true;
    }

    int setting() { return settings.gamma(); }
    Settings settings() { return settings; }
    int[] lut() { return lut; }
}
