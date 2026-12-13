package com.jun1wata.astrocameravr;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/** Vendor-neutral snapshot. The QHY probe adapter uses the constants in the locked SDK header. */
record CameraCapabilities(String id, String model, Reading<String> sdkVersion, Reading<Long> type,
                          Reading<Sensor> sensor, Reading<Integer> readModeCount, List<Mode> readModes,
                          Reading<Integer> currentReadMode, Reading<FrameFormat.Rect> effectiveArea,
                          Reading<FrameFormat.Rect> overscan, Reading<FrameFormat.Rect> roi,
                          Reading<Boolean> raw8, Reading<Boolean> raw16, Color color,
                          Reading<BayerDetection.Pattern> bayer, BayerDetection.Pattern sensorBayer,
                          BayerDetection.Source bayerSource, Control exposure, Control gain, Control offset,
                          Control traffic, List<Bin> bin, Reading<Boolean> live,
                          Reading<Boolean> single, Reading<Boolean> cooling, Reading<Long> memoryBytes,
                          UsbAddress usbAddress, Reading<Integer> adcBits,
                          Reading<String> firmware, Reading<Integer> colorReturn, List<ControlValue> currentValues) {
    enum Support { SUPPORTED, UNSUPPORTED, UNKNOWN }
    enum Color { COLOR, MONO, UNKNOWN }

    boolean permitsTrial(String expectedSdk, int width, int height) {
        return permitsTrial(expectedSdk, width, height, false);
    }

    boolean permitsTrial(String expectedSdk, int width, int height, boolean allowColor) {
        return trialBlockReason(expectedSdk, width, height, allowColor).isEmpty();
    }

    String trialBlockReason(String expectedSdk, int width, int height, boolean allowColor) {
        if (expectedSdk == null || expectedSdk.isEmpty() || !expectedSdk.equals(sdkVersion.value())) return "sdk_version";
        boolean sensorConfirmed = color == Color.MONO
                || (allowColor && color == Color.COLOR && Integer.valueOf(4).equals(colorReturn.value()));
        if (!sensorConfirmed) return "sensor_type";
        if (!Boolean.TRUE.equals(raw8.value())) return "raw8";
        if (!Boolean.TRUE.equals(live.value())) return "live";
        if (bin.stream().noneMatch(b -> b.factor() == 1 && Boolean.TRUE.equals(b.availability().value())))
            return "bin_1x1";
        if (currentReadMode.value() != null && currentReadMode.value() != 0) return "readout_mode";
        if (effectiveArea.value() == null) return "sensor_area";
        long pixels = (long) width * height;
        if (width <= 0 || height <= 0 || pixels > FrameFormat.MAX_PIXELS || memoryBytes.value() == null
                || memoryBytes.value() < pixels || memoryBytes.value() > FrameFormat.MAX_SDK_BYTES) return "memory";
        return "";
    }

    record Reading<T>(Support support, long sdkResult, T value) {}
    record UsbAddress(int vendorId, int productId) {}
    record Sensor(double chipWidthMm, double chipHeightMm, double pixelWidthUm, double pixelHeightUm,
                  int width, int height, int chipBits) {}
    record Size(int width, int height) {}
    record Mode(int index, Reading<String> name, Reading<Size> resolution) {}
    record Bin(int factor, Reading<Boolean> availability) {}
    record Control(Reading<Boolean> availability, Reading<SdkControlRange> range,
                   double min, double max, double step) {}
    record ControlValue(int id, Reading<Double> reading) {}

    interface Probe {
        int getSdkVersion(int[] version);
        long getCameraType();
        int getChipInfo(double[] physical, int[] dimensions);
        int readModeValue(boolean count, int[] output);
        int readModeName(int mode, String[] output);
        int readModeResolution(int mode, int[] output);
        int getArea(boolean overscan, int[] output);
        int getCurrentRoi(int[] output);
        int controlAvailable(int id);
        int controlRange(int id, double[] output);
        long getMemoryRequirement();
        default int readFirmware(int[] output) { return Integer.MIN_VALUE; }
        default double readControl(int id) { return Double.NaN; }
    }

    private static <T> Reading<T> value(long ret, T value) {
        return new Reading<>(value == null ? Support.UNKNOWN : Support.SUPPORTED, ret, value);
    }

    private static Reading<Boolean> feature(int ret) {
        // The locked headers do not define a separate NOTSUPPORT code for generic controls.
        return value(ret, ret == 0 ? true : null);
    }

    private static Reading<Boolean> cooling(int ret) {
        if (ret == 1) return new Reading<>(Support.UNSUPPORTED, ret, false); // QHYCCD_NOTCOOL
        return value(ret, ret == 2 || ret == 0 ? true : null); // QHYCCD_COOL or generic success
    }

    private static Control control(Probe probe, int id, Consumer<String> log, String name) {
        Reading<Boolean> flag = feature(probe.controlAvailable(id));
        log.accept("IsQHYCCDControlAvailable(" + name + ") " + flag);
        double[] range = {Double.NaN, Double.NaN, Double.NaN};
        int ret = flag.support() == Support.SUPPORTED ? probe.controlRange(id, range) : (int) flag.sdkResult();
        Reading<SdkControlRange> reading = value(ret, ret == 0 ? SdkControlRange.from(range) : null);
        log.accept("GetQHYCCDParamMinMaxStep(" + name + ") called=" + (flag.support() == Support.SUPPORTED)
                + " " + reading + " values=" + Arrays.toString(range));
        return new Control(flag, reading, ret == 0 ? range[0] : Double.NaN,
                ret == 0 ? range[1] : Double.NaN, ret == 0 ? range[2] : Double.NaN);
    }

    private static Reading<FrameFormat.Rect> rectangle(int[] rect, IntSupplier query,
                                                         Consumer<String> log, String api) {
        Arrays.fill(rect, -1);
        int ret = query.getAsInt();
        boolean valid = ret == 0 && rect[0] >= 0 && rect[1] >= 0 && rect[2] >= 0 && rect[3] >= 0;
        Reading<FrameFormat.Rect> result = value(ret,
                valid ? new FrameFormat.Rect(rect[0], rect[1], rect[2], rect[3]) : null);
        log.accept(api + " " + result);
        return result;
    }

    private static Reading<Boolean> queryFlag(Probe probe, int id, Consumer<String> log, String name) {
        Reading<Boolean> result = feature(probe.controlAvailable(id));
        log.accept("IsQHYCCDControlAvailable(" + name + ") " + result);
        return result;
    }

    static CameraCapabilities readQhy(Probe sdk, String id, String model, boolean verified585c, Consumer<String> log) {
        return readQhy(sdk, id, model, verified585c, null, log);
    }

    static CameraCapabilities readQhy(Probe sdk, String id, String model, boolean verified585c,
                                      UsbAddress usbAddress, Consumer<String> log) {
        int[] version = new int[4];
        int versionRet = sdk.getSdkVersion(version);
        Reading<String> sdkVersion = value(versionRet, versionRet == 0
                ? version[0] + "." + version[1] + "." + version[2] + "." + version[3] : null);
        long type = sdk.getCameraType();
        Reading<Long> cameraType = value(type, type >= 0 && type <= Integer.MAX_VALUE ? type : null);
        log.accept("GetQHYCCDSDKVersion " + sdkVersion + " GetQHYCCDType value=" + cameraType
                + " id=" + id + " model=" + model + " usb=" + usbAddress);

        int[] dims = new int[3];
        double[] physical = new double[4];
        int chipRet = sdk.getChipInfo(physical, dims);
        Reading<Sensor> sensor = value(chipRet, chipRet == 0 && dims[0] > 0 && dims[1] > 0
                ? new Sensor(physical[0], physical[1], physical[2], physical[3], dims[0], dims[1], dims[2]) : null);
        log.accept("GetQHYCCDChipInfo " + sensor);

        int[] output = {-1};
        int countRet = sdk.readModeValue(true, output);
        Reading<Integer> modeCount = value(countRet, countRet == 0 && output[0] >= 0 ? output[0] : null);
        log.accept("GetQHYCCDNumberOfReadModes " + modeCount);
        List<Mode> modes = new ArrayList<>();
        if (modeCount.value() != null && modeCount.value() <= 64) {
            for (int index = 0; index < modeCount.value(); index++) {
                String[] text = new String[1];
                int nameRet = sdk.readModeName(index, text);
                int[] size = new int[2];
                int resolutionRet = sdk.readModeResolution(index, size);
                Mode mode = new Mode(index, value(nameRet, nameRet == 0 && text[0] != null
                        && !text[0].trim().isEmpty() ? text[0] : null),
                        value(resolutionRet, resolutionRet == 0 && size[0] > 0 && size[1] > 0
                                ? new Size(size[0], size[1]) : null));
                modes.add(mode);
                log.accept("GetQHYCCDReadModeName/GetQHYCCDReadModeResolution " + mode);
            }
        } else if (modeCount.value() != null) {
            log.accept("GetQHYCCDReadModeName/GetQHYCCDReadModeResolution skipped: count exceeds 64");
        }
        output[0] = -1;
        int modeRet = sdk.readModeValue(false, output);
        Reading<Integer> currentMode = value(modeRet, modeRet == 0 && output[0] >= 0 ? output[0] : null);
        log.accept("GetQHYCCDReadMode " + currentMode);

        int[] rect = new int[4];
        Reading<FrameFormat.Rect> effective = rectangle(rect, () -> sdk.getArea(false, rect), log, "GetQHYCCDEffectiveArea");
        Reading<FrameFormat.Rect> overscan = rectangle(rect, () -> sdk.getArea(true, rect), log, "GetQHYCCDOverScanArea");
        Reading<FrameFormat.Rect> roi = rectangle(rect, () -> sdk.getCurrentRoi(rect), log, "GetQHYCCDCurrentROI");
        int colorRet = sdk.controlAvailable(59); // CAM_IS_COLOR
        int bayerRet = sdk.controlAvailable(20); // CAM_COLOR
        BayerDetection.Pattern sdkPattern = BayerDetection.Pattern.fromSdk(bayerRet);
        Color color = colorRet == 3 ? Color.MONO : colorRet == 4 || sdkPattern != null || verified585c
                ? Color.COLOR : Color.UNKNOWN;
        Reading<BayerDetection.Pattern> bayer = color == Color.MONO
                ? new Reading<>(Support.UNSUPPORTED, bayerRet, null) : value(bayerRet, sdkPattern);
        BayerDetection.Source bayerSource = color == Color.MONO ? BayerDetection.Source.UNKNOWN
                : sdkPattern != null ? BayerDetection.Source.SDK
                : verified585c ? BayerDetection.Source.MODEL_TABLE : BayerDetection.Source.UNKNOWN;
        BayerDetection.Pattern sensorBayer = bayerSource == BayerDetection.Source.MODEL_TABLE
                ? BayerDetection.Pattern.RGGB : bayer.value();
        log.accept("IsQHYCCDControlAvailable(CAM_IS_COLOR) ret=" + colorRet + " color=" + color
                + " IsQHYCCDControlAvailable(CAM_COLOR) " + bayer
                + " colorEvidence=" + (colorRet == 3 || colorRet == 4 ? "CAM_IS_COLOR"
                : sdkPattern != null ? "CAM_COLOR" : verified585c ? "MODEL" : "unknown")
                + " resolvedSensorBayer=" + sensorBayer + " bayerSource=" + bayerSource);

        Reading<Boolean> raw8 = queryFlag(sdk, 34, log, "CAM_8BITS");
        Reading<Boolean> raw16 = queryFlag(sdk, 35, log, "CAM_16BITS");
        Control exposure = control(sdk, 8, log, "CONTROL_EXPOSURE");
        Control gain = control(sdk, 6, log, "CONTROL_GAIN");
        Control offset = control(sdk, 7, log, "CONTROL_OFFSET");
        Control traffic = control(sdk, 12, log, "CONTROL_USBTRAFFIC");
        List<Bin> bin = new ArrayList<>();
        int[] factors = {1, 2, 3, 4, 6, 8}, ids = {21, 22, 23, 24, 75, 76};
        for (int i = 0; i < factors.length; i++) {
            bin.add(new Bin(factors[i], queryFlag(sdk, ids[i], log, "CAM_BIN" + factors[i] + "X" + factors[i] + "MODE")));
        }
        Reading<Boolean> live = queryFlag(sdk, 58, log, "CAM_LIVEVIDEOMODE");
        Reading<Boolean> single = queryFlag(sdk, 57, log, "CAM_SINGLEFRAMEMODE");
        Reading<Boolean> cooling = cooling(sdk.controlAvailable(18)); // CONTROL_COOLER
        log.accept("IsQHYCCDControlAvailable(CONTROL_COOLER) " + cooling);
        long length = sdk.getMemoryRequirement();
        Reading<Long> memory = value(length, length > 0 && length < 0xffffffffL ? length : null);
        log.accept("GetQHYCCDMemLength value=" + memory);
        int[] fw = new int[2];
        int fwRet = sdk.readFirmware(fw);
        Reading<String> firmware = value(fwRet, fwRet == 0
                ? String.format(java.util.Locale.ROOT, "%02X %02X", fw[0], fw[1]) : null);
        // ChipInfo calls this chip pixel depth. The SDK does not document it as an ADC measurement.
        Reading<Integer> adc = value(chipRet, null);
        List<ControlValue> current = new ArrayList<>();
        Control[] controls = {exposure, gain, offset, traffic};
        int[] controlIds = {8, 6, 7, 12};
        for (int i = 0; i < controlIds.length; i++) {
            if (controls[i].availability().support() != Support.SUPPORTED) continue;
            double measured = sdk.readControl(controlIds[i]);
            Double accepted = Double.isFinite(measured) && measured >= 0 && measured != 0xffffffffL ? measured : null;
            current.add(new ControlValue(controlIds[i], value(accepted == null ? -1 : 0, accepted)));
        }
        log.accept("GetQHYCCDFWVersion " + firmware + " currentControls=" + current);
        return new CameraCapabilities(id, model, sdkVersion, cameraType, sensor, modeCount, List.copyOf(modes),
                currentMode, effective, overscan, roi, raw8, raw16, color, bayer, sensorBayer, bayerSource,
                exposure, gain, offset, traffic,
                List.copyOf(bin), live, single, cooling, memory, usbAddress, adc,
                firmware, value(colorRet, colorRet == 3 || colorRet == 4 ? colorRet : null), List.copyOf(current));
    }
}

