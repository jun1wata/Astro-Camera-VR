package com.jun1wata.astrocameravr;

import java.util.Map;
import java.util.List;

public final class DiagnosticReportSelfTest {
    public static void main(String[] args) {
        var log = new CameraDiagnostics();
        log.reset(0);
        log.add("model_identity", "ok", 0L, 1, 1, "QHY5III174M-SERIAL1234");
        log.add("live_frame_stall", "failed", 4294967295L, 100, 20, "consecutive_errors");
        var report = DiagnosticReport.create(Map.of("model", "QHY5III174M-SERIAL1234",
                        "device_model", "Quest 3", "usb_vid_pid", "1618:0175", "frame_bits", 8),
                log.snapshot(), log.dropped(), log.firstFailure(), log.lastSuccess(), 5, "",
                "", "", "接続失敗\nemail=a@example.test\nserial: SERIAL1234\nIP 192.168.1.2\n"
                        + "path=C:\\Users\\Private\\secret\nSSID: privatewifi\nfd=54\n".repeat(60), true);
        for (String value : new String[]{report.markdown(), report.text(), report.json(), report.url()}) {
            assert !value.contains("SERIAL1234") && !value.contains("192.168") && !value.contains("example.test");
            assert !value.contains("privatewifi") && !value.contains("Private") && !value.contains("fd=54");
        }
        assert report.json().contains("\"schema_version\":1") && report.json().contains("\"source\":\"simulated_sdk\"");
        assert report.json().contains("\"frame_bits\":{\"value\":8,\"state\":\"available\"}");
        assert report.json().contains("\"adc_bits\":{\"value\":null,\"state\":\"unavailable\"}");
        assert report.json().contains("接続失敗");
        assert report.url().equals("https://github.com/jun1wata/Astro-Camera-VR/issues/new");
        String decoded = report.markdown();
        assert decoded.contains("Live capture stopped") && decoded.contains("live_frame_stall");
        for (int i = 0; i < DiagnosticReport.OUTCOMES.size(); i++) {
            var other = DiagnosticReport.create(Map.of("model", "qhy5iii174m"), java.util.List.of(), 0,
                    null, null, i, "", "", "", "", false);
            assert other.markdown().contains(DiagnosticReport.OUTCOMES.get(i));
            assert other.json().contains("QHY5III174M") && other.json().contains("\"source\":\"device\"");
        }
        verifyCurrentReport();
        System.out.println("Diagnostic exports, privacy, unavailable values, URL and user outcomes PASS");
    }

    private static void verifyCurrentReport() {
        var settings = new DiagnosticSettings();
        settings.sdkReadback("gain", 30.0, null, "GetQHYCCDParam(GAIN)", 10);
        settings.sdkSetting("gain", 20.0, 0, "SetQHYCCDParam", "initial_batch", 20);
        settings.sdkReadback("gain", 20.0, null, "GetQHYCCDParam(GAIN)", 22);
        settings.sdkReadback("offset", 20.0, null, "GetQHYCCDParam(OFFSET)", 11);
        settings.sdkSetting("offset", 25.0, 0, "SetQHYCCDParam", "initial_batch", 20);
        settings.sdkSetting("exposure", 20000.0, 0, "SetQHYCCDParam", "initial_batch", 20);
        settings.sdkSetting("usb_traffic", 10, 0, "SetQHYCCDParam", "restore", 21);
        for (var entry : Map.of("exposure", 5693.0, "gain", 129.0, "usb_traffic", 13.0).entrySet()) {
            settings.userRequest(entry.getKey(), entry.getValue(), 30);
            settings.sdkSetting(entry.getKey(), entry.getValue(), 0, "SetQHYCCDParam", "user", 31);
            settings.sdkReadback(entry.getKey(), entry.getValue(), null, "GetQHYCCDParam", 32);
        }
        var values = new java.util.LinkedHashMap<String, Object>(Map.ofEntries(
                Map.entry("app_version", "0.2.8.8-stage2.8.8"), Map.entry("version_code", 32),
                Map.entry("sdk_headers", "24.11.20.16"), Map.entry("sdk_runtime", "24.11.20.15"),
                Map.entry("sdk_archive_sha256", "1234abcd".repeat(8)),
                Map.entry("usb_vid_pid", "1618:0586"), Map.entry("model", "QHY5III585C"),
                Map.entry("color", "COLOR"), Map.entry("sensor_width_px", 3840), Map.entry("sensor_height_px", 2160),
                Map.entry("configured_roi", Map.of("width", 1280, "height", 720, "x", 1280, "y", 720)),
                Map.entry("frame_bits", 8), Map.entry("frame_channels", 1), Map.entry("bayer_output", "RGGB"),
                Map.entry("sdk_fps", 15.32), Map.entry("display_fps", 14.87), Map.entry("capture_status", "LIVE"),
                Map.entry("capture_settings", settings.snapshot())));
        var report = DiagnosticReport.create(values, List.of(), 0, null, null, -1, "585C label", "Powered hub",
                "External 12 V", "Replug then start. 10.20.30.40 2001:db8::12 1a:2b:3c:4d:5e:6f\n"
                        + "SDK ID: QHY5III585C-SERIAL999\nusername: PrivateUser\nsdk runtime note 24.11.20.15\n", false);
        String body = report.markdown();
        assert body.equals(report.markdown());
        assert report.text().contains(body);
        assert report.content(0).equals(body) && report.content(1).equals(report.text()) && report.content(2).equals(report.json());
        for (String output : List.of(body, report.text(), report.json())) {
            assert output.contains("0.2.8.8-stage2.8.8") && output.contains("24.11.20.15");
            assert output.contains("585C label") && output.contains("Powered hub") && output.contains("External 12 V");
            assert output.contains("Replug then start.");
            assert !output.contains("10.20.30.40") && !output.contains("2001:db8")
                    && !output.contains("1a:2b:3c:4d:5e:6f") && !output.contains("PrivateUser") && !output.contains("SERIAL999");
        }
        assert body.contains("Outcome: Other") && body.contains("Current exposure: 5693 us");
        assert body.contains("Current gain: 129") && body.contains("Current USB Traffic: 13");
        assert body.contains("Current ROI: 1280 x 720 at 1280,720") && body.contains("Sensor resolution: 3840 x 2160");
        assert body.contains("MONO/COLOR: COLOR") && body.contains("Bayer pattern: RGGB");
        assert body.contains("Frame format: RAW8 / 1 ch") && body.contains("Capture status: LIVE");
        assert body.contains("SDK FPS: 15.32") && body.contains("Display FPS: 14.87");
        assert body.contains("First failure: Unavailable") && body.contains("Last successful stage: Unavailable");
        assert report.json().contains("\"outcome_code\":\"other\"") && report.json().contains("24.11.20.16");
        assert report.json().contains("\"sdk_archive_sha256\":{\"value\":\"" + "1234abcd".repeat(8));
        assert report.text().contains("[USB information]\n{\n  \"usb_devices\": {\n    \"value\": null");
        assert report.text().contains("[Camera capabilities]") && report.text().contains("[Capture statistics]");
        assert report.text().contains("[Report input and event history]");
        assert report.json().contains("\"initial_setting\":{\"requested\":20000.0,\"sdk_result\":0");
        assert report.json().contains("\"first_observation\":{\"value\":30.0");
        assert report.json().contains("\"initial_readback\":{\"value\":20.0");
        assert report.json().contains("\"latest_user_request\":{\"value\":129.0,\"elapsed_realtime_ms\":30}");
        assert report.json().contains("\"applied_elapsed_realtime_ms\":31");
        assert report.json().contains("\"value\":20.0,\"sdk_result\":null,\"api\":\"GetQHYCCDParam(OFFSET)\",\"elapsed_realtime_ms\":11");
        settings.userRequest("gain", 147.0, 60);
        settings.sdkSetting("gain", 147.0, 0, "SetQHYCCDParam", "live_user", 61);
        settings.sdkReadback("gain", null, 4294967295L, "GetQHYCCDParam(GAIN)", 62);
        values.put("capture_settings", settings.snapshot());
        values.put("sdk_headers", "10.0.0.2 user=PrivateUser");
        var unavailable = DiagnosticReport.create(values, List.of(), 0, null, null, 0, "", "", "", "", false);
        assert unavailable.markdown().contains("Current gain: Unavailable");
        assert unavailable.json().contains("\"last_valid_readback\":{\"value\":129.0");
        assert unavailable.json().contains("\"latest_sdk_readback\":{\"value\":null,\"sdk_result\":4294967295");
        assert unavailable.json().contains("\"sdk_headers\":{\"value\":null");
        assert unavailable.json().contains("\"outcome_code\":\"working\"");
        String longInput = "再現手順".repeat(300);
        var bounded = DiagnosticReport.create(values, List.of(), 0, null, null, 8,
                "試験用筐体".repeat(12), "ハブ".repeat(35), "外部電源".repeat(20), longInput, false);
        assert bounded.url().equals("https://github.com/jun1wata/Astro-Camera-VR/issues/new");
        assert bounded.markdown().contains(longInput) && bounded.json().contains(longInput);
    }
}
