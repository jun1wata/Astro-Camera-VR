#include "camera.hpp"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstring>
#include <iostream>
#include <limits>
#include <string_view>
#include <vector>

using namespace astro::qhy;

namespace {
std::vector<std::string_view> calls;
std::string_view fail;
Rectangle roi{};
bool badRoi = false;
uint32_t actualBits = 8;
int token;
double exposure = 0, gain = 0, offset = 0, traffic = -1;
unsigned deliveries = 0;
Result scanCount = 1;
unsigned requestedIds = 0, openCalls = 0;
const char* reportedModel = "QHY5III585C";
Result reportedColor = 4;
Result reportedCooler = QHYCCD_NOTCOOL;
bool trialControls = false;
bool raw16Supported = true;
bool trafficSupported = true;
Limits trafficRange{0, 60, 1};

Result note(std::string_view call) {
    calls.push_back(call);
    return fail == call ? QHYCCD_ERROR : success;
}

void rectangle(uint32_t* x, uint32_t* y, uint32_t* w, uint32_t* h, const Rectangle& values) {
    *x = values[0]; *y = values[1]; *w = values[2]; *h = values[3];
}
}

Result astro::qhy::record(const char*, Result result) { return result; }
Result InitQHYCCDResource() { return note("initSDK"); }
Result ReleaseQHYCCDResource() { return note("releaseSDK"); }
Result OSXInitQHYCCDAndroidFirmwareArray(int vendor, int product, int fd) {
    const bool boot = product == 0x0585 || product == 0x0462 || product == 0x0678 || product == 0x0174
            || product == 0x0178 || product == 0x0200 || product == 0x0290 || product == 0x0568;
    assert(vendor == 0x1618 && (boot || product == 0x0586 || product == 0x0679 || product == 0x0175) && fd == 13);
    return note(boot ? "boot" : "register");
}
Result ScanQHYCCD() { return note("scan") == success ? scanCount : QHYCCD_ERROR; }
Result GetQHYCCDId(uint32_t i, char* id) {
    assert(i < scanCount);
    ++requestedIds;
    std::strcpy(id, i == 0 ? "QHY5III585C-fixture" : "QHY5III585M-fixture");
    return note("id");
}
qhyccd_handle* OpenQHYCCD(char* id) {
    ++openCalls;
    assert(std::string_view(id) == "QHY5III585C-fixture");
    return note("open") == success ? &token : nullptr;
}
Result CloseQHYCCD(qhyccd_handle* h) { assert(h == &token); return note("close"); }
Result GetQHYCCDModel(char*, char* model) { std::strcpy(model, reportedModel); return note("model"); }
Result GetQHYCCDType(qhyccd_handle*) { return fail == "type" ? QHYCCD_ERROR : 585; }
Result GetQHYCCDNumberOfReadModes(qhyccd_handle*, uint32_t* count) {
    *count = 2;
    return note("modeCount");
}
Result GetQHYCCDReadMode(qhyccd_handle*, uint32_t* mode) { *mode = 0; return note("currentMode"); }
Result GetQHYCCDReadModeName(qhyccd_handle*, uint32_t mode, char* name) {
    std::strcpy(name, mode ? "Mode 1" : "Mode 0");
    return note("modeName");
}
Result GetQHYCCDReadModeResolution(qhyccd_handle*, uint32_t, uint32_t* width, uint32_t* height) {
    *width = 3856;
    *height = 2180;
    return note("modeResolution");
}
Result IsQHYCCDControlAvailable(qhyccd_handle*, CONTROL_ID id) {
    if (id == CAM_IS_COLOR) return reportedColor;
    if (id == CONTROL_COOLER) return reportedCooler;
    if (id == CAM_16BITS && !raw16Supported) return QHYCCD_ERROR;
    if (id == CONTROL_USBTRAFFIC && !trafficSupported) return QHYCCD_ERROR;
    if (trialControls && id == CONTROL_OFFSET) return QHYCCD_ERROR;
    return id == CAM_COLOR ? 4 : id == CONTROL_SPEED ? QHYCCD_ERROR : success;
}
Result SetQHYCCDReadMode(qhyccd_handle*, uint32_t mode) { assert(mode == 0); return note("readMode"); }
Result SetQHYCCDStreamMode(qhyccd_handle*, uint8_t mode) { assert(mode == 1); return note("streamMode"); }
Result InitQHYCCD(qhyccd_handle*) { return note("init"); }
Result GetQHYCCDFWVersion(qhyccd_handle*, uint8_t* data) {
    data[0] = 0x95;
    data[1] = 0x12;
    return note("firmware");
}
Result GetQHYCCDChipInfo(qhyccd_handle*, double*, double*, uint32_t* w, uint32_t* h, double*, double*, uint32_t* bits) {
    *w = 3856; *h = 2180; *bits = 16;
    return note("chip");
}
Result SetQHYCCDBinMode(qhyccd_handle*, uint32_t x, uint32_t y) {
    assert(x == 1 && y == 1);
    return note("bin");
}
Result SetQHYCCDResolution(qhyccd_handle*, uint32_t x, uint32_t y, uint32_t w, uint32_t h) {
    roi = {x, y, w, h};
    return note("roi");
}
Result SetQHYCCDBitsMode(qhyccd_handle*, uint32_t bits) {
    assert(bits == 8 || bits == 16);
    Result ret = note("bits");
    if (ret == success) actualBits = bits;
    return ret;
}
Result SetQHYCCDDebayerOnOff(qhyccd_handle*, bool value) { assert(!value); return note("debayer"); }
Result GetQHYCCDCurrentROI(qhyccd_handle*, uint32_t* x, uint32_t* y, uint32_t* w, uint32_t* h) {
    rectangle(x, y, w, h, roi);
    if (badRoi) ++*x;
    return note("roiReadback");
}
Result GetQHYCCDOverScanArea(qhyccd_handle*, uint32_t* x, uint32_t* y, uint32_t* w, uint32_t* h) {
    rectangle(x, y, w, h, {0, 0, 0, 0});
    return success;
}
Result GetQHYCCDEffectiveArea(qhyccd_handle*, uint32_t* x, uint32_t* y, uint32_t* w, uint32_t* h) {
    rectangle(x, y, w, h, {0, 0, 3856, 2180});
    return success;
}
Result GetQHYCCDParamMinMaxStep(qhyccd_handle*, CONTROL_ID id, double* min, double* max, double* step) {
    const auto limits = id == CONTROL_USBTRAFFIC ? trafficRange : Limits{0, 100, 1};
    *min = limits[0]; *max = limits[1]; *step = limits[2];
    return note("limits");
}
Result SetQHYCCDParam(qhyccd_handle*, CONTROL_ID id, double value) {
    const Result result = note("param");
    if (result != success) return result;
    if (id == CONTROL_EXPOSURE) exposure = value;
    if (id == CONTROL_GAIN) gain = value;
    if (id == CONTROL_OFFSET) offset = value;
    if (id == CONTROL_USBTRAFFIC) traffic = value;
    return result;
}
double GetQHYCCDParam(qhyccd_handle*, CONTROL_ID id) {
    if (id == CONTROL_EXPOSURE) return exposure;
    if (id == CONTROL_GAIN) return gain;
    if (id == CONTROL_OFFSET) return offset;
    if (id == CONTROL_USBTRAFFIC) return traffic;
    return 0;
}
Result GetQHYCCDMemLength(qhyccd_handle*) { return fail == "mem" ? QHYCCD_ERROR : roi[2] * roi[3] * (actualBits / 8); }
Result BeginQHYCCDLive(qhyccd_handle*) { return note("live"); }
Result GetQHYCCDLiveFrame(qhyccd_handle*, uint32_t* w, uint32_t* h, uint32_t* bits, uint32_t* channels,
                          uint8_t* data) {
    ++deliveries;
    *w = roi[2]; *h = roi[3]; *bits = actualBits; *channels = 1;
    data[0] = 27;
    if (actualBits == 16) data[1] = 156;
    return note("frame");
}
Result StopQHYCCDLive(qhyccd_handle*) { return note("stop"); }

int main() {
    Camera boot;
    assert(boot.registerUsb(0x1618, 0x0585, 13) == invalidState);
    assert(boot.initialize() == success);
    fail = "boot";
    assert(boot.registerUsb(0x1618, 0x0585, 13) == QHYCCD_ERROR && boot.open() == invalidState);
    fail = {};
    assert(boot.registerUsb(0x1618, 0x0585, 13) == success);
    assert(boot.open() == invalidState && boot.registerUsb(0x1618, 0x0586, 13) == invalidState);
    assert(boot.release() == success);

    Camera cam;
    fail = "initSDK";
    assert(cam.initialize() == QHYCCD_ERROR && cam.registerUsb(0x1618, 0x0586, 13) == invalidState);
    fail = {};
    assert(cam.initialize() == success && cam.initialize() == invalidState);
    assert(cam.registerUsb(0x1618, 0x0586, -1) == invalidInput);
    assert(cam.registerUsb(0x1111, 0x0586, 13) == invalidInput);
    assert(cam.registerUsb(0x1618, 0x0677, 13) == invalidInput);
    assert(cam.registerUsb(0x1618, 0x0586, 13) == success);
    fail = "scan";
    assert(cam.open() == QHYCCD_ERROR && requestedIds == 0);
    fail = {};
    scanCount = 0xfffffffeu;
    assert(cam.open() == scanCount && requestedIds == 0);
    scanCount = 0;
    assert(cam.open() == noCamera && openCalls == 0);
    scanCount = 2;
    assert(cam.open() == ambiguousCamera && requestedIds == 2 && openCalls == 0);
    scanCount = 300;
    assert(cam.open() == ambiguousCamera && requestedIds == 2 && openCalls == 0);
    scanCount = 2;
    assert(cam.enumerate() == success && cam.cameraIds().size() == 2);
    assert(std::string_view(cam.cameraIds()[1].data()) == "QHY5III585M-fixture");
    assert(cam.open("unknown-fixture") == invalidInput && requestedIds == 4 && openCalls == 0);
    assert(cam.open("QHY5III585C-fixture") == success && requestedIds == 4 && openCalls == 1);
    scanCount = 1;
    CameraName id{}, model{};
    Rectangle result{};
    assert(cam.configure(true, false, false, result) == invalidState);
    fail = "model";
    assert(cam.identify(id, model) == QHYCCD_ERROR);
    fail = {};
    reportedModel = "QHY5III678M";
    assert(cam.identify(id, model) == success && std::string_view(model.data()) == reportedModel);
    assert(cam.configure(true, false, false, result) == invalidState);
    reportedModel = "QHY5III585C";
    assert(cam.identify(id, model) == success && std::string_view(model.data()) == reportedModel
            && std::string_view(id.data()) == "QHY5III585C-fixture");
    fail = "bin";
    assert(cam.configure(true, false, false, result) == QHYCCD_ERROR && cam.begin() == invalidState);
    fail = {};
    badRoi = true;
    assert(cam.configure(true, false, false, result) == roiMismatch && cam.begin() == invalidState);
    badRoi = false;
    calls.clear();
    assert(cam.configure(true, false, false, result) == success);
    const std::vector<std::string_view> expected{"readMode", "streamMode", "init", "chip", "modeResolution", "bin",
                                                "roi", "bits", "debayer", "roiReadback"};
    assert((calls == expected && result == Rectangle{482, 0, 2892, 2180}));
    assert(cam.available(CAM_COLOR) == 4 && cam.type() == 585);
    std::array<uint8_t, 16> firmware{};
    assert(cam.firmwareVersion(firmware) == success && firmware[0] == 0x95 && firmware[1] == 0x12);
    ChipInfo info{};
    assert(cam.chip(info) == success && info.width == 3856 && info.height == 2180 && info.bits == 16);
    uint32_t count = 0, mode = 4, width = 0, height = 0;
    CameraName name{};
    assert(cam.modeCount(count) == success && count == 2 && cam.currentMode(mode) == success && mode == 0);
    assert(cam.modeName(1, name) == success && std::string_view(name.data()) == "Mode 1");
    assert(cam.modeResolution(0, width, height) == success && width == 3856 && height == 2180);
    assert(cam.currentRoi(result) == success && result == roi);
    assert(cam.memoryRequirement() == 6304560 && cam.begin() == invalidState);
    fail = "modeCount";
    assert(cam.modeCount(count) == QHYCCD_ERROR);
    fail = "type";
    assert(cam.type() == QHYCCD_ERROR);
    fail = {};
    Limits limits{};
    assert(cam.controls(CONTROL_SPEED, limits) == QHYCCD_ERROR && std::isnan(limits[0]));
    assert((cam.controls(CONTROL_USBTRAFFIC, limits) == success && limits == Limits{0, 60, 1}));
    assert(cam.set(CONTROL_USBTRAFFIC, 60) == success && cam.get(CONTROL_USBTRAFFIC) == 60);
    calls.clear();
    assert(cam.set(CONTROL_USBTRAFFIC, 65) == invalidInput);
    assert(cam.set(CONTROL_USBTRAFFIC, 44.5) == invalidInput);
    assert(std::find(calls.begin(), calls.end(), "param") == calls.end());
    assert(cam.set(CONTROL_USBTRAFFIC, 44) == success && cam.get(CONTROL_USBTRAFFIC) == 44);
    trafficRange = {0, 80, 3};
    assert(cam.set(CONTROL_USBTRAFFIC, 80) == invalidInput);
    assert(cam.set(CONTROL_USBTRAFFIC, 75) == success && cam.get(CONTROL_USBTRAFFIC) == 75);
    trafficRange = {0, 80, 1};
    assert(cam.set(CONTROL_USBTRAFFIC, 80) == success && cam.get(CONTROL_USBTRAFFIC) == 80);
    fail = "limits";
    assert(cam.set(CONTROL_USBTRAFFIC, 40) == QHYCCD_ERROR && cam.get(CONTROL_USBTRAFFIC) == 80);
    fail = "param";
    assert(cam.set(CONTROL_USBTRAFFIC, 40) == QHYCCD_ERROR && cam.get(CONTROL_USBTRAFFIC) == 80);
    fail = {};
    trafficRange = {0, 60, 1};
    assert(cam.set(CONTROL_USBTRAFFIC, 0) == success && cam.get(CONTROL_USBTRAFFIC) == 0);
    assert(cam.parameters(20000, 20, 20) == success);
    fail = "mem";
    assert(cam.bufferLength() == -1 && cam.begin() == invalidState);
    fail = "live";
    assert(cam.bufferLength() == 6304560 && cam.begin() == QHYCCD_ERROR);
    assert(cam.stop() == invalidState);
    fail = {};
    assert(cam.begin() == success);
    assert(cam.set(CONTROL_USBTRAFFIC, 0) == invalidState);
    assert(cam.set(CONTROL_GAIN, 32) == success && cam.get(CONTROL_GAIN) == 32);
    std::vector<uint8_t> raw(6304560);
    FrameInfo frame{};
    assert(cam.frame(raw.data(), raw.size() - 1, frame) == invalidInput && deliveries == 0);
    fail = "frame";
    assert(cam.frame(raw.data(), raw.size(), frame) == QHYCCD_ERROR && deliveries == 1);
    fail = {};
    assert((cam.frame(raw.data(), raw.size(), frame) == success && deliveries == 2
            && frame == FrameInfo{2892, 2180, 8, 1} && raw[0] == 27));
    assert(cam.close() == invalidState && cam.release() == invalidState);
    assert(cam.stop() == success && cam.stop() == invalidState);
    assert(cam.set(CONTROL_USBTRAFFIC, 9) == success && cam.get(CONTROL_USBTRAFFIC) == 9);
    assert(cam.begin() == success);
    assert((cam.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{2892, 2180, 8, 1}));
    assert(cam.get(CONTROL_EXPOSURE) == 20000 && cam.get(CONTROL_GAIN) == 32 && cam.get(CONTROL_OFFSET) == 20);
    assert(cam.stop() == success);
    assert(cam.set(CONTROL_USBTRAFFIC, 0) == success && cam.get(CONTROL_USBTRAFFIC) == 0);
    assert(cam.begin() == success && cam.stop() == success);
    const Rectangle choices[]{{0,0,3856,2180},{482,0,2892,2180},{838,0,2180,2180},
                              {968,550,1920,1080},{1288,730,1280,720},{1608,850,640,480}};
    for (const auto& choice : choices) {
        assert(cam.configure(true, false, false, result, choice[2], choice[3]) == success && result == choice);
        assert(cam.currentRoi(result) == success && result == choice);
    }
    assert(cam.configure(true, false, false, result, 639, 480) == invalidInput);
    assert(cam.begin() == invalidState);
    assert(cam.configure(true, false, false, result, 640, 0) == invalidInput);
    assert(cam.configure(true, false, false, result, 4096, 2180) == invalidInput);
    badRoi = true;
    assert(cam.configure(true, false, false, result, 640, 480) == roiMismatch && cam.begin() == invalidState);
    badRoi = false;
    assert(cam.configure(true, false, false, result, 2892, 2180) == success && result == choices[1]);
    assert(cam.bufferLength() == 6304560 && cam.begin() == success);
    assert(cam.configure(true, false, false, result, 640, 480) == invalidState);
    assert(cam.changeRoi(choices[5], result) == invalidState);
    assert(cam.stop() == success);
    calls.clear();
    assert(cam.changeRoi(choices[1], result) == success && calls.empty());
    assert(cam.changeRoi({1609,850,640,480}, result) == invalidInput && calls.empty());
    for (const auto choice : {choices[5], choices[0], choices[2], choices[3], choices[4], choices[1]}) {
        calls.clear();
        assert(cam.changeRoi(choice, result) == success && result == choice);
        assert((calls == std::vector<std::string_view>{"roi", "roiReadback"}));
        assert(cam.begin() == invalidState); // Previous capacity is no longer valid.
        assert(cam.get(CONTROL_EXPOSURE) == 20000 && cam.get(CONTROL_GAIN) == 32
                && cam.get(CONTROL_OFFSET) == 20 && cam.get(CONTROL_USBTRAFFIC) == 0);
        assert(cam.parameters(20000, 32, 20) == success);
        assert(cam.bufferLength() == static_cast<int64_t>(choice[2]) * choice[3]);
        raw.resize(choice[2] * choice[3]);
        assert(cam.begin() == success);
        assert((cam.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{choice[2], choice[3], 8, 1}));
        assert(cam.stop() == success);
    }
    calls.clear();
    assert(cam.captureBits(12) == invalidInput && calls.empty());
    assert(cam.captureBits(16) == success && cam.begin() == invalidState);
    assert((calls == std::vector<std::string_view>{"bits", "roiReadback"}));
    assert(cam.parameters(20000, 32, 20) == success && cam.get(CONTROL_GAIN) == 32);
    assert(cam.bufferLength() == 12609120 && cam.begin() == success);
    assert(cam.captureBits(8) == invalidState);
    raw.resize(12609120);
    fail = "frame";
    assert(cam.frame(raw.data(), raw.size(), frame) == QHYCCD_ERROR);
    fail = {};
    assert((cam.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{2892, 2180, 16, 1}));
    assert(raw[0] == 27 && raw[1] == 156);
    assert(cam.stop() == success && cam.captureBits(8) == success && cam.bufferLength() == 6304560 && cam.begin() == success);
    assert((cam.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{2892, 2180, 8, 1}));
    assert(cam.stop() == success);
    assert(cam.captureBits(16) == success);
    fail = "bits";
    assert(cam.captureBits(8) == QHYCCD_ERROR && cam.begin() == invalidState);
    fail = {};
    assert(cam.captureBits(8) == success);
    fail = "bits";
    assert(cam.captureBits(16) == QHYCCD_ERROR && cam.begin() == invalidState);
    fail = {};
    assert(cam.captureBits(8) == success);
    badRoi = true;
    assert(cam.changeRoi(choices[0], result) == roiMismatch && result != choices[0]);
    assert(cam.begin() == invalidState && cam.changeRoi(choices[5], result) == invalidState);
    badRoi = false;
    assert(cam.configure(true, false, false, result) == success);
    fail = "roi";
    assert(cam.changeRoi(choices[5], result) == QHYCCD_ERROR && cam.begin() == invalidState);
    fail = {};
    assert(cam.configure(true, false, false, result) == success);
    assert(cam.bufferLength() > 0 && cam.begin() == success);
    fail = "stop";
    assert(cam.stop() == QHYCCD_ERROR && cam.changeRoi(choices[5], result) == invalidState);
    fail = {};
    assert(cam.close() == success && cam.release() == success);
    for (int pid : {0x0462, 0x0678, 0x0174, 0x0178, 0x0200, 0x0290, 0x0568}) {
        Camera trialBoot;
        assert(trialBoot.initialize() == success);
        assert(trialBoot.registerUsb(0x1618, pid, 13) == success);
        assert(trialBoot.open() == invalidState); // must re-enumerate before opening a camera
        assert(trialBoot.release() == success);
    }
    Camera trial;
    assert(trial.initialize() == success && trial.registerUsb(0x1618, 0x0920, 13) == invalidInput);
    assert(trial.registerUsb(0x1618, 0x0679, 13) == success && trial.open() == success);
    reportedModel = "QHY5III678C";
    assert(trial.identify(id, model) == success && std::string_view(model.data()) == reportedModel);
    assert(trial.configure(true, false, false, result) == invalidState);
    reportedModel = "QHY5III678M";
    assert(trial.identify(id, model) == success);
    assert(trial.configure(true, false, false, result) == invalidState); // requires experimental preparation
    reportedColor = QHYCCD_MONO;
    assert(trial.prepareCapture(true) == success);
    assert(trial.configure(true, false, false, result) == success && result == choices[4]);
    assert(trial.bufferLength() == 1280 * 720 && trial.begin() == success);
    raw.resize(1280 * 720);
    assert((trial.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{1280, 720, 8, 1}));
    assert(trial.stop() == success);
    raw16Supported = false;
    assert(trial.captureBits(16) == invalidInput);
    raw16Supported = true;
    badRoi = true;
    assert(trial.captureBits(16) == roiMismatch && trial.begin() == invalidState);
    badRoi = false;
    assert(trial.captureBits(16) == success && trial.bufferLength() == 1280 * 720 * 2);
    raw.resize(1280 * 720 * 2);
    assert(trial.begin() == success);
    assert((trial.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{1280, 720, 16, 1}));
    assert(raw[0] == 27 && raw[1] == 156);
    assert(trial.stop() == success && trial.captureBits(8) == success && trial.bufferLength() == 1280 * 720);
    assert(trial.begin() == success);
    assert((trial.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{1280, 720, 8, 1}));
    assert(trial.stop() == success);
    trafficSupported = false;
    calls.clear();
    assert(trial.set(CONTROL_USBTRAFFIC, 40) == QHYCCD_ERROR && calls.empty());
    trafficSupported = true;
    assert(trial.set(CONTROL_USBTRAFFIC, 40) == success && trial.get(CONTROL_USBTRAFFIC) == 40);
    trialControls = true;
    calls.clear();
    assert(trial.parameters(20000, 20, std::numeric_limits<double>::quiet_NaN()) == success);
    assert((calls == std::vector<std::string_view>{"param", "param"}));
    assert(trial.set(CONTROL_OFFSET, 5) == invalidInput);
    assert(trial.close() == success && trial.release() == success);
    Camera newRuntime;
    assert(newRuntime.initialize() == success && newRuntime.registerUsb(0x1618, 0x0920, 13) == invalidInput);
    assert(newRuntime.registerUsb(0x1618, 0x0175, 13) == success && newRuntime.open() == success);
    reportedModel = "QHY5III 174M-Test";
    assert(newRuntime.identify(id, model) == success && std::string_view(model.data()) == reportedModel);
    assert(newRuntime.prepareCapture() == invalidState && newRuntime.prepareCapture(true) == invalidState);
    reportedModel = "QHY5III174M";
    assert(newRuntime.identify(id, model) == success);
    reportedCooler = 2;
    assert(newRuntime.prepareCapture(true) == invalidInput && newRuntime.begin() == invalidState);
    reportedCooler = QHYCCD_NOTCOOL;
    assert(newRuntime.prepareCapture(true) == success);
    assert(newRuntime.configure(true, false, false, result) == success);
    assert(result[2] == 1280 && result[3] == 720);
    reportedModel = "QHY5III174C";
    assert(newRuntime.identify(id, model) == success);
    reportedColor = QHYCCD_COLOR;
    assert(newRuntime.prepareCapture(true) == success
            && newRuntime.configure(true, false, false, result) == success);
    assert(newRuntime.captureBits(16) == success && newRuntime.bufferLength() == 1280 * 720 * 2);
    assert(newRuntime.begin() == success);
    assert((newRuntime.frame(raw.data(), raw.size(), frame) == success && frame == FrameInfo{1280, 720, 16, 1}));
    assert(newRuntime.stop() == success && newRuntime.captureBits(8) == success);
    assert(newRuntime.close() == success && newRuntime.release() == success);
    constexpr RoiPolicy policy{2, 2, 2, 2, 2892, 2180};
    assert((planRoi({0,0,3856,2180}, {0,0,3856,2180}, {}, {0,0,3840,2160}, policy, true, false)
            == Rectangle{482,0,2892,2180}));
    assert((planRoi({0,0,2048,1160}, {7,9,2000,1140}, {}, {}, policy, false, true)
            == Rectangle{8,10,1920,1080}));
    assert((planRoi({0,0,1024,800}, {}, {0,0,1000,4}, {0,0,1000,800}, policy, false, false)
            == Rectangle{0,4,1000,796}));
    assert((planRoi({0,0,100,100}, {}, {8,8,6,6}, {}, policy, false, false) == Rectangle{}));
    assert((planRoi({0,0,1,1}, {}, {}, {}, policy, false, false) == Rectangle{}));
    assert((largestTrialSize({0, 0, 9600, 6422}) == std::array<uint32_t, 2>{9600, 1250}));
    std::cout << "CameraSelfTest PASS: boot/runtime, SDK enumeration and model gate, optional queries, ROI readback, ranges, "
                 "six ROI transitions, readback, frame/depth switch, boot/Begin/RAW16/restore/Stop failures\n";
}
