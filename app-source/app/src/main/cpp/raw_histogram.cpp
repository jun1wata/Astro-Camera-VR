#include "raw_histogram.hpp"

namespace qhy::histogram {
bool sample(const uint8_t* raw, size_t capacity, int width, int height, int stride,
            int redX, int redY, Counts& counts) {
    counts.fill(0);
    if (!raw || width < 2 || height < 2 || stride < width || static_cast<size_t>(width) > capacity
            || static_cast<size_t>(height - 1) > (capacity - width) / stride
            || (redX != 0 && redX != 1) || (redY != 0 && redY != 1)) {
        return false;
    }
    const size_t red = static_cast<size_t>(redY) * stride + redX;
    const size_t blue = static_cast<size_t>(1 - redY) * stride + (1 - redX);
    const size_t green1 = static_cast<size_t>(redY) * stride + (1 - redX);
    const size_t green2 = static_cast<size_t>(1 - redY) * stride + redX;
    auto* r = counts.data();
    auto* g = r + bins;
    auto* b = g + bins;
    for (size_t y = 0; y + 1 < static_cast<size_t>(height); y += sampleStride) {
        const auto* row = raw + y * stride;
        for (size_t x = 0; x + 1 < static_cast<size_t>(width); x += sampleStride) {
            const auto* cell = row + x;
            ++r[cell[red]];
            ++g[cell[green1]];
            ++g[cell[green2]];
            ++b[cell[blue]];
        }
    }
    return true;
}
}
