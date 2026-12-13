#include "preview_pipeline.hpp"
#include "preview_color.hpp"

#include <jni.h>
#include <new>
#include <time.h>

namespace {
jlong micros() {
    timespec value{};
    clock_gettime(CLOCK_MONOTONIC, &value);
    return static_cast<jlong>(value.tv_sec) * 1000000 + value.tv_nsec / 1000;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_jun1wata_astrocameravr_DebayerPreview_process(
        JNIEnv* env, jclass, jobject raw, jobject rgb, jobject output, jint phase,
        jint rawWidth, jint rawHeight, jint width, jint height, jdouble scaleX, jdouble scaleY,
        jdouble left, jdouble top, jboolean color, jintArray gamma,
        jlongArray times, jintArray colorLut) {
    using namespace qhypreview;
    const Raster raster{rawWidth, rawHeight, width, height, scaleX, scaleY, left, top};
    if (!validViewport(raster)) return JNI_FALSE;
    const jlong rawPixels = static_cast<jlong>(rawWidth) * rawHeight;
    const int outputPixels = width * height;
    const jlong outputBytes = static_cast<jlong>(outputPixels) * sizeof(uint32_t);
    const bool useColorLut = color == JNI_TRUE && colorLut;
    auto selectedLut = useColorLut ? colorLut : gamma;
    const int lutSize = useColorLut ? 768 : 256;
    if (!rgb || !output || !times || !selectedLut || phase < 0 || phase > 3
            || env->GetArrayLength(selectedLut) != lutSize
            || env->GetArrayLength(times) < 3 || env->GetDirectBufferCapacity(rgb) < rawPixels * 3
            || env->GetDirectBufferCapacity(output) < outputBytes
            || (raw && env->GetDirectBufferCapacity(raw) < rawPixels)) return JNI_FALSE;
    auto* rgbBytes = static_cast<uint8_t*>(env->GetDirectBufferAddress(rgb));
    auto* argb = static_cast<uint32_t*>(env->GetDirectBufferAddress(output));
    const auto* input = raw ? static_cast<const uint8_t*>(env->GetDirectBufferAddress(raw)) : nullptr;
    if (!rgbBytes || !argb || (raw && !input)) return JNI_FALSE;

    jint lut[768];
    env->GetIntArrayRegion(selectedLut, 0, lutSize, lut);
    if (env->ExceptionCheck()) return JNI_FALSE;

    const auto begin = micros();
    if (input) debayer(input, rgbBytes, rawWidth, rawHeight, static_cast<Bayer>(phase));
    const auto decoded = micros();
    try {
        resize(rgbBytes, argb, raster);
    } catch (const std::bad_alloc&) {
        return JNI_FALSE;
    }
    const auto resampled = micros();
    if (useColorLut) finishColor(argb, outputPixels, lut);
    else finish(argb, outputPixels, color == JNI_TRUE, lut);
    const jlong elapsed[]{input ? decoded - begin : 0, resampled - decoded, micros() - resampled};
    env->SetLongArrayRegion(times, 0, 3, elapsed);
    return env->ExceptionCheck() ? JNI_FALSE : JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_jun1wata_astrocameravr_DebayerPreview_display16(
        JNIEnv* env, jclass, jobject raw16, jobject display, jint pixels, jint shift) {
    if (shift < 0 || shift > 8) return JNI_FALSE;
    if (pixels <= 0 || env->GetDirectBufferCapacity(raw16) < 2LL * pixels
            || env->GetDirectBufferCapacity(display) < pixels) return JNI_FALSE;
    auto src = static_cast<const unsigned char*>(env->GetDirectBufferAddress(raw16));
    auto dst = static_cast<unsigned char*>(env->GetDirectBufferAddress(display));
    if (!src || !dst) return JNI_FALSE;
    for (int i = 0; i < pixels; ++i) {
        unsigned v = (src[2*i] | (src[2*i+1] << 8)) >> shift;
        dst[i] = static_cast<unsigned char>(v > 255 ? 255 : v);
    }
    return JNI_TRUE;
}
