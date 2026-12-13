"""Check Android message fields against both ends of the source contract."""

from pathlib import Path
import re
from xml.etree import ElementTree

PROJECT = Path(__file__).resolve().parents[1]
JAVA = PROJECT / "app/src/main/java/com/jun1wata/astrocameravr"


def load(name):
    return (JAVA / (name + ".java")).read_text(encoding="utf-8")


def fields(text, operation):
    pattern = rf'\.{operation}(IntArray|Int|Long|Boolean|Double|Parcelable|String)\("([^"]+)"'
    return {key: kind for kind, key in re.findall(pattern, text)}


def check(writes, reads):
    for key, kind in reads.items():
        assert writes.get(key) == kind, (key, kind, writes.get(key))


capture = load("CaptureService")
activity = load("MainActivity")
histogram = load("RgbHistogram")
histogram_view = load("RgbHistogramView")
wire = load("Wire")
histogram_fields = {
    "bins": "IntArray", "cells": "Int", "histogramNs": "Long", "jniNs": "Long",
    "sentNs": "Long", "intervalMs": "Long", "epoch": "Int", "frame": "Long", "trial": "Long",
    "monochrome": "Boolean",
}
writes = fields(histogram, "put")
writes["sentNs"] = fields(capture, "put")["sentNs"]
assert writes == histogram_fields
assert fields(histogram_view, "get") == histogram_fields
check(fields(capture.split("private void previewFrame", 1)[1].split("private long gammaRawChecksum", 1)[0], "put"),
      {"token": "Int", "w": "Int", "h": "Int", "zoomTrial": "Long", "gamma": "Int", "zoomScale": "Double"})
assert '.putParcelable("memory", candidate)' in capture
assert 'getParcelable("memory", SharedMemory.class)' in activity
assert "SharedMemory.unmap" in activity and "memory.mapReadOnly()" in activity
assert "source.transmit(ACK" in activity and "case ACK" in capture
assert "if (link == this) process" in activity
assert "HISTOGRAM_VISIBLE" in wire and "case HISTOGRAM_VISIBLE" in capture
assert "reply(HISTOGRAM" in capture and "case HISTOGRAM" in activity
message_ids = dict(re.findall(r"\b([A-Z_]+)\s*=\s*(\d+)", wire))
assert len({message_ids[name] for name in ("HISTOGRAM", "HISTOGRAM_VISIBLE", "FRAME", "ACK", "MEMORY")}) == 5
print("IPC source contract PASS: histogram field types, preview metadata, read-only shared memory and frame ACK")
assert 'String GENERATION = "generation"' in wire
assert "settings.putLong(GENERATION, generation)" in activity and "message.putLong(GENERATION, generation)" in activity
assert "data.getLong(GENERATION) != source.generation" in activity
assert "generation != data.getLong(GENERATION)" in capture and "data.putLong(GENERATION, generation)" in capture
assert "getLongExtra(GENERATION" in activity and ".putExtra(GENERATION, usbSession.generation())" in activity
assert "if (!source.boot() || source.bootComplete) return;" in activity
assert "usbSession.bootExited(source.generation" in activity
assert "UsbSession.mayOpen" in capture and "connection = usb.openDevice(device)" in capture
assert "camera.identify(identity)" in capture and "configure(identity)" in capture
assert "CameraCapabilities.readQhy" not in capture.split("private void getFrame()", 1)[1]
print("IPC connection contract PASS: generation on permission, OPEN, commands and replies; separate USB Open")

assert 'data.putLong("centerRevision", zoomRevisions.center())' in activity
assert 'long centerRevision = data.getLong("centerRevision")' in capture
assert 'revision > zoomRevision' in capture and 'data.getLong("trial") == trial' in capture
assert 'data.getLong("zoomRevision") != zoomInFlight' in activity
assert 'zoomRevisions.acceptFrame(frame.getLong("zoomRevision"))' in activity
assert 'zoomRevisions.centerPendingIn(frameRevision)' in activity
touch_dispatch = activity.split('public boolean dispatchTouchEvent', 1)[1].split('dispatchGenericMotionEvent', 1)[0]
assert touch_dispatch.index('preview.handleZoomPress') < touch_dispatch.index('super.dispatchTouchEvent')
generic_dispatch = activity.split('public boolean dispatchGenericMotionEvent', 1)[1].split('dispatchKeyEvent', 1)[0]
assert generic_dispatch.index('preview.handleZoomScroll') < generic_dispatch.index('preview.handleZoomPress')
assert generic_dispatch.index('preview.handleZoomPress') < generic_dispatch.index('super.dispatchGenericMotionEvent')
handler = activity.split('boolean handleZoomPress', 1)[1].split('private boolean zoomHit', 1)[0]
assert handler.index('if (!starts)') < handler.index('ZoomPress.Decision decision') < handler.index('selectZoomCenter')
assert 'getLocationInWindow(windowOrigin)' in handler and 'picture.pick(x, y)' in handler
assert 'case FRAME ->' in activity and 'finally {' in activity and 'source.transmit(ACK' in activity
print("IPC zoom-center contract PASS: press before View dispatch, scroll order, revision filtering and frame ACK")
publish = capture.split('private void publishPreviewSize()', 1)[1].split('private void previewMemoryFailure', 1)[0]
assert 'previewLease.inFlight()' in publish and 'layout.bytes()' in publish
assert publish.index('reply(MEMORY, memory)') < publish.index('closePreview()') < publish.index('previewLease.publish()')
assert 'ack.putLong(FORMAT_GENERATION, data.getLong(FORMAT_GENERATION))' in activity
assert 'previewLease.acknowledge(format, data.getInt("token"))' in capture
assert 'source.pixels != null && (live || serRecording) && matchesFormat(source, data)' in activity
assert 'PreviewLease.isNewer(incoming, source.formatGeneration)' in activity and 'bytes != memory.getSize()' in activity
assert 'if (source.mapping != null) SharedMemory.unmap(source.mapping)' in activity
assert 'catch (ErrnoException | OutOfMemoryError' in publish and 'finally {' in publish
print("IPC format contract PASS: generation, ACK before replacement, capacity, stale messages and rollback")

assert 'camera.configure(true, false, false, 0, 0' in capture
assert 'case ROI_INFO -> receiveRoiInfo(data)' in activity and 'reply(ROI_INFO, data)' in capture
assert 'case ROI_SAVING ->' in activity and 'reply(ROI_SAVING, saved)' in capture
assert all('putInt("' + k + '"' in activity and 'getInt("' + k + '"' in capture for k in ('roiWidth', 'roiHeight'))
assert 'roiRequested == null) return' in activity
assert 'new RoiButtons(this, this::selectRoi)' in activity
assert 'panel.addView(label(AppText.get(R.string.roi_label)))' in activity and 'panel.addView(roiButtons)' in activity
assert 'new Spinner(' not in activity and 'mode.setVisibility(View.INVISIBLE)' not in activity
assert 'roiDropdown' not in activity and 'zoomStatus' not in activity and 'updateZoomLabel' not in activity
assert 'roiButtons' not in touch_dispatch and 'roiButtons' not in generic_dispatch
disconnect = activity.split('private void serviceGone(', 1)[1].split('private void ', 1)[0]
assert all(clear in disconnect for clear in ('roiApplied = null;', 'roiRequested = null;', 'roiOptions = List.of();'))
buttons = load("RoiButtons")
assert 'extends ViewGroup' in buttons and 'button.setOnClickListener' in buttons
assert 'slotMeasure.measure(widthSpec, heightSpec)' in buttons and 'setMeasuredDimension(width, height)' in buttons
assert 'button.setSelected(selected)' in buttons and 'button.setEnabled(enabled)' in buttons
assert '0xff1565c0' in buttons and '0xff314f72' in buttons and 'Color.WHITE' in buttons
assert all(word not in buttons for word in ('PopupWindow', 'addContentView', 'setOnTouchListener'))
assert 'data.getInt("rowStrideBytes")' in activity and 'data.getInt("sharedMemoryBytes")' in activity
assert 'memory.putInt("rowStrideBytes"' in capture and 'memory.putInt("sharedMemoryBytes"' in capture
assert 'data.putLong("frameSequence", successes)' in capture
check(fields(capture, "put"), {"roiOptions": "IntArray", "roiMemoryReadyRequired": "Boolean"})
check(fields(activity, "put"), {"roiMemoryReady": "Boolean", "roiWidth": "Int", "roiHeight": "Int"})
select = activity.split('private void selectRoi(', 1)[1].split('private String roiButtonBlockReason(', 1)[0]
assert 'link.transmit(ROI_CHANGE, settings)' in select
assert select.index('option.size().equals(roiApplied)') < select.index('link.transmit(ROI_CHANGE, settings)')
assert all(word not in select for word in ('DISCONNECT', 'CONNECT', 'action('))
start = capture.split('private void start(', 1)[1].split('private void begin(', 1)[0]
assert start.index('requested.equals(configuredFormat.roi())') < start.index('begin(data)') < start.index('camera.changeRoi')
assert 'pendingRoiStart != null' in start and 'if (!previewLease.inFlight()) applyPendingRoi()' in start
assert 'publishPreviewSize(true)' in start and 'pendingRoiMapping = previewLease.nextGeneration()' in start
ack = capture.split('case ACK ->', 1)[1].split('case DISPLAY', 1)[0]
assert ack.index('PreviewLease.matches(format, pendingRoiMapping)') < ack.index('begin(start)')
assert 'applyPendingRoi()' in ack
mapped = activity.split('private void receiveMemory(', 1)[1].split('private void ', 1)[0]
assert mapped.index('source.formatGeneration = incoming') < mapped.index('source.transmit(ACK, ready)')
assert 'roiStartTimeout' in start and 'ROI_APPLY_FAILED' in start and 'abandon(AppText.get(R.string.roi_change_failed)' in start
assert 'LIVE_START_CONFIRMED' in capture
print("IPC ROI contract PASS: connection-scoped candidates, stopped START selection, frame/mapping ACK, failure gate")

assert 'savedPreviewButton = button(buttons, AppText.get(R.string.button_preview), this::openSavedPreview);' in activity
actions = activity.split('LinearLayout buttons = new LinearLayout(this);', 1)[1].split('ScrollView scroll', 1)[0]
assert actions.index('connect = button') < actions.index('disconnect = button') < actions.index('savedPreviewButton = button')
assert actions.index('savedPreviewButton = button') < actions.index('R.string.diag_button') < actions.index('R.string.license_button')
assert 'savedPreviewButton.setLayoutParams(new LinearLayout.LayoutParams(0, -2, .85f));' in actions
assert 'diagnostic.setLayoutParams(new LinearLayout.LayoutParams(0, -2, .55f));' in actions
assert 'licenses.setLayoutParams(new LinearLayout.LayoutParams(0, -2, .60f));' in actions
assert 'connect.setLayoutParams(' not in actions and 'disconnect.setLayoutParams(' not in actions
assert 'diagnostic.setEnabled(' not in activity and 'licenses.setEnabled(' not in activity
assert 'addSavedPreviewButton' not in activity and '"LIVE STOP"' not in activity
assert 'maybeAutoStart();' in activity and 'link.autoStartSent' in activity
assert 'addSaveButtons(panel)' in activity and 'save16 = button(row,' in activity
assert 'save8 = button(' not in activity and 'ejectButton = button(flatRow,' not in activity
assert activity.count('ejectButton = button(row,') == 1
dialog = activity.split('private void driveClosed()', 1)[1].split('private void serBlocked', 1)[0]
assert dialog.index('.setPositiveButton(android.R.string.ok') < dialog.index('remove("captureDrive")') < dialog.index('ACTION_INTERNAL_STORAGE_SETTINGS')
assert 'save16.setEnabled(canCapture() && raw16Available)' in activity
check(fields(activity, "put"), {"saveBits": "Int"})
check(fields(capture, "put"), {"raw16Available": "Boolean"})
assert 'if (stop("roi") && !disconnectRequested) start(resume)' in capture
assert 'live && trafficChange == null && successes > 0 && !stalled && !saving.get() && !disconnectRequested' in capture
assert 'disconnectRequested = true;' in capture.split('private boolean receive(', 1)[1].split('private void command(', 1)[0]
assert 'if ((live && !stop("disconnect")) || !stopStill("disconnect") || retiring) return;' in capture
still = capture.split('private void startStill(', 1)[1].split('private void copyPayload(', 1)[0]
assert still.index('stop("raw16")') < still.index('camera.setCaptureBits(16)') < still.index('camera.allocateStillBuffer')
assert still.index('stillFormat.matches(stillMetadata)') < still.index('finishStill(pixels, "")')
assert still.index('stopStill("capture")') < still.index('camera.setCaptureBits(8)') < still.index('begin(resume)')
assert 'if (disconnectRequested) return;' in still and 'camera.releaseStillBuffer()' in still
# A RAW16 still must not publish live frames; SER may do so only in its guarded branch.
ser_live = still.split('if (valid && ser != null) {', 1)[1].split('if (valid) {', 1)[0]
assert 'ser.offer(stillBuffer, acquired);' in ser_live
assert ser_live.count('previewFrame(') == 1 and 'return;' in ser_live
assert still.count('previewFrame(') == 1
assert all(word not in still for word in ('reply(FRAME', 'reply(MEMORY'))
assert 'if (retiring || terminalAfterWrite != null) return;' in still
assert 'if (!writerActive) retire("DISCONNECT complete", AppText.get(R.string.capture_ended))' in capture
state_handler = activity.split("case STATE ->", 1)[1].split("case LIVE_CONTROL_INFO ->", 1)[0]
assert state_handler.index("long previousLiveTrial = liveTrial;") < state_handler.index("liveTrial = (live || serRecording)")
assert "preview.zoomRevisions.transition(wasLive, previousLiveTrial, live, liveTrial)" in state_handler
assert "if (startsLiveTrial)" in state_handler
assert 'if (frame.getLong("zoomTrial") != liveTrial) return;' in activity
print("IPC capture contract PASS: automatic LIVE, stop/restart ROI, save exclusivity, RAW16 restore and disconnect priority")

saved = load("SavedPreview")
store = load("GalleryStore")
assert 'savedPreviewButton.setEnabled(!pending && !live && !roiSaving && !disconnectPending' in activity
assert 'connect.setEnabled(!pending && !savedPreview.blocksConnect())' in activity
assert 'savedPreview.closeForConnect' in activity and 'swapSavedPane(false)' in activity
assert 'if (savedPaneAttached)' in touch_dispatch and 'if (savedPaneAttached)' in generic_dispatch
assert 'page == Page.IMAGE && image.handle' in saved and 'page == Page.WORKING || page == Page.CLOSING' in saved
assert 'if (page != Page.CONFIRM) return;' in saved and '() -> operate(requested, moving, kind)' in saved
assert 'current(request)' in saved and 'epoch++;' in saved and 'reading.cancel(true)' in saved
assert 'QhyCamera' not in saved and 'CaptureService' not in saved
assert 'MediaStore.Images.Media.getContentUri' in store and 'MediaStore.Downloads.getContentUri' in store
assert 'MediaStore.MediaColumns.IS_PENDING, 1' in store and 'MediaStore.MediaColumns.IS_PENDING, 0' in store
print("Offline contract PASS: capture gate, confirmation, stale callbacks, pending MediaStore registration")

drawable = PROJECT / "app/src/main/res/drawable"
android = "{http://schemas.android.com/apk/res/android}"
selector = ElementTree.parse(drawable / "saved_preview_checkbox.xml").getroot()
states = [(item.get(android + "state_checked"), item.get(android + "drawable")) for item in selector]
assert states == [("true", "@drawable/saved_preview_checkbox_checked"), (None, "@drawable/saved_preview_checkbox_unchecked")]
for checked, (_, resource) in zip((True, False), states):
    vector = ElementTree.parse(drawable / (resource.split("/")[-1] + ".xml")).getroot()
    assert vector.attrib == {android + k: v for k, v in
           (("width", "26dp"), ("height", "26dp"), ("viewportWidth", "26"), ("viewportHeight", "26"))}
    paths = list(vector)
    assert len(paths) == (2 if checked else 1)
    assert paths[0].attrib == {android + k: v for k, v in
           (("pathData", "M1,1 H25 V25 H1 Z"), ("strokeColor", "#FFFFFF"), ("strokeWidth", "2"),
            ("fillColor", "#1565C0" if checked else "#1C2026"))}
    if checked:
        assert paths[1].get(android + "strokeColor") == "#FFFFFF"
        assert paths[1].get(android + "pathData") == "M6,13 L11,18 L20,9"
assert "all = previewCheckBox();" in saved and "final CheckBox box = previewCheckBox();" in saved
assert "box.setButtonTintList(null)" in saved and "original.getIntrinsicWidth()" in saved and "original.getIntrinsicHeight()" in saved
assert "getIntrinsicWidth() { return width; }" in saved and "getIntrinsicHeight() { return height; }" in saved
assert "row.box.setChecked(selected.contains(entry.path()))" in saved
assert "all.setChecked(!entries.isEmpty() && selected.size() == entries.size())" in saved
assert "row.name.setOnClickListener(view -> open(entry))" in saved
print("PREVIEW checkbox drawing contract PASS: shared states, equal square bounds, white outlines, gated tick and preserved metrics")

layout = activity.split("private void buildUi()", 1)[1].split("private static void appendPanelBounds", 1)[0]
assert layout.index("offset = field(") < layout.index("brightnessSlider = slider(") < layout.index(
    "contrastSlider = slider(") < layout.index("gammaSlider = slider(")
tone_send = activity.split("private void sendLatestLiveControls()", 1)[1].split("private void receiveLiveControlResult", 1)[0]
check(fields(tone_send, "put"), {"brightness": "Int", "contrast": "Int", "gamma": "Int", "trial": "Long", "token": "Long"})
tone_read = capture.split("static PreviewGamma.Settings readTone(", 1)[1].split("static void writeTone(", 1)[0]
check(fields(tone_send, "put"), fields(tone_read, "get"))
controls = capture.split("private void applyLiveControls(", 1)[1].split("private Bundle applyLiveCameraControl(", 1)[0]
assert 'requestedTrial != trial' in controls and '&& requested.valid()' in controls
assert 'if (accepted) updateTone(requested, "live")' in controls and "reply(LIVE_CONTROL_RESULT, result)" in controls
tone_update = capture.split("private void updateTone(", 1)[1].split("private boolean applyTraffic", 1)[0]
assert "verifyGamma |= gammaChanged;" in tone_update and "camera." not in tone_update
assert 'CaptureService.writeTone(settings, toneSettings());' in activity
assert 'readTone(data, previewGamma.settings())' in capture
assert "savedPaneAttached && savedPreview.showingImage()" in activity
assert "PreviewGamma.Settings settings = tone.get();" in saved and "active.render(viewport, inColor, settings)" in saved
assert "renderPending = true;" in saved and "if (renderPending)" in saved
assert all("PreviewGamma" not in load(name) for name in ("FrameFiles", "StillRgb", "PngEncoder", "RgbHistogram"))
print("Preview tone contract PASS: existing generation/token IPC, bounded PREVIEW render, slider order and display-only LUT")
