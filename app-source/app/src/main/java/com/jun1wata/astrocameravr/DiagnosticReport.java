package com.jun1wata.astrocameravr;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

final class DiagnosticReport {
    static final int SCHEMA = 1;
    static final String GITHUB_ISSUE = "https://github.com/jun1wata/Astro-Camera-VR/issues/new";
    static final List<String> OUTCOMES = List.of("Working correctly", "Partially working", "Camera not detected",
            "Connection failed", "No live image", "Live capture stopped", "Incorrect colors",
            "Image saving failed", "Other");
    private static final List<String> OUTCOME_CODES = List.of("working", "partial", "not_detected",
            "connection_failed", "no_live_image", "live_stopped", "incorrect_colors", "save_failed", "other");
    private static final Pattern APP_VERSION = Pattern.compile("[0-9]{1,10}(?:\\.[0-9]{1,10}){1,5}(?:-stage[0-9]{1,10}(?:\\.[0-9]{1,10}){1,5})?");
    private static final Pattern SDK_VERSION = Pattern.compile("[0-9]{1,10}(?:\\.[0-9]{1,10}){3}");
    private static final Pattern SHA256 = Pattern.compile("[0-9a-fA-F]{64}");
    private static final Pattern PRIVATE = Pattern.compile(
            "(?i)\\b(?:https?|ftp|file)://\\S+|[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"
            + "|(?<!\\w)@[\\w.-]+|\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b|\\b(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}\\b"
            + "|(?<![\\w/])(?:[A-Z]:[\\\\/]|\\\\\\\\|/)[^\\r\\n,;]+"
            + "|(?i)\\b(?:password|token|github[_ -]?pat|ssid|serial(?: number)?|sdk[_ -]?id|username|user name|fd)\\s*[:=]\\s*[^\\r\\n,;]+"
            + "|(?i)(?:github_pat_|gh[pousr]_)[\\w]+|(?<!\\w)(?:[0-9a-f]{0,4}:){2,}[0-9a-f]{0,4}(?!\\w)"
            + "|(?i)\\bQHY[0-9a-z]+-[0-9a-z][0-9a-z-]{3,}\\b"
            + "|(?:シリアル番号|個体識別ID|ユーザー名|メールアドレス)\\s*[:=：]\\s*[^\\r\\n,;]+");

    private static final String[] FIELDS = """
            app_version version_code device_model android_version os_build sdk_headers sdk_runtime sdk_archive_sha256 sdk_static_library_sha256 sdk_ram_fw_count
            usb_devices usb_vid_pid usb_profile usb_static_grade usb_slot usb_role usb_permission usb_speed_code
            model camera_type firmware_bytes sensor_width_px sensor_height_px chip_width_mm chip_height_mm
            pixel_width_um pixel_height_um chip_pixel_depth_bits adc_bits effective_area overscan_area color
            color_sdk_return bayer_sdk_return bayer_output bayer_source read_modes read_mode stream_mode bins
            raw8 raw16 live single sdk_debayer cooler exposure_us gain offset usb_traffic
            configured_roi roi_readback transfer_bits channels
            exposure_setting_us gain_setting offset_setting usb_traffic_setting sdk_request_bytes
            exposure_readback_us gain_readback offset_readback usb_traffic_readback
            memory_peak_bytes memory_budget_bytes buffer_state first_frame_ms frame_width_px frame_height_px
            frame_bits frame_channels frame_payload_bytes acquired_frames displayed_frames last_frame_elapsed_ms
            consecutive_frame_errors sdk_fps display_fps process_cpu_pct process_pss_bytes
            preview_state raw_saved png_saved capture_status capture_settings frame_polling raw16_frame_polling
            snapshot_elapsed_realtime_ms raw16_last_frame_elapsed_ms
            """.trim().split("\\s+");

    record Output(String markdown, String text, String json, String url) {
        String content(int format) {
            return switch (format) {
                case 1 -> text;
                case 2 -> json;
                default -> markdown;
            };
        }
    }

    static Output create(Map<String, Object> internal, List<CameraDiagnostics.Event> events, int dropped,
                         CameraDiagnostics.Event first, CameraDiagnostics.Event last, int outcome, String label,
                         String hub, String power, String notes, boolean simulated) {
        int choice = outcome >= 0 && outcome < OUTCOMES.size() ? outcome : OUTCOMES.size() - 1;
        String status = OUTCOMES.get(choice);
        String model = publicModel((String) internal.get("model"));
        Map<String, Object> published = new LinkedHashMap<>();
        Map<String, Object> fields = new LinkedHashMap<>();
        for (String key : FIELDS) {
            Object value = "model".equals(key) ? model : publicField(key, internal.get(key));
            published.put(key, value);
            String state = value == null ? "unavailable" : "available";
            if (value instanceof Map<?, ?> reading && reading.get("state") instanceof String measured) state = measured;
            fields.put(key, map("value", value, "state", state));
        }
        Map<String, Object> user = map("enclosure_label", sanitize(label, 80), "usb_hub", sanitize(hub, 100),
                "external_power", sanitize(power, 100), "notes_and_reproduction", sanitize(notes, 1500));
        List<Object> timeline = new ArrayList<>();
        for (CameraDiagnostics.Event item : events) timeline.add(event(item));
        Map<String, Object> report = map("schema_version", SCHEMA, "source", simulated ? "simulated_sdk" : "device",
                "outcome", status, "outcome_code", OUTCOME_CODES.get(choice), "camera", model, "fields", fields, "user_input", user,
                "first_failure", event(first), "last_success", event(last), "dropped_events", dropped,
                "events", timeline);
        String title = "QHY Camera Diagnostic Report - " + (model == null ? "Unknown Camera" : model);
        String summary = summary(published, status, first, last, simulated);
        summary = withUserInput(summary, user);
        return new Output(summary, detail(title, summary, report, fields), json(report), GITHUB_ISSUE);
    }

    static String publicModel(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        for (var profile : UsbCameraProfiles.PROFILES) {
            for (String name : profile.sdkModels()) if (name.equalsIgnoreCase(raw)) return name;
            for (String anchor : profile.staticModels()) {
                String name = anchor.endsWith("-") ? anchor.substring(0, anchor.length() - 1) : anchor;
                if (name.equalsIgnoreCase(raw)) return name;
            }
        }
        return null;
    }

    private static Object event(CameraDiagnostics.Event value) {
        if (value == null) return null;
        String detail = "model_identity".equals(value.stage()) ? publicModel(value.detail()) : sanitize(value.detail(), 240);
        return map("stage", sanitize(value.stage(), 120), "state", value.outcome(), "sdk_result", value.result(),
                "elapsed_ms", value.elapsedMs(), "duration_ms", value.durationMs(), "detail", detail);
    }

    private static String summaryStage(CameraDiagnostics.Event value) {
        return value == null ? "Unavailable" : safeSummary(sanitize(value.stage(), 75));
    }

    private static String summary(Map<String, Object> fields, String status, CameraDiagnostics.Event first,
                                  CameraDiagnostics.Event last, boolean simulated) {
        Object roi = fields.get("configured_roi");
        String format = frameFormat(fields);
        Map<String, Object> rows = map("Outcome", status, "App version", fields.get("app_version"),
                "SDK runtime version", fields.get("sdk_runtime"), "Camera model", fields.get("model"),
                "USB VID/PID", fields.get("usb_vid_pid"),
                "Sensor resolution", size(fields.get("sensor_width_px"), fields.get("sensor_height_px")),
                "Current ROI", size(member(roi, "width"), member(roi, "height")) == null ? null
                        : size(member(roi, "width"), member(roi, "height")) + " at "
                        + member(roi, "x") + "," + member(roi, "y"),
                "MONO/COLOR", known(fields.get("color")), "Bayer pattern", known(fields.get("bayer_output")),
                "Frame format", format, "Current exposure", withUnit(currentSetting(fields, "exposure"), " us"),
                "Current gain", currentSetting(fields, "gain"), "Current USB Traffic", currentSetting(fields, "usb_traffic"),
                "SDK FPS", withUnit(fields.get("sdk_fps"), ""), "Display FPS", withUnit(fields.get("display_fps"), ""),
                "Capture status", fields.get("capture_status"), "Last successful stage", summaryStage(last),
                "First failure", summaryStage(first), "Source", simulated ? "Simulated SDK" : "Device");
        var summary = new StringBuilder("## Camera diagnostic report\n\n");
        rows.forEach((name, value) -> summary.append("- ").append(name).append(": ")
                .append(value == null ? "Unavailable" : safeSummary(value.toString())).append('\n'));
        return summary.toString();
    }

    private static Object currentSetting(Map<String, Object> fields, String key) {
        Object setting = member(fields.get("capture_settings"), key);
        Object sample = member(setting, "latest_sdk_readback");
        Object apply = member(setting, "last_applied_sdk_setting");
        if (member(sample, "elapsed_realtime_ms") instanceof Number measured
                && (!(member(apply, "applied_elapsed_realtime_ms") instanceof Number applied)
                || measured.longValue() >= applied.longValue())) return member(sample, "value");
        return null;
    }

    private static String frameFormat(Map<String, Object> fields) {
        if ("RAW16 capture".equals(fields.get("capture_status"))) return "RAW16 (temporary capture)";
        if (fields.get("frame_bits") instanceof Number bits && fields.get("frame_channels") instanceof Number ch) {
            return "RAW" + bits + " / " + ch + " ch";
        }
        return null;
    }

    private static Object member(Object group, String key) {
        return group instanceof Map<?, ?> fields ? fields.get(key) : null;
    }

    private static String size(Object width, Object height) {
        return width instanceof Number && height instanceof Number ? width + " x " + height : null;
    }

    private static String withUnit(Object value, String unit) {
        return value instanceof Number n && Double.isFinite(n.doubleValue())
                ? java.math.BigDecimal.valueOf(n.doubleValue()).round(new java.math.MathContext(7))
                        .stripTrailingZeros().toPlainString() + unit : null;
    }

    private static Object known(Object value) {
        return value instanceof String s && !s.equalsIgnoreCase("unknown") ? s : null;
    }

    private static String safeSummary(String input) {
        return input.replaceAll("[^A-Za-z0-9 .:/,_()+=-]", " ");
    }

    private static String withUserInput(String summary, Map<String, Object> user) {
        Map<String, String> labels = Map.of("enclosure_label", "Enclosure label", "usb_hub", "USB hub",
                "external_power", "External power", "notes_and_reproduction", "Reproduction and notes");
        var out = new StringBuilder(summary);
        for (var entry : user.entrySet()) {
            String value = entry.getValue().toString();
            if (!value.isBlank()) {
                out.append("- ").append(labels.get(entry.getKey())).append(": ")
                        .append(value.strip().replace('\n', ' ').replace('\t', ' ')
                                .replaceAll("([\\\\`*_{}\\[\\]<>])", "\\\\$1"))
                        .append('\n');
            }
        }
        return out.toString();
    }

    private static String detail(String title, String summary, Map<String, Object> report, Map<String, Object> fields) {
        var text = new StringBuilder(title).append('\n').append(summary);
        Map<String, Object> remaining = new LinkedHashMap<>(fields);
        section(text, remaining, "USB information",
                "usb_devices usb_vid_pid usb_profile usb_static_grade usb_slot usb_role usb_permission usb_speed_code");
        section(text, remaining, "Camera capabilities", "model camera_type firmware_bytes sensor_width_px sensor_height_px "
                + "chip_width_mm chip_height_mm pixel_width_um pixel_height_um chip_pixel_depth_bits adc_bits effective_area "
                + "overscan_area color color_sdk_return bayer_sdk_return bayer_output bayer_source read_modes bins "
                + "raw8 raw16 live single sdk_debayer cooler exposure_us gain offset usb_traffic");
        section(text, remaining, "Capture settings", "capture_settings read_mode stream_mode configured_roi roi_readback "
                + "transfer_bits channels");
        section(text, remaining, "Setup and start-of-LIVE fields",
                "exposure_setting_us gain_setting offset_setting usb_traffic_setting "
                + "exposure_readback_us gain_readback offset_readback usb_traffic_readback");
        section(text, remaining, "Capture statistics", "capture_status frame_polling raw16_frame_polling sdk_request_bytes "
                + "memory_peak_bytes memory_budget_bytes buffer_state first_frame_ms frame_width_px frame_height_px frame_bits "
                + "frame_channels frame_payload_bytes acquired_frames displayed_frames last_frame_elapsed_ms raw16_last_frame_elapsed_ms "
                + "consecutive_frame_errors sdk_fps display_fps process_cpu_pct process_pss_bytes preview_state raw_saved png_saved");
        text.append("\n[App and environment]\n").append(json(remaining, 0)).append('\n');
        var rest = new LinkedHashMap<>(report);
        rest.remove("fields");
        text.append("\n[Report input and event history]\n").append(json(rest, 0)).append('\n');
        return text.toString();
    }

    private static void section(StringBuilder text, Map<String, Object> fields, String title, String keys) {
        Map<String, Object> selected = new LinkedHashMap<>();
        for (String name : keys.split(" ")) selected.put(name, fields.remove(name));
        text.append("\n[").append(title).append("]\n").append(json(selected, 0)).append('\n');
    }

    private static String sanitize(String input, int limit) {
        if (input == null || input.isEmpty()) return "";
        String bounded = input.substring(0, Math.min(input.length(), Math.max(256, limit * 4)));
        String text = PRIVATE.matcher(bounded).replaceAll("[redacted]").replaceAll("[\\p{Cc}&&[^\\n\\t]]", "");
        return text.substring(0, Math.min(text.length(), limit));
    }

    private static Object publicValue(Object value) {
        if (value instanceof String text) return sanitize(text, 240);
        if (value instanceof Number n) return Double.isFinite(n.doubleValue()) ? n : null;
        if (value instanceof Boolean b) return b;
        if (value instanceof List<?> list) {
            List<Object> result = new ArrayList<>();
            for (Object item : list.subList(0, Math.min(list.size(), 64))) result.add(publicValue(item));
            return result;
        }
        if (value instanceof Map<?, ?> input) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (var entry : input.entrySet()) {
                if (entry.getKey() instanceof String key && key.matches("[a-z][a-z0-9_]{0,39}")) {
                    out.put(key, publicValue(entry.getValue()));
                }
            }
            return out;
        }
        return null;
    }

    private static Object publicField(String key, Object value) {
        Pattern expected = switch (key) {
            case "app_version" -> APP_VERSION;
            case "sdk_headers", "sdk_runtime" -> SDK_VERSION;
            case "sdk_archive_sha256", "sdk_static_library_sha256" -> SHA256;
            default -> null;
        };
        if (expected == null) return publicValue(value);
        return value instanceof String s && s.length() <= 100 && expected.matcher(s).matches() ? s : null;
    }

    private static Map<String, Object> map(Object... items) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < items.length; i += 2) result.put((String) items[i], items[i + 1]);
        return result;
    }

    private static String json(Object value) {
        return json(value, -1);
    }

    private static String json(Object value, int indent) {
        if (value == null) return "null";
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        int child = indent < 0 ? -1 : indent + 1;
        String line = indent < 0 ? "" : "\n" + "  ".repeat(child);
        String end = indent < 0 ? "" : "\n" + "  ".repeat(indent);
        if (value instanceof Map<?, ?> map) {
            if (map.isEmpty()) return "{}";
            List<String> members = new ArrayList<>();
            for (var entry : map.entrySet()) members.add(json(entry.getKey()) + (indent < 0 ? ":" : ": ")
                    + json(entry.getValue(), child));
            return "{" + line + String.join("," + line, members) + end + "}";
        }
        if (value instanceof List<?> list) {
            if (list.isEmpty()) return "[]";
            List<String> members = new ArrayList<>();
            for (Object item : list) members.add(json(item, child));
            return "[" + line + String.join("," + line, members) + end + "]";
        }
        String input = value.toString();
        StringBuilder text = new StringBuilder("\"");
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (ch == '\\' || ch == '"') text.append('\\').append(ch);
            else if (ch < 0x20 || Character.isSurrogate(ch)) text.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
            else text.append(ch);
        }
        return text.append('"').toString();
    }

    private DiagnosticReport() {}
}
