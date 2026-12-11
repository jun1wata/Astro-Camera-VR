#pragma once
#include <cstdint>

namespace qhypreview {
constexpr int colorStatsLength = 12;
void finishColor(uint32_t *output, const int *lut);
void finishColor(uint32_t *output, int count, const int *lut);
void sampleColorInput(const uint8_t *raw, const uint8_t *rgb, double *stats);
void sampleColorOutput(const uint32_t *output, const int *linearLut, double *stats);
}
