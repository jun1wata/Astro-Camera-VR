package com.jun1wata.astrocameravr;

import java.util.LinkedHashMap;
import java.util.Map;

/** One worker-owned cache per camera session. Times are elapsed realtime in milliseconds. */
final class DiagnosticSettings {
    private static final class Setting {
        Map<String, Object> initialSetting;
        Map<String, Object> firstObservation;
        Map<String, Object> initialReadback;
        Map<String, Object> latestUserRequest;
        Map<String, Object> latestSetting;
        Map<String, Object> latestReadback;
        Map<String, Object> lastValidReadback;
        Map<String, Object> lastApplied;
        Map<String, Object> applicationState;
    }

    private final Map<String, Setting> settings = new LinkedHashMap<>();

    void userRequest(String key, Object value, long now) {
        var request = new LinkedHashMap<String, Object>();
        request.put("value", value);
        request.put("elapsed_realtime_ms", now);
        setting(key).latestUserRequest = request;
    }

    void sdkSetting(String key, Object requested, Integer result, String api, String source, long now) {
        Setting value = setting(key);
        var attempt = new LinkedHashMap<String, Object>();
        attempt.put("requested", requested);
        attempt.put("sdk_result", result == null ? null : Integer.toUnsignedLong(result));
        attempt.put("api", api);
        attempt.put("source", source);
        attempt.put("elapsed_realtime_ms", now);
        attempt.put("applied_elapsed_realtime_ms", result != null && result == 0 ? now : null);
        if (value.initialSetting == null) value.initialSetting = attempt;
        value.latestSetting = attempt;
        if (result != null && result == 0) value.lastApplied = attempt;
    }

    void sdkReadback(String key, Object measured, Long result, String api, long now) {
        Setting value = setting(key);
        var reading = new LinkedHashMap<String, Object>();
        reading.put("value", measured);
        reading.put("sdk_result", result);
        reading.put("api", api);
        reading.put("elapsed_realtime_ms", now);
        if (value.firstObservation == null) value.firstObservation = reading;
        if (value.initialReadback == null && value.initialSetting != null && value.latestSetting == value.initialSetting) {
            value.initialReadback = reading;
        }
        value.latestReadback = reading;
        if (measured != null) value.lastValidReadback = reading;
    }

    void applicationState(String key, String requested, String applied, long now) {
        Setting value = setting(key);
        value.applicationState = Map.of("requested", requested, "applied", applied, "elapsed_realtime_ms", now);
        if (value.initialSetting == null) value.initialSetting = value.applicationState;
    }

    Map<String, Object> snapshot() {
        var output = new LinkedHashMap<String, Object>();
        for (var entry : settings.entrySet()) {
            Setting value = entry.getValue();
            var fields = new LinkedHashMap<String, Object>();
            fields.put("initial_setting", value.initialSetting);
            fields.put("first_observation", value.firstObservation);
            fields.put("initial_readback", value.initialReadback);
            fields.put("latest_user_request", value.latestUserRequest);
            fields.put("latest_sdk_setting", value.latestSetting);
            fields.put("latest_sdk_readback", value.latestReadback);
            fields.put("last_valid_readback", value.lastValidReadback);
            fields.put("last_applied_sdk_setting", value.lastApplied);
            fields.put("application_display_state", value.applicationState);
            output.put(entry.getKey(), fields);
        }
        return output;
    }

    private Setting setting(String key) {
        return settings.computeIfAbsent(key, ignored -> new Setting());
    }
}
