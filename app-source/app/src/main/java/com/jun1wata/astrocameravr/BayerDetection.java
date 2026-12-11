package com.jun1wata.astrocameravr;

record BayerDetection(String model, int sdkReturn, Pattern sensor, Pattern output, Source source) {
    enum Source { SDK, MODEL_TABLE, UNKNOWN }
    enum Basis { SENSOR, OUTPUT }
    record VerifiedGeometry(Basis basis, boolean mirrorX, boolean mirrorY, int readMode, int bin) {}
    private static final VerifiedGeometry BASELINE = new VerifiedGeometry(Basis.SENSOR, false, false, 0, 1);

    enum Pattern {
        // Ordinals are the existing preview_pipeline.hpp Bayer enum.
        RGGB(0, 0), BGGR(1, 1), GRBG(1, 0), GBRG(0, 1);

        final int redX;
        final int redY;

        Pattern(int redX, int redY) {
            this.redX = redX;
            this.redY = redY;
        }

        static Pattern fromSdk(int value) {
            // qhyccdstruct.h BAYER_ID and SDK manual CAM_COLOR result.
            return switch (value) {
                case 1 -> GBRG;
                case 2 -> GRBG;
                case 3 -> BGGR;
                case 4 -> RGGB;
                default -> null;
            };
        }

        Pattern shifted(int x, int y) {
            int red = (redX ^ (x & 1)) + 2 * (redY ^ (y & 1));
            return switch (red) {
                case 0 -> RGGB;
                case 1 -> GRBG;
                case 2 -> GBRG;
                default -> BGGR;
            };
        }
    }

    static BayerDetection detect(String model, int sdkReturn, int[] effective,
                                 int roiX, int roiY, int width, int height) {
        boolean baseline = knownModel(model);
        return detect(model, sdkReturn, effective, roiX, roiY, width, height, 0, 1,
                baseline ? BASELINE : null, baseline);
    }

    static BayerDetection detect(String model, int sdkReturn, int[] effective, int roiX, int roiY,
                                 int width, int height, int readMode, int bin, VerifiedGeometry evidence,
                                 boolean baselineFallback) {
        Pattern sdk = Pattern.fromSdk(sdkReturn);
        Pattern sensor = sdk != null ? sdk : baselineFallback && knownModel(model) ? Pattern.RGGB : null;
        Source source = sdk != null ? Source.SDK : sensor != null ? Source.MODEL_TABLE : Source.UNKNOWN;
        // This geometry was checked for the bundled 585C SDK path. Its ROI origin is in
        // full-frame coordinates. The effective rectangle is a bounds check, not another offset.
        boolean withinEffective = effective != null && effective.length == 4 && width > 0 && height > 0
                && roiX >= effective[0] && roiY >= effective[1]
                && (long) roiX + width <= (long) effective[0] + effective[2]
                && (long) roiY + height <= (long) effective[1] + effective[3];
        Pattern output = evidence != null && evidence.readMode() == readMode && evidence.bin() == bin
                && withinEffective && sensor != null
                ? toOutput(sensor, evidence.basis(), roiX, roiY, width, height, evidence.mirrorX(), evidence.mirrorY()) : null;
        return new BayerDetection(model == null || model.isEmpty() ? "UNKNOWN" : model, sdkReturn, sensor, output, source);
    }

    static boolean knownModel(String model) {
        return "QHY5III585C".equalsIgnoreCase(model);
    }

    static Pattern toOutput(Pattern pattern, Basis basis, int roiX, int roiY,
                            int width, int height, boolean mirrorX, boolean mirrorY) {
        if (basis == Basis.OUTPUT) return pattern;
        return pattern.shifted(roiX + (mirrorX ? width - 1 : 0), roiY + (mirrorY ? height - 1 : 0));
    }

    boolean success() { return output != null; }
    boolean usedFallback() { return source == Source.MODEL_TABLE; }
    String sdkQuery() { return Pattern.fromSdk(sdkReturn) == null ? "unavailable" : "success"; }
    String sensorName() { return sensor == null ? "UNKNOWN" : sensor.name(); }
    String outputName() { return output == null ? "UNKNOWN" : output.name(); }
}
