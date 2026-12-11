package com.jun1wata.astrocameravr;

import static com.jun1wata.astrocameravr.BayerDetection.Basis.OUTPUT;
import static com.jun1wata.astrocameravr.BayerDetection.Basis.SENSOR;
import static com.jun1wata.astrocameravr.BayerDetection.Pattern.*;
import static com.jun1wata.astrocameravr.BayerDetection.Source.*;

public final class BayerDetectionSelfTest {
    private static final String CAMERA = "QHY5III585C";
    private static final int[] EFFECTIVE = {0, 0, 3856, 2180};

    public static void main(String[] args) {
        BayerDetection.Pattern[] sdkPatterns = {GBRG, GRBG, BGGR, RGGB};
        for (int i = 0; i < sdkPatterns.length; i++) {
            BayerDetection result = detect(CAMERA, i + 1);
            check(result.sdkReturn() == i + 1 && result.sensor() == sdkPatterns[i]
                    && result.output() == sdkPatterns[i] && result.source() == SDK
                    && result.success() && !result.usedFallback(), "SDK enum " + (i + 1));
        }
        for (int code : new int[]{-1001, -2, -1, 0, 5}) {
            BayerDetection fallback = detect(CAMERA, code);
            check(fallback.sdkReturn() == code && fallback.source() == MODEL_TABLE && fallback.usedFallback()
                    && fallback.success() && fallback.output() == RGGB, "verified model fallback " + code);
            BayerDetection unknown = detect("QHY5III585M", code);
            check(unknown.source() == UNKNOWN && !unknown.success() && !unknown.usedFallback(), "unknown model " + code);
        }
        check(!detect("QHY5III585C-OTHER", -1).success(), "model match must be exact");
        check(!detect(null, 4).success(), "SDK Bayer value alone does not establish unknown sensor geometry");
        var geometry = new BayerDetection.VerifiedGeometry(SENSOR, true, true, 0, 1);
        for (int code = 1; code <= 4; code++) {
            var verified = BayerDetection.detect("fixture", code, EFFECTIVE, 0, 0, 6, 4, 0, 1, geometry, false);
            check(verified.output() == sdkPatterns[code - 1].shifted(1, 1), "verified output phase");
            check(!BayerDetection.detect("fixture", code, EFFECTIVE, 0, 0, 6, 4, 1, 1, geometry, false).success(),
                    "mismatched read mode suppresses output phase");
        }
        check(!BayerDetection.detect(CAMERA, 4, null, 482, 0, 2892, 2180).success(), "missing effective area");
        check(!BayerDetection.detect(CAMERA, 4, EFFECTIVE, 482, 1, 2892, 2180).success(), "ROI out of bounds");
        int[] oddEffectiveOrigin = {1, 0, 3855, 2180};
        check(BayerDetection.detect(CAMERA, 4, oddEffectiveOrigin, 482, 0, 2892, 2180).output() == RGGB,
                "effective origin is not added to the full-frame ROI");

        check(BayerDetection.toOutput(RGGB, SENSOR, 1, 0, 6, 4, false, false) == GRBG, "odd X");
        check(BayerDetection.toOutput(RGGB, SENSOR, 0, 1, 6, 4, false, false) == GBRG, "odd Y");
        check(BayerDetection.toOutput(RGGB, SENSOR, 1, 1, 6, 4, false, false) == BGGR, "odd X/Y");
        check(BayerDetection.toOutput(RGGB, SENSOR, 0, 0, 6, 4, true, false) == GRBG, "even width mirror X");
        check(BayerDetection.toOutput(RGGB, SENSOR, 0, 0, 6, 4, false, true) == GBRG, "even height mirror Y");
        check(BayerDetection.toOutput(RGGB, SENSOR, 0, 0, 6, 4, true, true) == BGGR, "both mirrors");
        check(BayerDetection.toOutput(RGGB, SENSOR, 1, 1, 7, 5, true, true) == BGGR, "odd extents");
        check(BayerDetection.toOutput(RGGB, SENSOR, 1, 1, 6, 4, true, true) == RGGB, "ROI/mirror parity cancel");
        check(BayerDetection.toOutput(GBRG, OUTPUT, 1, 1, 6, 4, true, false) == GBRG, "already output based");
        check(RGGB.ordinal() == 0 && BGGR.ordinal() == 1 && GRBG.ordinal() == 2 && GBRG.ordinal() == 3,
                "existing native Bayer order");

        usingModes();
        System.out.println("BayerDetection: SDK enum/failure, model fallback, unknown, ROI/mirror phase and display selection PASS");
    }

    private static BayerDetection detect(String model, int sdkReturn) {
        return BayerDetection.detect(model, sdkReturn, EFFECTIVE, 482, 0, 2892, 2180);
    }

    private static void usingModes() {
        PreviewDisplayMode mono = PreviewDisplayMode.requested(false);
        PreviewDisplayMode color = PreviewDisplayMode.requested(true);
        check(mono == PreviewDisplayMode.MONO && mono.applied(true) == mono && mono.applied(false) == mono
                && mono.logName().equals("mono"), "initial and selected mono");
        check(color == PreviewDisplayMode.COLOR && color.applied(true) == color && color.logName().equals("color"),
                "selected color");
        check(color.applied(false) == mono, "color disabled when output CFA phase is unavailable");
        check(mono.applied(true) == mono, "switch back to mono");
    }

    private static void check(boolean condition, String label) {
        if (!condition) throw new AssertionError(label);
    }
}
