#include <jni.h>
#include <new>
#include <time.h>
#include <type_traits>
#include "raw_histogram.hpp"

extern "C" JNIEXPORT jlong JNICALL
Java_com_jun1wata_astrocameravr_RgbHistogram_sampleRaw(
        JNIEnv* env, jclass, jobject raw, jint width, jint height, jint stride,
        jint redX, jint redY, jobject counters, jintArray output) {
    using namespace qhy::histogram;
    const auto* input = static_cast<const uint8_t*>(env->GetDirectBufferAddress(raw));
    const jlong capacity = env->GetDirectBufferCapacity(raw);
    auto* storage = env->GetDirectBufferAddress(counters);
    if (capacity < 0 || !storage || env->GetDirectBufferCapacity(counters) < static_cast<jlong>(sizeof(Counts))
            || !output || env->GetArrayLength(output) != 3 * bins) {
        return -1;
    }
    // Direct buffer storage is long-lived. Start the trivial array lifetime before use.
    auto& counts = *new (storage) Counts;
    static_assert(std::is_same_v<jint, int32_t>);
    timespec start{}, end{};
    clock_gettime(CLOCK_MONOTONIC, &start);
    if (!sample(input, static_cast<size_t>(capacity), width, height, stride, redX, redY, counts)) return -1;
    clock_gettime(CLOCK_MONOTONIC, &end);
    env->SetIntArrayRegion(output, 0, 3 * bins, counts.data());
    return static_cast<jlong>(end.tv_sec - start.tv_sec) * 1'000'000'000 + end.tv_nsec - start.tv_nsec;
}
