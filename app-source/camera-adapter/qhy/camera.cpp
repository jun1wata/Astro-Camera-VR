#include "camera.hpp"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <limits>
#include <string_view>
#include <utility>

namespace astro::qhy {
namespace {
// Even coordinates/dimensions preserve the measured QHY5III585C CFA phase at BIN 1x1.
constexpr RoiPolicy verified585c{2, 2, 2, 2, 2892, 2180};
constexpr uint32_t maxScanIds = 256;

bool equalModel(char a, char b) {
    const auto upper = [](char c) { return c >= 'a' && c <= 'z' ? c - 'a' + 'A' : c; };
    return upper(a) == upper(b);
}

bool containsModel(std::string_view models, std::string_view actual) {
    while (!models.empty()) {
        const auto separator = models.find('|');
        const auto expected = models.substr(0, separator);
        if (std::equal(actual.begin(), actual.end(), expected.begin(), expected.end(), equalModel)) return true;
        if (separator == std::string_view::npos) break;
        models.remove_prefix(separator + 1);
    }
    return false;
}
}

Result Camera::initialize() {
    if (sdkReady_) return invalidState;
    const Result result = record("InitQHYCCDResource", InitQHYCCDResource());
    sdkReady_ = result == success;
    return result;
}

Result Camera::registerUsb(int vid, int pid, int fd) {
    const auto profile = std::find_if(std::begin(usbProfiles), std::end(usbProfiles), [=](const auto& entry) {
        return entry.vendor == vid && ((entry.bootAllowed && entry.boot == pid)
                || (entry.runtimeAllowed && entry.runtime == pid));
    });
    if (fd < 0 || profile == std::end(usbProfiles)) return invalidInput;
    if (!sdkReady_ || profile_) return invalidState;
    const Result result = record("OSXInitQHYCCDAndroidFirmwareArray",
                                OSXInitQHYCCDAndroidFirmwareArray(vid, pid, fd));
    if (result == success) {
        profile_ = profile;
        registeredPid_ = pid;
    }
    return result;
}

Result Camera::enumerate() {
    if (!profile_ || registeredPid_ != profile_->runtime || handle_) return invalidState;
    cameraIds_.clear();
    const Result count = ScanQHYCCD();
    record("ScanQHYCCD count", count);
    if (count > static_cast<Result>(std::numeric_limits<int32_t>::max())) return count;
    if (!count) return noCamera;
    if (count > maxScanIds) return ambiguousCamera;
    std::vector<CameraName> found;
    found.reserve(count);
    for (uint32_t index = 0; index < count; ++index) {
        CameraName candidate{};
        const Result result = record("GetQHYCCDId", GetQHYCCDId(index, candidate.data()));
        if (result != success) return result;
        if (candidate.back() != '\0' || !candidate.front()) return invalidInput;
        if (!std::all_of(candidate.data(), candidate.data() + std::string_view(candidate.data()).size(),
                         [](unsigned char ch) { return ch >= 0x20 && ch <= 0x7e; })) return invalidInput;
        char log[192];
        std::snprintf(log, sizeof log, "SDK_ENUM_ID index=%u id=%s", index, candidate.data());
        record(log, success);
        if (std::any_of(found.begin(), found.end(), [&](const auto& id) {
                return std::string_view(id.data()) == candidate.data();
            })) return ambiguousCamera;
        found.push_back(candidate);
    }
    cameraIds_ = std::move(found);
    return success;
}

Result Camera::open(const char* requestedId) {
    if (!profile_ || registeredPid_ != profile_->runtime || handle_) return invalidState;
    if (!requestedId || cameraIds_.empty()) {
        const auto result = enumerate();
        if (result != success) return result;
    }
    if (requestedId) {
        auto match = std::find_if(cameraIds_.begin(), cameraIds_.end(), [&](const auto& id) {
            return std::string_view(id.data()) == requestedId;
        });
        if (match == cameraIds_.end()) return invalidInput;
        id_ = *match;
    } else {
        if (cameraIds_.size() != 1) return ambiguousCamera;
        id_ = cameraIds_.front();
    }
    cameraIds_.clear();
    handle_ = OpenQHYCCD(id_.data());
    return record("OpenQHYCCD", handle_ ? success : noCamera);
}

Result Camera::identify(CameraName& id, CameraName& model) {
    if (!handle_ || !profile_ || !profile_->identifyAllowed) return invalidState;
    verifiedModel_ = false;
    identityRead_ = false;
    raw16LayoutKnown_ = false;
    baselineModel_ = false;
    id = id_;
    const Result result = record("GetQHYCCDModel", GetQHYCCDModel(id_.data(), model.data()));
    if (result != success) return result;
    if (model.back() != '\0' || !model.front()
            || !std::all_of(model.data(), model.data() + std::string_view(model.data()).size(),
                           [](unsigned char ch) { return ch >= 0x20 && ch <= 0x7e; })) return invalidInput;
    verifiedModel_ = containsModel(profile_->models, model.data());
    identityRead_ = true;
    raw16LayoutKnown_ = containsModel(profile_->raw16LeModels, model.data());
    baselineModel_ = verifiedModel_ && containsModel("QHY5III585C", model.data());
    return success;
}

uint32_t Camera::type() const {
    return configured_ ? GetQHYCCDType(handle_) : QHYCCD_ERROR;
}

Result Camera::chip(ChipInfo& output) const {
    if (!configured_) return invalidState;
    output = chip_;
    return success;
}

Result Camera::currentRoi(Rectangle& output) const {
    if (!configured_) return invalidState;
    output = currentRoi_;
    return success;
}

Result Camera::modeCount(uint32_t& count) const {
    return configured_ ? GetQHYCCDNumberOfReadModes(handle_, &count) : invalidState;
}

Result Camera::currentMode(uint32_t& mode) const {
    return configured_ ? GetQHYCCDReadMode(handle_, &mode) : invalidState;
}

Result Camera::modeName(uint32_t mode, CameraName& name) const {
    return configured_ ? GetQHYCCDReadModeName(handle_, mode, name.data()) : invalidState;
}

Result Camera::modeResolution(uint32_t mode, uint32_t& width, uint32_t& height) const {
    if (!configured_) return invalidState;
    if (mode != 0) return GetQHYCCDReadModeResolution(handle_, mode, &width, &height);
    width = modeBounds_[2];
    height = modeBounds_[3];
    return modeStatus_;
}

Result Camera::available(CONTROL_ID id) const {
    return configured_ ? IsQHYCCDControlAvailable(handle_, id) : invalidState;
}

Result Camera::prepareCapture(bool trial) {
    if (!handle_ || !identityRead_ || !profile_->initializeAllowed || streaming_
            || !verifiedModel_ || (!baselineModel_ && !(trial && profile_->liveAllowed))) return invalidState;
    trialAllowed_ = trial && !baselineModel_ && profile_->liveAllowed;
    readoutPrepared_ = false;
    configured_ = false;
    bufferLength_ = 0;
    const auto startReadout = [&](const char* name, auto setup) {
        return record(name, setup(handle_));
    };
    auto result = startReadout("SetQHYCCDReadMode", [](auto camera) { return SetQHYCCDReadMode(camera, 0); });
    if (result != success) return result;
    result = startReadout("SetQHYCCDStreamMode", [](auto camera) { return SetQHYCCDStreamMode(camera, 1); });
    if (result != success) return result;
    result = startReadout("InitQHYCCD", InitQHYCCD);
    if (result != success) return result;
    if (!baselineModel_) {
        const auto color = record("IsQHYCCDControlAvailable(CAM_IS_COLOR)",
                IsQHYCCDControlAvailable(handle_, CAM_IS_COLOR));
        if ((color != QHYCCD_MONO && !(trialAllowed_ && color == QHYCCD_COLOR))
                || IsQHYCCDControlAvailable(handle_, CAM_8BITS) != success
                || IsQHYCCDControlAvailable(handle_, CAM_BIN1X1MODE) != success
                || IsQHYCCDControlAvailable(handle_, CAM_LIVEVIDEOMODE) != success) {
            return record("Trial gate: sensor class/RAW8/BIN1/LIVE not confirmed", invalidInput);
        }
    }
    if (trialAllowed_) {
        const auto cooler = record("IsQHYCCDControlAvailable(CONTROL_COOLER)",
                IsQHYCCDControlAvailable(handle_, CONTROL_COOLER));
        if (cooler != QHYCCD_NOTCOOL) return record("Trial gate: non-cooled camera not confirmed", invalidInput);
    }

    chip_ = {};
    result = record("GetQHYCCDChipInfo", GetQHYCCDChipInfo(handle_, &chip_.chipWidth, &chip_.chipHeight,
                    &chip_.width, &chip_.height, &chip_.pixelWidth, &chip_.pixelHeight, &chip_.bits));
    if (result != success) return result;
    effective_ = overscan_ = currentRoi_ = modeBounds_ = {};
    effectiveStatus_ = record("GetQHYCCDEffectiveArea", GetQHYCCDEffectiveArea(handle_,
            &effective_[0], &effective_[1], &effective_[2], &effective_[3]));
    overscanStatus_ = record("GetQHYCCDOverScanArea", GetQHYCCDOverScanArea(handle_,
            &overscan_[0], &overscan_[1], &overscan_[2], &overscan_[3]));
    modeStatus_ = record("GetQHYCCDReadModeResolution(0)", GetQHYCCDReadModeResolution(handle_, 0,
            &modeBounds_[2], &modeBounds_[3]));
    readoutPrepared_ = true;
    return success;
}

Result Camera::firmwareVersion(std::array<uint8_t, 16>& output) const {
    return configured_ && !streaming_ ? GetQHYCCDFWVersion(handle_, output.data()) : invalidState;
}

Result Camera::configure(bool centerRoi, bool hdRoi, bool color, Rectangle& selected,
                         uint32_t requestedWidth, uint32_t requestedHeight) {
    if (!handle_ || !verifiedModel_ || (!baselineModel_ && !trialAllowed_) || !profile_->initializeAllowed || streaming_) return invalidState;
    if (!readoutPrepared_) {
        const auto status = prepareCapture(trialAllowed_);
        if (status != success) return status;
    }
    readoutPrepared_ = false;
    Result result;
    const Rectangle sensor{0, 0, chip_.width, chip_.height};
    auto policy = verified585c;
    if (!baselineModel_) {
        if (effectiveStatus_ != success || !contains(sensor, effective_) || !centerRoi || color) return invalidInput;
        if ((effective_[0] % 2 && effective_[2] < 2) || (effective_[1] % 2 && effective_[3] < 2)) return invalidInput;
        auto area = effective_;
        area[2] -= area[0] % 2;
        area[3] -= area[1] % 2;
        const auto size = largestTrialSize(area);
        policy.centerWidth = trialAllowed_ ? std::min(size[0], 1280u) : size[0];
        policy.centerHeight = trialAllowed_ ? std::min(size[1], 720u) : size[1];
    }
    const bool explicitRoi = requestedWidth || requestedHeight;
    if (explicitRoi) {
        if (!centerRoi || color || !requestedWidth || !requestedHeight
                || effectiveStatus_ != success || !contains(sensor, effective_)) {
            return record("ROI request rejected: invalid dimensions or effective area unavailable", invalidInput);
        }
        policy.centerWidth = requestedWidth;
        policy.centerHeight = requestedHeight;
    }
    selected = planRoi(sensor,
            effectiveStatus_ == success ? effective_ : Rectangle{},
            overscanStatus_ == success ? overscan_ : Rectangle{},
            modeStatus_ == success ? modeBounds_ : Rectangle{}, policy, centerRoi, hdRoi);
    if (!selected[2] || !selected[3] || uint64_t{selected[2]} * selected[3] > 12000000
            || (explicitRoi && (selected[2] != requestedWidth || selected[3] != requestedHeight))) {
        return record("ROI request rejected: exceeds bounds or alignment", invalidInput);
    }
    char details[160];
    std::snprintf(details, sizeof details, "ROI_PLAN requested=%ux%u selected=%u,%u,%u,%u",
            requestedWidth, requestedHeight, selected[0], selected[1], selected[2], selected[3]);
    record(details, success);
    result = record("SetQHYCCDBinMode", SetQHYCCDBinMode(handle_, 1, 1));
    if (result != success) return result;
    result = record("SetQHYCCDResolution", SetQHYCCDResolution(handle_, selected[0], selected[1],
                                                               selected[2], selected[3]));
    if (result != success) return result;
    result = record("SetQHYCCDBitsMode", SetQHYCCDBitsMode(handle_, 8));
    if (result != success) return result;
    result = record("SetQHYCCDDebayerOnOff", SetQHYCCDDebayerOnOff(handle_, color && !centerRoi));
    if (result != success) return result;
    result = record("GetQHYCCDCurrentROI", GetQHYCCDCurrentROI(handle_, &currentRoi_[0], &currentRoi_[1],
                                                             &currentRoi_[2], &currentRoi_[3]));
    if (result != success) return result;
    std::snprintf(details, sizeof details, "ROI_READBACK actual=%u,%u,%u,%u",
            currentRoi_[0], currentRoi_[1], currentRoi_[2], currentRoi_[3]);
    record(details, selected == currentRoi_ ? success : roiMismatch);
    if (selected != currentRoi_) return record("ROI readback mismatch", roiMismatch);
    configured_ = true;
    return success;
}

Result Camera::changeRoi(const Rectangle& requested, Rectangle& actual) {
    if (!configured_ || streaming_) return invalidState;
    auto policy = verified585c;
    policy.centerWidth = requested[2];
    policy.centerHeight = requested[3];
    if (effectiveStatus_ != success || !contains({0, 0, chip_.width, chip_.height}, effective_)
            || !contains(effective_, requested) || uint64_t{requested[2]} * requested[3] > 12000000
            || requested != planRoi({0, 0, chip_.width, chip_.height}, effective_, {}, {}, policy, true, false)) {
        return invalidInput;
    }
    if (requested == currentRoi_) {
        actual = currentRoi_;
        return success;
    }
    configured_ = false;
    bufferLength_ = 0;
    auto result = record("SetQHYCCDResolution stopped", SetQHYCCDResolution(handle_, requested[0], requested[1],
                                                                            requested[2], requested[3]));
    if (result != success) return result;
    result = record("GetQHYCCDCurrentROI stopped", GetQHYCCDCurrentROI(handle_, &actual[0], &actual[1],
                                                                      &actual[2], &actual[3]));
    if (result != success) return result;
    if (actual != requested) return record("ROI readback mismatch", roiMismatch);
    currentRoi_ = actual;
    configured_ = true;
    return success;
}

Result Camera::captureBits(uint32_t bits) {
    if (!configured_ || streaming_) return invalidState;
    if (bits != 8 && bits != 16) return invalidInput;
    // The QHY SDK documents RAW16/MONO16 as packed little-endian samples. Keep the
    // baseline whitelist and allow only verified identities in the explicit trial path.
    if (bits == 16 && !(baselineModel_ ? raw16LayoutKnown_
            : trialAllowed_ && verifiedModel_ && available(CAM_16BITS) == success)) return invalidInput;
    bufferLength_ = 0;
    auto result = record("SetQHYCCDBitsMode stopped", SetQHYCCDBitsMode(handle_, bits));
    if (result != success) return result;
    Rectangle actual{};
    result = record("GetQHYCCDCurrentROI after depth", GetQHYCCDCurrentROI(handle_, &actual[0], &actual[1],
                                                                         &actual[2], &actual[3]));
    if (result != success) return result;
    return actual == currentRoi_ ? success : record("ROI changed with depth", roiMismatch);
}

Result Camera::area(bool overscan, Rectangle& area) const {
    if (!configured_) return invalidState;
    area = overscan ? overscan_ : effective_;
    return overscan ? overscanStatus_ : effectiveStatus_;
}

Result Camera::controls(CONTROL_ID id, Limits& limits) const {
    limits.fill(std::numeric_limits<double>::quiet_NaN());
    if (!configured_) return invalidState;
    const Result available = IsQHYCCDControlAvailable(handle_, id);
    if (available != success) return available;
    Limits result{};
    const Result ret = GetQHYCCDParamMinMaxStep(handle_, id, &result[0], &result[1], &result[2]);
    if (ret == success) limits = result;
    return ret;
}

Result Camera::set(CONTROL_ID id, double value) {
    if (!configured_ || (streaming_ && id == CONTROL_USBTRAFFIC)) return invalidState;
    if (!std::isfinite(value)) return invalidInput;
    if (id == CONTROL_USBTRAFFIC) {
        if (value < 0 || value > 80 || std::trunc(value) != value) return invalidInput;
        Limits limits{};
        const Result ret = controls(id, limits);
        if (ret != success) return ret;
        const auto [min, max, step] = limits;
        if (!std::isfinite(min) || !std::isfinite(max) || !std::isfinite(step)
                || min < 0 || step < 0 || value < min || value > max) return invalidInput;
        if (step > 0) {
            const double position = (value - min) / step;
            if (!std::isfinite(position)) return invalidInput;
            const double index = std::round(position);
            if (std::abs(position - index) > 1e-6 || std::abs(min + index * step - value) > 1e-6) return invalidInput;
        }
    } else if (!baselineModel_ && IsQHYCCDControlAvailable(handle_, id) != success) {
        return invalidInput;
    }
    return SetQHYCCDParam(handle_, id, value);
}

double Camera::get(CONTROL_ID id) const {
    return configured_ ? GetQHYCCDParam(handle_, id) : std::numeric_limits<double>::quiet_NaN();
}

Result Camera::parameters(double exposure, double gain, double offset) {
    if (streaming_) return invalidState;
    for (const auto& setting : {std::pair{CONTROL_EXPOSURE, exposure}, std::pair{CONTROL_GAIN, gain},
                               std::pair{CONTROL_OFFSET, offset}}) {
        if (!baselineModel_ && !std::isfinite(setting.second)) continue;
        const Result result = set(setting.first, setting.second);
        if (result != success) return result;
    }
    return success;
}

int64_t Camera::bufferLength() {
    if (!configured_) return -1;
    const uint32_t length = memoryRequirement();
    bufferLength_ = length == QHYCCD_ERROR ? 0 : length;
    return bufferLength_ ? static_cast<int64_t>(bufferLength_) : -1;
}

uint32_t Camera::memoryRequirement() const {
    return configured_ ? GetQHYCCDMemLength(handle_) : QHYCCD_ERROR;
}

Result Camera::begin() {
    if (!configured_ || !profile_->liveAllowed || streaming_ || !bufferLength_) return invalidState;
    const Result result = record("BeginQHYCCDLive", BeginQHYCCDLive(handle_));
    streaming_ = result == success;
    return result;
}

Result Camera::frame(uint8_t* bytes, std::size_t capacity, FrameInfo& info) {
    if (!streaming_) return invalidState;
    if (!bytes || capacity < bufferLength_) return invalidInput;
    return GetQHYCCDLiveFrame(handle_, &info[0], &info[1], &info[2], &info[3], bytes);
}

Result Camera::stop() {
    if (!streaming_) return invalidState;
    streaming_ = false;
    const auto result = record("StopQHYCCDLive", StopQHYCCDLive(handle_));
    if (result != success) configured_ = false;
    return result;
}

Result Camera::close() {
    if (!handle_ || streaming_) return invalidState;
    configured_ = false;
    readoutPrepared_ = false;
    identityRead_ = false;
    trialAllowed_ = false;
    verifiedModel_ = false;
    baselineModel_ = false;
    bufferLength_ = 0;
    const Result result = record("CloseQHYCCD", CloseQHYCCD(handle_));
    if (result == success) handle_ = nullptr;
    return result;
}

Result Camera::release() {
    if (!sdkReady_ || handle_ || streaming_) return invalidState;
    const Result result = record("ReleaseQHYCCDResource", ReleaseQHYCCDResource());
    if (result == success) {
        sdkReady_ = false;
        profile_ = nullptr;
        registeredPid_ = 0;
        cameraIds_.clear();
    }
    return result;
}
}
