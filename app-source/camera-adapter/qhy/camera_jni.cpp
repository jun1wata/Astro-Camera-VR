#include "camera.hpp"
#include <limits>

#include <android/log.h>
#include <cerrno>
#include <fcntl.h>
#include <jni.h>
#include <linux/usbdevice_fs.h>
#include <memory>
#include <new>
#include <sys/ioctl.h>

namespace astro::qhy {
Result record(const char* action, Result result) {
    __android_log_print(ANDROID_LOG_INFO, "QHYStage3SDK", "%s ret=%d (0x%08x)", action,
                        static_cast<int32_t>(result), result);
    return result;
}
}

namespace {
using namespace astro::qhy;
Camera camera;
std::unique_ptr<uint8_t[]> stillBuffer;
std::array<uint32_t, 4> sdkVersion{};
Result sdkVersionResult = invalidState;

CONTROL_ID liveControl(jboolean exposure) {
    return exposure ? CONTROL_EXPOSURE : CONTROL_GAIN;
}

bool hasInts(JNIEnv* env, jintArray array, jsize minimum) {
    return array && env->GetArrayLength(array) >= minimum;
}

bool hasDoubles(JNIEnv* env, jdoubleArray array, jsize minimum) {
    return array && env->GetArrayLength(array) >= minimum;
}

void writeInts(JNIEnv* env, jintArray dest, const Rectangle& values) {
    const jint output[]{static_cast<jint>(values[0]), static_cast<jint>(values[1]),
                        static_cast<jint>(values[2]), static_cast<jint>(values[3])};
    env->SetIntArrayRegion(dest, 0, 4, output);
}

bool writeName(JNIEnv* env, jobjectArray dest, jsize index, const CameraName& name) {
    if (name.back() != '\0') return false;
    if (!name.front()) return true;
    jstring output = env->NewStringUTF(name.data());
    if (!output) return false;
    env->SetObjectArrayElement(dest, index, output);
    env->DeleteLocalRef(output);
    return !env->ExceptionCheck();
}
}

#define CAMERA_JNI(TYPE, NAME) extern "C" JNIEXPORT TYPE JNICALL Java_com_jun1wata_astrocameravr_QhyCamera_##NAME

CAMERA_JNI(jint, initSdk)(JNIEnv*, jobject) {
    const auto result = camera.initialize();
    if (result == success) {
        sdkVersion.fill(0);
        sdkVersionResult = GetQHYCCDSDKVersion(&sdkVersion[0], &sdkVersion[1], &sdkVersion[2], &sdkVersion[3]);
        __android_log_print(ANDROID_LOG_INFO, "QHYStage3SDK", "SDK_RUNTIME ret=%d version=%u.%u.%u.%u",
                            static_cast<int32_t>(sdkVersionResult), sdkVersion[0], sdkVersion[1],
                            sdkVersion[2], sdkVersion[3]);
    }
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, attachUsb)(JNIEnv*, jobject, jint vid, jint pid, jint fd) {
    return static_cast<jint>(camera.registerUsb(vid, pid, fd));
}

CAMERA_JNI(jint, listCameraIds)(JNIEnv* env, jobject, jobjectArray output) {
    const auto result = camera.enumerate();
    if (result != success) return static_cast<jint>(result);
    const auto& ids = camera.cameraIds();
    if (!output || static_cast<size_t>(env->GetArrayLength(output)) < ids.size()) {
        return static_cast<jint>(invalidInput);
    }
    for (jsize i = 0; i < static_cast<jsize>(ids.size()); ++i) {
        if (!writeName(env, output, i, ids[i])) return static_cast<jint>(invalidInput);
    }
    return static_cast<jint>(ids.size());
}

CAMERA_JNI(jint, openCamera)(JNIEnv* env, jobject, jstring selectedId) {
    if (!selectedId) return static_cast<jint>(invalidInput);
    const char* id = env->GetStringUTFChars(selectedId, nullptr);
    if (!id) return static_cast<jint>(invalidInput);
    const auto result = camera.open(id);
    env->ReleaseStringUTFChars(selectedId, id);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, identify)(JNIEnv* env, jobject, jobjectArray out) {
    if (!out || env->GetArrayLength(out) < 2) return static_cast<jint>(invalidInput);
    CameraName id{}, model{};
    const auto result = camera.identify(id, model);
    if (!writeName(env, out, 0, id) || !writeName(env, out, 1, model)) return static_cast<jint>(invalidInput);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, getSdkVersion)(JNIEnv* env, jobject, jintArray out) {
    if (!hasInts(env, out, 4)) return static_cast<jint>(invalidInput);
    if (sdkVersionResult == success) writeInts(env, out, sdkVersion);
    return static_cast<jint>(sdkVersionResult);
}

CAMERA_JNI(jlong, getCameraType)(JNIEnv*, jobject) {
    return static_cast<jlong>(camera.type());
}

CAMERA_JNI(jint, prepareCapture)(JNIEnv*, jobject, jboolean trial) {
    return static_cast<jint>(camera.prepareCapture(trial == JNI_TRUE));
}

CAMERA_JNI(jint, readFirmware)(JNIEnv* env, jobject, jintArray output) {
    if (!output || env->GetArrayLength(output) != 2) return static_cast<jint>(invalidInput);
    std::array<uint8_t, 16> bytes{};
    const auto status = camera.firmwareVersion(bytes);
    if (status == success) {
        const jint prefix[] = {bytes[0], bytes[1]};
        env->SetIntArrayRegion(output, 0, 2, prefix);
    }
    return static_cast<jint>(status);
}

CAMERA_JNI(jdouble, readControl)(JNIEnv*, jobject, jint id) {
    if (id != CONTROL_EXPOSURE && id != CONTROL_GAIN && id != CONTROL_OFFSET && id != CONTROL_USBTRAFFIC) {
        return std::numeric_limits<double>::quiet_NaN();
    }
    return camera.get(static_cast<CONTROL_ID>(id));
}

CAMERA_JNI(jint, getChipInfo)(JNIEnv* env, jobject, jdoubleArray physical, jintArray dimensions) {
    if (!hasDoubles(env, physical, 4) || !hasInts(env, dimensions, 3)) return static_cast<jint>(invalidInput);
    ChipInfo chip;
    const auto result = camera.chip(chip);
    if (result == success) {
        const jdouble measurements[]{chip.chipWidth, chip.chipHeight, chip.pixelWidth, chip.pixelHeight};
        const jint pixels[]{static_cast<jint>(chip.width), static_cast<jint>(chip.height), static_cast<jint>(chip.bits)};
        env->SetDoubleArrayRegion(physical, 0, 4, measurements);
        if (!env->ExceptionCheck()) env->SetIntArrayRegion(dimensions, 0, 3, pixels);
    }
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, getCurrentRoi)(JNIEnv* env, jobject, jintArray out) {
    if (!hasInts(env, out, 4)) return static_cast<jint>(invalidInput);
    Rectangle rectangle{};
    const auto result = camera.currentRoi(rectangle);
    if (result == success) writeInts(env, out, rectangle);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, readModeValue)(JNIEnv* env, jobject, jboolean count, jintArray out) {
    if (!hasInts(env, out, 1)) return static_cast<jint>(invalidInput);
    uint32_t value{};
    const auto result = count ? camera.modeCount(value) : camera.currentMode(value);
    const jint number = static_cast<jint>(value);
    if (result == success) env->SetIntArrayRegion(out, 0, 1, &number);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, readModeName)(JNIEnv* env, jobject, jint mode, jobjectArray out) {
    if (mode < 0 || !out || env->GetArrayLength(out) < 1) return static_cast<jint>(invalidInput);
    CameraName name{};
    const auto result = camera.modeName(static_cast<uint32_t>(mode), name);
    if (result == success && !writeName(env, out, 0, name)) return static_cast<jint>(invalidInput);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, readModeResolution)(JNIEnv* env, jobject, jint mode, jintArray out) {
    if (mode < 0 || !hasInts(env, out, 2)) return static_cast<jint>(invalidInput);
    uint32_t width{}, height{};
    const auto result = camera.modeResolution(static_cast<uint32_t>(mode), width, height);
    const jint size[]{static_cast<jint>(width), static_cast<jint>(height)};
    if (result == success) env->SetIntArrayRegion(out, 0, 2, size);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, controlAvailable)(JNIEnv*, jobject, jint id) {
    if (id < 0 || id > 76) return static_cast<jint>(invalidInput);
    return static_cast<jint>(camera.available(static_cast<CONTROL_ID>(id)));
}

CAMERA_JNI(jint, controlRange)(JNIEnv* env, jobject, jint id, jdoubleArray output) {
    if ((id != CONTROL_EXPOSURE && id != CONTROL_GAIN && id != CONTROL_OFFSET && id != CONTROL_USBTRAFFIC)
            || !hasDoubles(env, output, 3)) return static_cast<jint>(invalidInput);
    Limits bounds;
    const auto result = camera.controls(static_cast<CONTROL_ID>(id), bounds);
    if (result == success) env->SetDoubleArrayRegion(output, 0, 3, bounds.data());
    return static_cast<jint>(result);
}

CAMERA_JNI(jlong, getMemoryRequirement)(JNIEnv*, jobject) {
    return static_cast<jlong>(camera.memoryRequirement());
}

CAMERA_JNI(jint, configure)(JNIEnv* env, jobject, jboolean center, jboolean hd, jboolean color,
                           jint width, jint height, jintArray roi, jdoubleArray ranges) {
    if (width < 0 || height < 0 || !hasInts(env, roi, 4) || !hasDoubles(env, ranges, 6))
        return static_cast<jint>(invalidInput);
    Rectangle selected{};
    const auto result = camera.configure(center, hd, color, selected, static_cast<uint32_t>(width),
                                         static_cast<uint32_t>(height));
    if (result != success) return static_cast<jint>(result);
    writeInts(env, roi, selected);
    Limits bounds;
    record("range CONTROL_SPEED", camera.controls(CONTROL_SPEED, bounds));
    env->SetDoubleArrayRegion(ranges, 0, 3, bounds.data());
    return static_cast<jint>(success);
}

CAMERA_JNI(jint, changeRoi)(JNIEnv* env, jobject, jint x, jint y, jint width, jint height, jintArray roi) {
    if (x < 0 || y < 0 || width <= 0 || height <= 0 || !hasInts(env, roi, 4))
        return static_cast<jint>(invalidInput);
    Rectangle actual{};
    const auto result = camera.changeRoi({static_cast<uint32_t>(x), static_cast<uint32_t>(y),
                                         static_cast<uint32_t>(width), static_cast<uint32_t>(height)}, actual);
    writeInts(env, roi, actual);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, setCaptureBits)(JNIEnv*, jobject, jint bits) {
    return static_cast<jint>(camera.captureBits(static_cast<uint32_t>(bits)));
}

CAMERA_JNI(jobject, allocateStillBuffer)(JNIEnv* env, jobject, jint length) {
    if (stillBuffer || length <= 0 || length > 64 * 1024 * 1024) return nullptr;
    auto allocated = std::unique_ptr<uint8_t[]>(new (std::nothrow) uint8_t[length]);
    if (!allocated) return nullptr;
    jobject result = env->NewDirectByteBuffer(allocated.get(), length);
    if (result) stillBuffer = std::move(allocated);
    return result;
}

CAMERA_JNI(void, releaseStillBuffer)(JNIEnv*, jobject) {
    stillBuffer.reset();
}

CAMERA_JNI(jint, applyParameters)(JNIEnv*, jobject, jdouble exposure, jdouble gain, jdouble offset) {
    return static_cast<jint>(camera.parameters(exposure, gain, offset));
}

CAMERA_JNI(jint, setLiveControl)(JNIEnv*, jobject, jboolean exposure, jdouble value) {
    return static_cast<jint>(camera.set(liveControl(exposure), value));
}

CAMERA_JNI(jint, setLiveOffset)(JNIEnv*, jobject, jdouble value) {
    return static_cast<jint>(camera.set(CONTROL_OFFSET, value));
}

CAMERA_JNI(jdouble, getLiveControl)(JNIEnv*, jobject, jboolean exposure) {
    return camera.get(liveControl(exposure));
}

CAMERA_JNI(jint, checkFd)(JNIEnv*, jobject, jint fd) {
    if (fd < 0) return -EBADF;
    return fcntl(fd, F_GETFD) < 0 ? -errno : 0;
}

CAMERA_JNI(jint, usbLinkSpeed)(JNIEnv*, jobject, jint fd) {
    if (fd < 0) return -EBADF;
    const int speed = ioctl(fd, USBDEVFS_GET_SPEED, 0);
    return speed < 0 ? -errno : speed;
}

CAMERA_JNI(jdouble, getTraffic)(JNIEnv*, jobject) {
    return camera.get(CONTROL_USBTRAFFIC);
}

CAMERA_JNI(jint, setTraffic)(JNIEnv*, jobject, jint value) {
    return static_cast<jint>(camera.set(CONTROL_USBTRAFFIC, value));
}

CAMERA_JNI(jint, getArea)(JNIEnv* env, jobject, jboolean overscan, jintArray output) {
    if (!hasInts(env, output, 4)) return static_cast<jint>(invalidInput);
    Rectangle bounds{};
    const auto result = camera.area(overscan, bounds);
    if (result == success) writeInts(env, output, bounds);
    return static_cast<jint>(result);
}

CAMERA_JNI(jlong, getMemoryLength)(JNIEnv*, jobject) {
    return camera.bufferLength();
}

CAMERA_JNI(jint, beginLive)(JNIEnv*, jobject) {
    return static_cast<jint>(camera.begin());
}

CAMERA_JNI(jint, getLiveFrame)(JNIEnv* env, jobject, jobject buffer, jintArray metadata) {
    if (!buffer || !hasInts(env, metadata, 4)) return static_cast<jint>(invalidInput);
    const jlong capacity = env->GetDirectBufferCapacity(buffer);
    if (capacity <= 0) return static_cast<jint>(invalidInput);
    auto* data = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
    FrameInfo info{};
    const auto result = camera.frame(data, static_cast<std::size_t>(capacity), info);
    if (result == success) writeInts(env, metadata, info);
    return static_cast<jint>(result);
}

CAMERA_JNI(jint, stopLive)(JNIEnv*, jobject) {
    return static_cast<jint>(camera.stop());
}

CAMERA_JNI(jint, closeCamera)(JNIEnv*, jobject) {
    return static_cast<jint>(camera.close());
}

CAMERA_JNI(jint, releaseSdk)(JNIEnv*, jobject) {
    return static_cast<jint>(camera.release());
}
