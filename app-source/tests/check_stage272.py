"""Check USB Traffic's UI, IPC, worker, and SDK boundaries."""

from pathlib import Path
import re
from xml.etree import ElementTree

base = Path(__file__).resolve().parents[1]
java = base / "app/src/main/java/com/jun1wata/astrocameravr"
ui = (java / "MainActivity.java").read_text(encoding="utf-8")
worker = (java / "CaptureService.java").read_text(encoding="utf-8")
adapter = (base / "camera-adapter/qhy/camera.cpp").read_text(encoding="utf-8")

assert 'getSharedPreferences("camera_settings", MODE_PRIVATE)' in ui
assert 'TrafficSetting.restore(cameraPreferences.getInt(TRAFFIC_PREFERENCE, TrafficSetting.DEFAULT))' in ui
assert '.putInt(TRAFFIC_PREFERENCE, value).apply()' in ui
assert 'if (trafficSelection >= 0) saveTrafficPreference(trafficSelection)' in ui
assert 'if (user && !disconnectPending) saveTrafficPreference(requested)' in ui
assert 'connectSettings.putInt("trafficPreference", savedTraffic)' in ui
assert 'TrafficSetting.restore(data.getInt("trafficPreference", TrafficSetting.DEFAULT))' in worker
print("Traffic persistence contract PASS: offline selection and accepted setting only")

controls = ui.split("private void addTrafficControls(", 1)[1].split("private static void appendPanelBounds(", 1)[0]
progress, release = controls.split("public void onStopTrackingTouch(", 1)
assert 'trafficSelection = trafficChoices[progress]' in progress
assert 'if (!trafficDragging)' in progress and 'main.postDelayed(finishTrafficInput, 250)' in progress
assert 'requestTraffic();' in release and 'trafficApply' not in ui
assert 'interactive || (live && trafficRequests.inFlight())' in ui
assert 'link.transmit(SET_TRAFFIC, data)' in ui
assert 'if (!trafficReady) return;' in ui
assert 'trafficRequests.complete(data.getLong("trafficToken"))' in ui
print("Traffic slider and IPC contract PASS: release applies, live edits and tokened latest request")

flow = worker.split("private TrafficWrite writeTraffic(", 1)[1].split("private void retireIfTrafficUsbLost(", 1)[0]
sdk_set = flow.index("camera.setTraffic(requested)")
assert flow.index("live || stillLive || retiring || disconnectRequested") < sdk_set
assert flow.index("TrafficSetting.allows(requested") < sdk_set
assert flow.index("!present() || checkFd() != 0 || disconnectRequested || detached") < sdk_set
assert not any(value in flow for value in ("camera::stopLive", "camera::beginLive", "stop(\"", "begin("))
assert worker.count("camera.setTraffic(") == 1
assert 'case STOP ->' in worker and 'stop("user")' in worker
native_set = adapter.split("Result Camera::set(", 1)[1].split("double Camera::get(", 1)[0]
assert native_set.index("streaming_ && id == CONTROL_USBTRAFFIC") < native_set.index("SetQHYCCDParam")
assert native_set.index("controls(id, limits)") < native_set.index("SetQHYCCDParam")
print("Traffic stop and SDK range contract PASS: writes only when stopped and supported")

receive = worker.split("private boolean receive(", 1)[1].split("private void armShutdownDeadline(", 1)[0]
assert receive.index('if (command == STOP && !saving.get()) userStopRequested = true;') < receive.index("worker.post")
assert receive.index('disconnectRequested = true;') < receive.index("worker.post")
assert 'return !disconnectRequested && !userStopRequested && !retiring && present();' in worker
change = worker.split("private void changeTraffic(", 1)[1].split("private boolean mayResumeTraffic(", 1)[0]
for gate in ("stillLive", "saving.get()", "pendingRoiStart", "trafficChange != null", "TrafficSetting.allows"):
    assert change.index(gate) < change.index("TrafficRestart.run")
assert change.index('stop("traffic")') < change.rindex("writeTraffic(requested)") < change.index("beginTrafficLive(change)")
frame = worker.split("private void getFrame()", 1)[1].split("private void collectHistogram(", 1)[0]
assert frame.index("configuredFormat.matches(metadata)") < frame.index("FIRST_VALID_FRAME")
assert 'finishTrafficChange(false, "FIRST_FRAME_TIMEOUT"' in frame
assert 'data.putBoolean("live", live || serLive() || (trafficChange != null' in worker
print("Traffic restart contract PASS: safety gates, interruption, preview retention and first valid frame")

refresh = ui.split("private void refreshTrafficControls(", 1)[1].split("private boolean canCapture(", 1)[0]
assert 'R.string.traffic_label, trafficSelection' in refresh and 'R.string.traffic_bounds' in refresh
assert '"\\n"' not in refresh and 'trafficReadback' not in refresh and 'trafficWarning' not in refresh
assert re.findall(r"panel\.addView\((\w+)\);", controls) == ["trafficLabel", "trafficSlider"]
assert controls.count("panel.addView(") == 2 and "button(" not in controls
assert "View.GONE" not in controls and "View.INVISIBLE" not in controls
assert 'new LinearLayout(' not in controls
assert "action(STOP," not in ui and "transmit(STOP," not in ui
assert all(symbol not in ui for symbol in ("captureStart", "canStartCapture", "startCapture"))
assert re.search(r"addTrafficControls\(panel\);\s+brightnessStatus = label\(\"\"\);\s+panel\.addView\(brightnessStatus\);", ui)
assert "originalStop" not in ui and 'measureButton("LIVE STOP")' not in ui
assert "new Spinner(" not in ui
state = ui.split("case STATE ->", 1)[1].split("case LIVE_CONTROL_INFO ->", 1)[0]
assert "buttons();" in state and "addView(" not in state and "button(" not in state
for locale, brightness, disconnect_label in (("values", "Display brightness", "Disconnect"), ("values-ja", "表示 明るさ", "切断")):
    strings = ElementTree.parse(base / f"app/src/main/res/{locale}/ui_strings.xml")
    values = {entry.get("name"): entry.text for entry in strings.getroot()}
    assert values["brightness"].strip('"') == brightness and values["button_disconnect"].strip('"') == disconnect_label
    assert {"traffic_sdk_value", "traffic_requested", "traffic_sdk_result", "traffic_stop", "traffic_start"}.isdisjoint(values)
    assert values["traffic_mismatch"] and values["traffic_change_failed"]
print("Traffic compact UI contract PASS: Brightness immediately follows the Traffic slider; no Start or Stop button in either locale")

auto_start = ui.split("private void maybeAutoStart()", 1)[1].split("private Bundle cameraInputs()", 1)[0]
assert "link.autoStartSent" in auto_start and "|| live ||" in auto_start
assert 'action(START, settings, AppText.get(R.string.live_auto_start));' in auto_start and ui.count("action(START,") == 1
assert 'if (!opened || live || retiring || disconnectRequested || pendingRoiStart != null) return;' in worker
result = ui.split("private void receiveTrafficResult(", 1)[1].split("private void showTrafficChoices(", 1)[0]
assert 'trafficReadback = data.getDouble("readback", Double.NaN)' in result
assert "if (!disconnectPending) showTrafficWarning(" in result and "status.setText(warning)" in result
assert 'camera.getTraffic()' in worker and 'log.add("USB_TRAFFIC_RESULT' in worker
disconnect = worker.split("private void disconnect()", 1)[1].split("private void releaseHealthy()", 1)[0]
assert disconnect.index('stop("disconnect")') < disconnect.index("releaseHealthy()")
assert disconnect.index("releaseHealthy()") < disconnect.index('retire("DISCONNECT complete"')
print("Traffic recovery and shutdown contract PASS: auto-start, error notice and Stop before USB release")
