#pragma once

#include <algorithm>
#include <array>
#include <cstdint>

namespace astro::qhy {
using Rectangle = std::array<uint32_t, 4>;

struct RoiPolicy {
    uint32_t alignmentX, alignmentY;
    uint32_t minWidth, minHeight;
    uint32_t centerWidth, centerHeight;
};

inline bool contains(const Rectangle& bounds, const Rectangle& box) {
    return box[2] && box[3] && box[0] >= bounds[0] && box[1] >= bounds[1]
            && uint64_t{box[0]} + box[2] <= uint64_t{bounds[0]} + bounds[2]
            && uint64_t{box[1]} + box[3] <= uint64_t{bounds[1]} + bounds[3];
}

inline std::array<uint32_t, 2> largestTrialSize(const Rectangle& area) {
    constexpr uint32_t maxPixels = 12000000;
    const uint32_t width = std::min(area[2] & ~1u, maxPixels / 2);
    if (width < 2) return {};
    const uint32_t height = std::min(area[3], maxPixels / width) & ~1u;
    return {width, height};
}

inline Rectangle planRoi(Rectangle chip, const Rectangle& effective, const Rectangle& overscan,
                         const Rectangle& mode, const RoiPolicy& policy, bool centered, bool hd) {
    Rectangle limits = contains(chip, effective) ? effective : chip;
    if (limits == chip && !contains(chip, effective)) {
        if (contains(chip, mode)) limits = mode;
        if (contains(limits, overscan)) {
            // An overscan strip is separable only when it occupies a complete edge.
            if (overscan[0] == limits[0] && overscan[2] == limits[2] && overscan[3] < limits[3]) {
                if (overscan[1] == limits[1]) limits[1] += overscan[3];
                else if (uint64_t{overscan[1]} + overscan[3] != uint64_t{limits[1]} + limits[3]) return {};
                limits[3] -= overscan[3];
            } else if (overscan[1] == limits[1] && overscan[3] == limits[3] && overscan[2] < limits[2]) {
                if (overscan[0] == limits[0]) limits[0] += overscan[2];
                else if (uint64_t{overscan[0]} + overscan[2] != uint64_t{limits[0]} + limits[2]) return {};
                limits[2] -= overscan[2];
            } else {
                return {};
            }
        }
    }

    const auto axis = [centered, hd](uint32_t origin, uint32_t length, uint32_t alignment,
                                    uint32_t minimum, uint32_t preferred, uint32_t hdLimit) {
        if (!alignment) return std::array<uint32_t, 2>{};
        const uint64_t start = (uint64_t{origin} + alignment - 1) / alignment * alignment;
        const uint64_t end = uint64_t{origin} + length;
        if (start >= end) return std::array<uint32_t, 2>{};
        const uint64_t requested = centered ? preferred : hd ? hdLimit : length;
        const uint64_t size = std::min(end - start, requested) / alignment * alignment;
        if (size < minimum) return std::array<uint32_t, 2>{};
        const uint64_t offset = centered ? ((end - start - size) / 2) / alignment * alignment : 0;
        return std::array<uint32_t, 2>{static_cast<uint32_t>(start + offset), static_cast<uint32_t>(size)};
    };
    const auto x = axis(limits[0], limits[2], policy.alignmentX, policy.minWidth, policy.centerWidth, 1920);
    const auto y = axis(limits[1], limits[3], policy.alignmentY, policy.minHeight, policy.centerHeight, 1080);
    const Rectangle roi{x[0], y[0], x[1], y[1]};
    return contains(limits, roi) ? roi : Rectangle{};
}
}
