package com.jun1wata.astrocameravr;

import java.util.ArrayList;

public final class CameraCapabilitiesSelfTest {
    private static final class Sdk implements CameraCapabilities.Probe {
        boolean optionalFailed;
        boolean noOffsetOrTraffic;
        int bayer = 4, color = 4, cool = 1;
        long length = 36_078_720;

        @Override public int getSdkVersion(int[] version) {
            System.arraycopy(new int[]{26, 6, 8, 12}, 0, version, 0, 4);
            return 0;
        }
        @Override public long getCameraType() { return optionalFailed ? 0xffffffffL : 585; }
        @Override public int getChipInfo(double[] physical, int[] dims) {
            System.arraycopy(new double[]{11.18, 6.32, 2.9, 2.9}, 0, physical, 0, 4);
            System.arraycopy(new int[]{3856, 2180, 16}, 0, dims, 0, 3);
            return 0;
        }
        @Override public int readModeValue(boolean count, int[] output) {
            output[0] = count ? 2 : 0;
            return optionalFailed ? -1 : 0;
        }
        @Override public int readModeName(int mode, String[] output) { output[0] = "Mode " + mode; return 0; }
        @Override public int readModeResolution(int mode, int[] output) {
            output[0] = 3856; output[1] = 2180; return mode == 1 ? -1 : 0;
        }
        @Override public int getArea(boolean over, int[] output) {
            System.arraycopy(over ? new int[]{0, 0, 0, 0} : new int[]{0, 0, 3856, 2180}, 0, output, 0, 4);
            return optionalFailed ? -1 : 0;
        }
        @Override public int getCurrentRoi(int[] output) {
            System.arraycopy(new int[]{482, 0, 2892, 2180}, 0, output, 0, 4);
            return 0;
        }
        @Override public int controlAvailable(int id) {
            return switch (id) {
                case 20 -> bayer;
                case 59 -> color;
                case 18 -> cool;
                case 35, 57 -> -1;
                case 7, 12 -> noOffsetOrTraffic ? -1 : 0;
                default -> 0;
            };
        }
        @Override public int controlRange(int id, double[] output) {
            output[0] = 0; output[1] = id == 12 ? 60 : 230; output[2] = 1;
            return optionalFailed ? -1 : 0;
        }
        @Override public long getMemoryRequirement() { return length; }
    }

    public static void main(String[] args) {
        Sdk sdk = new Sdk();
        var log = new ArrayList<String>();
        var snap = CameraCapabilities.readQhy(sdk, "deviceID", "QHY5III585C", true, log::add);
        var supported = CameraCapabilities.Support.SUPPORTED;
        var unknown = CameraCapabilities.Support.UNKNOWN;
        var unsupported = CameraCapabilities.Support.UNSUPPORTED;
        assert snap.sdkVersion().value().equals("26.6.8.12") && snap.type().value() == 585;
        assert snap.sensor().value().chipBits() == 16 && snap.sensor().value().pixelWidthUm() == 2.9;
        assert snap.readModes().size() == 2 && snap.currentReadMode().value() == 0;
        assert snap.readModes().get(0).name().value().equals("Mode 0");
        assert snap.readModes().get(1).resolution().support() == unknown;
        assert snap.effectiveArea().value().width() == 3856 && snap.overscan().value().width() == 0;
        assert snap.roi().value().equals(new FrameFormat.Rect(482, 0, 2892, 2180));
        assert snap.color() == CameraCapabilities.Color.COLOR && snap.bayer().value() == BayerDetection.Pattern.RGGB;
        assert snap.raw8().support() == supported && snap.raw16().support() == unknown;
        assert snap.bin().size() == 6 && snap.live().support() == supported && snap.single().support() == unknown;
        assert snap.cooling().support() == unsupported && !snap.cooling().value();
        assert snap.exposure().availability().support() == supported && snap.gain().range().value().max == 230;
        assert snap.traffic().range().value().max == 60 && snap.memoryBytes().value() == 36_078_720;

        sdk.optionalFailed = true;
        sdk.length = 0xffffffffL;
        sdk.cool = -1;
        snap = CameraCapabilities.readQhy(sdk, "deviceID", "QHY5III585C", true, log::add);
        assert snap.type().support() == unknown && snap.readModes().isEmpty() && snap.currentReadMode().support() == unknown;
        assert snap.effectiveArea().support() == unknown && snap.roi().support() == supported;
        assert snap.cooling().support() == unknown && snap.memoryBytes().support() == unknown;
        assert snap.gain().availability().support() == supported && snap.gain().range().support() == unknown;

        sdk.color = -1;
        var phases = new BayerDetection.Pattern[]{null, BayerDetection.Pattern.GBRG, BayerDetection.Pattern.GRBG,
                BayerDetection.Pattern.BGGR, BayerDetection.Pattern.RGGB};
        for (int code : new int[]{-1, 0, 1, 2, 3, 4, 5, Integer.MAX_VALUE}) {
            sdk.bayer = code;
            snap = CameraCapabilities.readQhy(sdk, "id", "unknown", false, log::add);
            BayerDetection.Pattern expected = code >= 1 && code <= 4 ? phases[code] : null;
            assert snap.bayer().value() == expected && snap.bayer().sdkResult() == code;
            assert snap.color() == (expected != null ? CameraCapabilities.Color.COLOR : CameraCapabilities.Color.UNKNOWN);
        }
        sdk.color = 3;
        sdk.bayer = 0;
        snap = CameraCapabilities.readQhy(sdk, "id", "mono", false, log::add);
        assert snap.color() == CameraCapabilities.Color.MONO && snap.bayer().support() == unsupported;
        sdk.color = 0;
        snap = CameraCapabilities.readQhy(sdk, "id", "unknown", false, log::add);
        assert snap.color() == CameraCapabilities.Color.UNKNOWN && snap.sensorBayer() == null;
        snap = CameraCapabilities.readQhy(sdk, "id", "QHY5III585C", true, log::add);
        assert snap.color() == CameraCapabilities.Color.COLOR && snap.bayer().support() == unknown;
        assert snap.sensorBayer() == BayerDetection.Pattern.RGGB && snap.bayerSource() == BayerDetection.Source.MODEL_TABLE;
        sdk.optionalFailed = false;
        sdk.noOffsetOrTraffic = true;
        sdk.length = 8_406_080;
        sdk.color = 3;
        snap = CameraCapabilities.readQhy(sdk, "trial", "QHY5III678M", false, log::add);
        assert snap.permitsTrial("26.6.8.12", 3856, 2180) && !snap.permitsTrial("wrong", 3856, 2180);
        assert snap.offset().range().value() == null && snap.traffic().range().value() == null;
        assert snap.raw16().value() == null;
        assert snap.trialBlockReason("24.11.20.16", 1280, 720, true).equals("sdk_version");
        assert snap.trialBlockReason("26.6.8.12", 0, 720, true).equals("memory");
        sdk.color = 4;
        snap = CameraCapabilities.readQhy(sdk, "trial", "QHY5III678C", false, log::add);
        assert snap.permitsTrial("26.6.8.12", 1280, 720, true);
        assert snap.trialBlockReason("26.6.8.12", 1280, 720, false).equals("sensor_type");
        sdk.color = 3;
        assert snap.exposure().range().value().snap(500) == 230 && snap.gain().range().value().snap(9.2) == 9;
        sdk.length = FrameFormat.MAX_SDK_BYTES + 1L;
        snap = CameraCapabilities.readQhy(sdk, "trial", "QHY5III678M", false, log::add);
        assert !snap.permitsTrial("26.6.8.12", 3856, 2180);
        sdk.length = 1_000_000;
        assert !CameraCapabilities.readQhy(sdk, "trial", "QHY5III678M", false, log::add)
                .permitsTrial("26.6.8.12", 3856, 2180);
        sdk.color = 0;
        sdk.length = 8_406_080;
        assert !CameraCapabilities.readQhy(sdk, "trial", "QHY5III678M", false, log::add)
                .permitsTrial("26.6.8.12", 3856, 2180);
        var full = new FrameFormat.Rect(0, 0, 9600, 6422);
        var ranked = RoiChoices.rank(RoiChoices.candidates(full, full.width(), full.height(), false), full);
        assert ranked.shown().get(0).size().equals(new RoiChoices.Size(9600, 1250));
        assert ranked.shown().stream().allMatch(option -> option.payload() <= FrameFormat.MAX_PIXELS);
        var small = new FrameFormat.Rect(0, 0, 640, 480);
        assert RoiChoices.rank(RoiChoices.candidates(small, 640, 480, false), small).shown().size() == 2;
        assert log.stream().anyMatch(entry -> entry.contains("GetQHYCCDMemLength"));
        System.out.println("CameraCapabilitiesSelfTest PASS: value/status separation, optional failures, color/mono, Bayer return values");
    }
}

