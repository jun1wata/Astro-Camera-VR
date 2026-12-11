#pragma once

#include <array>
#include <cstddef>
#include <cstdint>
#include <vector>
#include "usb_profiles.generated.hpp"
#include "roi_plan.hpp"
#ifdef ASTRO_CAMERA_HOST_TEST
#include "fake_camera_api.hpp"
#else
#include <qhyccd.h>
#endif

namespace astro::qhy {
using Result = uint32_t;
constexpr Result success = QHYCCD_SUCCESS;
constexpr Result invalidState = 0xa5100001u;
constexpr Result invalidInput = 0xa5100002u;
constexpr Result roiMismatch = 0xa5100003u;
constexpr Result noCamera = 0xa5100004u;
constexpr Result ambiguousCamera = 0xa5100005u;
constexpr Result unsupportedModel = 0xa5100006u;
using FrameInfo = std::array<uint32_t, 4>;
using Limits = std::array<double, 3>;
using CameraName = std::array<char, 128>;
struct ChipInfo {
    double chipWidth{}, chipHeight{}, pixelWidth{}, pixelHeight{};
    uint32_t width{}, height{}, bits{};
};

// All calls belong to one CaptureService worker in its Android process.
// Android owns the USB connection and lends its FD until SDK shutdown or process exit.
class Camera {
public:
    Result initialize();
    Result registerUsb(int vid, int pid, int fd);
    Result enumerate();
    const std::vector<CameraName>& cameraIds() const { return cameraIds_; }
    Result open(const char* requestedId = nullptr);
    Result identify(CameraName& id, CameraName& model);
    Result prepareCapture(bool trial = false);
    Result firmwareVersion(std::array<uint8_t, 16>& output) const;
    uint32_t type() const;
    Result chip(ChipInfo& output) const;
    Result currentRoi(Rectangle& output) const;
    Result modeCount(uint32_t& count) const;
    Result currentMode(uint32_t& mode) const;
    Result modeName(uint32_t mode, CameraName& name) const;
    Result modeResolution(uint32_t mode, uint32_t& width, uint32_t& height) const;
    Result available(CONTROL_ID id) const;
    Result configure(bool centerRoi, bool hdRoi, bool color, Rectangle& selected,
                     uint32_t requestedWidth = 0, uint32_t requestedHeight = 0);
    Result changeRoi(const Rectangle& requested, Rectangle& actual);
    Result captureBits(uint32_t bits);
    Result area(bool overscan, Rectangle& area) const;
    Result controls(CONTROL_ID id, Limits& limits) const;
    Result set(CONTROL_ID id, double value);
    double get(CONTROL_ID id) const;
    Result parameters(double exposure, double gain, double offset);
    int64_t bufferLength();
    uint32_t memoryRequirement() const;
    Result begin();
    Result frame(uint8_t* bytes, std::size_t capacity, FrameInfo& info);
    Result stop();
    Result close();
    Result release();

private:
    qhyccd_handle* handle_ = nullptr;
    CameraName id_{};
    std::vector<CameraName> cameraIds_;
    ChipInfo chip_{};
    Rectangle effective_{}, overscan_{}, currentRoi_{}, modeBounds_{};
    Result effectiveStatus_ = invalidState, overscanStatus_ = invalidState, modeStatus_ = invalidState;
    const UsbProfile* profile_ = nullptr;
    bool sdkReady_ = false;
    bool configured_ = false;
    bool readoutPrepared_ = false;
    bool identityRead_ = false;
    bool trialAllowed_ = false;
    bool streaming_ = false;
    bool verifiedModel_ = false;
    bool baselineModel_ = false;
    bool raw16LayoutKnown_ = false;
    int registeredPid_ = 0;
    uint32_t bufferLength_ = 0;
};

Result record(const char* action, Result result);
}
