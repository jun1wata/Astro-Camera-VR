package com.jun1wata.astrocameravr;

import java.util.List;

final class CapturePreferences {
    enum Control {
        EXPOSURE("exposure", 20_000, 900_000_000),
        GAIN("gain", 20, Double.MAX_VALUE),
        OFFSET("offset", 20, Double.MAX_VALUE);

        final String key;
        final double initial, max;

        Control(String key, double initial, double max) {
            this.key = key;
            this.initial = initial;
            this.max = max;
        }

        boolean valid(double value) {
            return Double.isFinite(value) && value >= 0 && value <= max;
        }

        double read(String text, double fallback) {
            if (text != null) {
                try {
                    double value = Double.parseDouble(text);
                    if (valid(value)) return value;
                } catch (NumberFormatException ignored) { }
            }
            return fallback;
        }
    }

    static RoiChoices.Size roi(int width, int height) {
        return width > 0 && height > 0 ? new RoiChoices.Size(width, height) : null;
    }

    static RoiChoices.Size chooseRoi(List<RoiChoices.Option> options, RoiChoices.Size saved,
                                     RoiChoices.Size fallback) {
        if (saved != null && options.stream().anyMatch(option -> option.size().equals(saved))) return saved;
        return RoiChoices.initial(options, fallback);
    }

    private CapturePreferences() {}
}