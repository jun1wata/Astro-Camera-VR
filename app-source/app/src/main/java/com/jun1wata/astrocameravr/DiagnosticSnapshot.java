package com.jun1wata.astrocameravr;

import android.hardware.usb.UsbDevice;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Structured diagnostic values sent without SDK IDs, descriptors containing serials, or raw log messages. */
final class DiagnosticSnapshot {
    static Bundle capabilities(CameraCapabilities snapshot) {
        Bundle out = new Bundle();
        out.putString("model", snapshot.model());
        out.putBundle("camera_type", reading(snapshot.type(), "GetQHYCCDType", "id"));
        out.putBundle("firmware_bytes", reading(snapshot.firmware(), "GetQHYCCDFWVersion", "hexadecimal_prefix"));
        CameraCapabilities.Sensor chip = snapshot.sensor().value();
        if (chip != null) {
            out.putDouble("chip_width_mm", chip.chipWidthMm());
            out.putDouble("chip_height_mm", chip.chipHeightMm());
            out.putDouble("pixel_width_um", chip.pixelWidthUm());
            out.putDouble("pixel_height_um", chip.pixelHeightUm());
            out.putInt("sensor_width_px", chip.width());
            out.putInt("sensor_height_px", chip.height());
            if (chip.chipBits() > 0) out.putInt("chip_pixel_depth_bits", chip.chipBits());
        }
        out.putBundle("adc_bits", reading(snapshot.adcBits(), "GetQHYCCDChipInfo", "bits"));
        out.putBundle("effective_area", reading(snapshot.effectiveArea(), "GetQHYCCDEffectiveArea", "pixels"));
        out.putBundle("overscan_area", reading(snapshot.overscan(), "GetQHYCCDOverScanArea", "pixels"));
        out.putString("color", snapshot.color().name());
        out.putBundle("color_sdk_return", reading(snapshot.colorReturn(), "CAM_IS_COLOR", "code"));
        out.putBundle("bayer_sdk_return", reading(snapshot.bayer(), "CAM_COLOR", "code"));
        out.putBundle("raw8", reading(snapshot.raw8(), "CAM_8BITS", "boolean"));
        out.putBundle("raw16", reading(snapshot.raw16(), "CAM_16BITS", "boolean"));
        out.putBundle("live", reading(snapshot.live(), "CAM_LIVEVIDEOMODE", "boolean"));
        out.putBundle("single", reading(snapshot.single(), "CAM_SINGLEFRAMEMODE", "boolean"));
        out.putBundle("cooler", reading(snapshot.cooling(), "CONTROL_COOLER", "boolean"));
        out.putBundle("read_mode", reading(snapshot.currentReadMode(), "GetQHYCCDReadMode", "index"));
        var modes = new ArrayList<Bundle>();
        for (CameraCapabilities.Mode mode : snapshot.readModes()) {
            Bundle m = new Bundle();
            m.putInt("index", mode.index());
            m.putBundle("name", reading(mode.name(), "GetQHYCCDReadModeName", "text"));
            m.putBundle("resolution", reading(mode.resolution(), "GetQHYCCDReadModeResolution", "pixels"));
            modes.add(m);
        }
        out.putParcelableArrayList("read_modes", modes);
        var bins = new ArrayList<Bundle>();
        for (CameraCapabilities.Bin bin : snapshot.bin()) {
            Bundle b = reading(bin.availability(), "IsQHYCCDControlAvailable", "boolean");
            b.putInt("factor", bin.factor());
            bins.add(b);
        }
        out.putParcelableArrayList("bins", bins);
        out.putBundle("exposure_us", control(snapshot.exposure(), "CONTROL_EXPOSURE", "microseconds"));
        out.putBundle("gain", control(snapshot.gain(), "CONTROL_GAIN", "sdk_units"));
        out.putBundle("offset", control(snapshot.offset(), "CONTROL_OFFSET", "sdk_units"));
        out.putBundle("usb_traffic", control(snapshot.traffic(), "CONTROL_USBTRAFFIC", "sdk_units"));
        for (var current : snapshot.currentValues()) {
            String key = switch (current.id()) {
                case 8 -> "exposure_readback_us";
                case 6 -> "gain_readback";
                case 7 -> "offset_readback";
                default -> "usb_traffic_readback";
            };
            out.putBundle(key, reading(current.reading(), "GetQHYCCDParam", current.id() == 8 ? "microseconds" : "sdk_units"));
        }
        out.putBundle("sdk_request_bytes", reading(snapshot.memoryBytes(), "GetQHYCCDMemLength", "bytes"));
        return out;
    }

    private static Bundle control(CameraCapabilities.Control control, String name, String unit) {
        Bundle out = reading(control.range(), "GetQHYCCDParamMinMaxStep", unit);
        out.putString("control", name);
        out.putBundle("availability", reading(control.availability(), "IsQHYCCDControlAvailable", "boolean"));
        return out;
    }

    private static Bundle reading(CameraCapabilities.Reading<?> reading, String api, String unit) {
        Bundle out = new Bundle();
        out.putString("api", api);
        out.putString("unit", unit);
        out.putString("phase", "configured_before_live");
        out.putLong("sdk_result", reading.sdkResult());
        out.putString("state", reading.support().name().toLowerCase(Locale.ROOT));
        Object value = reading.value();
        if (value instanceof String text) out.putString("result_value", text);
        else if (value instanceof Number n) out.putDouble("result_value", n.doubleValue());
        else if (value instanceof Boolean b) out.putBoolean("result_value", b);
        else if (value instanceof FrameFormat.Rect rect) out.putBundle("result_value", rectangle(rect));
        else if (value instanceof CameraCapabilities.Size size) {
            Bundle bounds = new Bundle();
            bounds.putInt("width", size.width());
            bounds.putInt("height", size.height());
            out.putBundle("result_value", bounds);
        } else if (value instanceof SdkControlRange range) {
            Bundle limits = new Bundle();
            limits.putDouble("min", range.min);
            limits.putDouble("max", range.max);
            limits.putDouble("step", range.step);
            out.putBundle("result_value", limits);
        } else if (value instanceof Enum<?> item) out.putString("result_value", item.name());
        else out.putString("result_value", null);
        return out;
    }

    static Bundle rectangle(FrameFormat.Rect rect) {
        Bundle b = new Bundle();
        b.putInt("x", rect.x());
        b.putInt("y", rect.y());
        b.putInt("width", rect.width());
        b.putInt("height", rect.height());
        return b;
    }

    static Map<String, Object> roiValue(FrameFormat.Rect rect) {
        return Map.of("x", rect.x(), "y", rect.y(), "width", rect.width(), "height", rect.height());
    }

    static Bundle pack(Map<?, ?> fields) {
        Bundle bundle = new Bundle();
        fields.forEach((key, value) -> {
            String name = (String) key;
            if (value instanceof Integer i) bundle.putInt(name, i);
            else if (value instanceof Long l) bundle.putLong(name, l);
            else if (value instanceof Number n) bundle.putDouble(name, n.doubleValue());
            else if (value instanceof Boolean b) bundle.putBoolean(name, b);
            else if (value instanceof Map<?, ?> m) bundle.putBundle(name, pack(m));
            else if (value instanceof java.util.List<?> list) {
                var entries = new ArrayList<Bundle>();
                for (Object item : list) entries.add(pack((Map<?, ?>) item));
                bundle.putParcelableArrayList(name, entries);
            } else bundle.putString(name, (String) value);
        });
        return bundle;
    }

    static Bundle usb(UsbDevice device, boolean permission, UsbCameraProfiles.Profile profile) {
        Bundle b = new Bundle();
        b.putString("vid_pid", String.format(Locale.ROOT, "%04x:%04x", device.getVendorId(), device.getProductId()));
        String manufacturer = device.getManufacturerName();
        if ("QHYCCD".equalsIgnoreCase(manufacturer) || "QHY".equalsIgnoreCase(manufacturer)) {
            b.putString("manufacturer", manufacturer);
        }
        b.putString("product", DiagnosticReport.publicModel(device.getProductName()));
        b.putInt("usb_class", device.getDeviceClass());
        b.putBoolean("permission", permission);
        if (profile != null) {
            b.putString("profile", profile.family());
            b.putInt("usb_slot", profile.usbSlot());
            b.putString("policy", profile.reason());
            b.putString("static_grade", profile.confidence());
            b.putString("fw_symbol", profile.fwSymbol());
        }
        var interfaces = new ArrayList<Bundle>();
        for (int i = 0; i < Math.min(device.getInterfaceCount(), 8); i++) {
            var iface = device.getInterface(i);
            Bundle entry = new Bundle();
            entry.putInt("id", iface.getId());
            entry.putInt("usb_class", iface.getInterfaceClass());
            entry.putInt("subclass", iface.getInterfaceSubclass());
            entry.putInt("protocol", iface.getInterfaceProtocol());
            var endpoints = new ArrayList<Bundle>();
            for (int e = 0; e < Math.min(iface.getEndpointCount(), 8); e++) {
                var ep = iface.getEndpoint(e);
                Bundle endpoint = new Bundle();
                endpoint.putInt("address", ep.getAddress());
                endpoint.putInt("type", ep.getType());
                endpoint.putInt("max_packet_bytes", ep.getMaxPacketSize());
                endpoint.putInt("interval", ep.getInterval());
                endpoints.add(endpoint);
            }
            entry.putParcelableArrayList("endpoints", endpoints);
            interfaces.add(entry);
        }
        b.putParcelableArrayList("interfaces", interfaces);
        return b;
    }

    @SuppressWarnings("deprecation")
    static Map<String, Object> read(Bundle source) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String key : source.keySet()) {
            if (!key.equals(Wire.GENERATION) && !key.equals(Wire.FORMAT_GENERATION)) out.put(key, unpack(source.get(key)));
        }
        return out;
    }

    private static Object unpack(Object input) {
        if (input instanceof Bundle bundle) return read(bundle);
        if (input instanceof ArrayList<?> list) {
            var output = new ArrayList<Object>();
            for (Object item : list) output.add(unpack(item));
            return output;
        }
        return input;
    }

    private DiagnosticSnapshot() {}
}
