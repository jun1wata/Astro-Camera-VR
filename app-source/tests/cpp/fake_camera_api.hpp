#pragma once

#include <cstdint>

// Host test double. The Android target uses the independently installed vendor declarations.
using qhyccd_handle = void;
constexpr uint32_t QHYCCD_SUCCESS = 0;
constexpr uint32_t QHYCCD_ERROR = UINT32_MAX;
constexpr uint32_t QHYCCD_MONO = 3;
constexpr uint32_t QHYCCD_COLOR = 4;
enum CONTROL_ID { CONTROL_GAIN = 6, CONTROL_OFFSET = 7, CONTROL_EXPOSURE = 8, CONTROL_SPEED = 9,
                  CONTROL_USBTRAFFIC = 12, CAM_COLOR = 20, CAM_BIN1X1MODE = 21,
                  CONTROL_COOLER = 18, CAM_8BITS = 34, CAM_16BITS = 35, CAM_LIVEVIDEOMODE = 58, CAM_IS_COLOR = 59 };
constexpr uint32_t QHYCCD_NOTCOOL = 1;

uint32_t InitQHYCCDResource();
uint32_t ReleaseQHYCCDResource();
uint32_t OSXInitQHYCCDAndroidFirmwareArray(int vendor, int product, int fd);
uint32_t ScanQHYCCD();
uint32_t GetQHYCCDId(uint32_t index, char* id);
qhyccd_handle* OpenQHYCCD(char* id);
uint32_t CloseQHYCCD(qhyccd_handle*);
uint32_t GetQHYCCDModel(char* id, char* model);
uint32_t GetQHYCCDType(qhyccd_handle*);
uint32_t GetQHYCCDNumberOfReadModes(qhyccd_handle*, uint32_t*);
uint32_t GetQHYCCDReadMode(qhyccd_handle*, uint32_t*);
uint32_t GetQHYCCDReadModeName(qhyccd_handle*, uint32_t, char*);
uint32_t GetQHYCCDReadModeResolution(qhyccd_handle*, uint32_t, uint32_t*, uint32_t*);
uint32_t IsQHYCCDControlAvailable(qhyccd_handle*, CONTROL_ID);
uint32_t SetQHYCCDReadMode(qhyccd_handle*, uint32_t);
uint32_t SetQHYCCDStreamMode(qhyccd_handle*, uint8_t);
uint32_t InitQHYCCD(qhyccd_handle*);
uint32_t GetQHYCCDFWVersion(qhyccd_handle*, uint8_t*);
uint32_t GetQHYCCDChipInfo(qhyccd_handle*, double*, double*, uint32_t*, uint32_t*, double*, double*, uint32_t*);
uint32_t SetQHYCCDBinMode(qhyccd_handle*, uint32_t, uint32_t);
uint32_t SetQHYCCDResolution(qhyccd_handle*, uint32_t, uint32_t, uint32_t, uint32_t);
uint32_t SetQHYCCDBitsMode(qhyccd_handle*, uint32_t);
uint32_t SetQHYCCDDebayerOnOff(qhyccd_handle*, bool);
uint32_t GetQHYCCDCurrentROI(qhyccd_handle*, uint32_t*, uint32_t*, uint32_t*, uint32_t*);
uint32_t GetQHYCCDOverScanArea(qhyccd_handle*, uint32_t*, uint32_t*, uint32_t*, uint32_t*);
uint32_t GetQHYCCDEffectiveArea(qhyccd_handle*, uint32_t*, uint32_t*, uint32_t*, uint32_t*);
uint32_t GetQHYCCDParamMinMaxStep(qhyccd_handle*, CONTROL_ID, double*, double*, double*);
uint32_t SetQHYCCDParam(qhyccd_handle*, CONTROL_ID, double);
double GetQHYCCDParam(qhyccd_handle*, CONTROL_ID);
uint32_t GetQHYCCDMemLength(qhyccd_handle*);
uint32_t BeginQHYCCDLive(qhyccd_handle*);
uint32_t GetQHYCCDLiveFrame(qhyccd_handle*, uint32_t*, uint32_t*, uint32_t*, uint32_t*, uint8_t*);
uint32_t StopQHYCCDLive(qhyccd_handle*);
