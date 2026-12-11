#pragma once

#include <array>
#include <cstddef>
#include <cstdint>

namespace qhy::histogram {
inline constexpr int bins = 256;
inline constexpr int sampleStride = 16;
using Counts = std::array<int32_t, 3 * bins>;

// redX/redY are the phase of red in the first 2x2 of the delivered image.
bool sample(const uint8_t* raw, size_t capacity, int width, int height, int stride,
            int redX, int redY, Counts& counts);
}
