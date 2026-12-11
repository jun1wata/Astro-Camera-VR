#include "preview_color.hpp"
#include "preview_pipeline.hpp"

namespace qhypreview {
void finishColor(uint32_t *output, const int *lut) {
    finishColor(output, outputWidth * outputHeight, lut);
}

void finishColor(uint32_t *output, int count, const int *lut) {
    for (int i = 0; i < count; ++i) {
        const uint32_t pixel = output[i];
        const auto r = static_cast<uint32_t>(lut[(pixel >> 16) & 255]);
        const auto g = static_cast<uint32_t>(lut[256 + ((pixel >> 8) & 255)]);
        const auto b = static_cast<uint32_t>(lut[512 + (pixel & 255)]);
        output[i] = 0xff000000u | (r << 16) | (g << 8) | b;
    }
}

void sampleColorInput(const uint8_t *raw, const uint8_t *rgb, double *stats) {
    int sums[7]{};
    int blocks = 0;
    // Sample complete Bayer cells and all their demosaiced pixels across the full frame.
    for (int y = 16; y + 1 < rawHeight; y += 64) {
        for (int x = 16; x + 1 < rawWidth; x += 64) {
            for (int phase = 0; phase < 4; ++phase) {
                int pixel = (y + phase / 2) * rawWidth + x + phase % 2;
                sums[phase] += raw[pixel];
                for (int c = 0; c < 3; ++c) sums[4 + c] += rgb[pixel * 3 + c];
            }
            ++blocks;
        }
    }
    for (int i = 0; i < 4; ++i) stats[i] = sums[i] / static_cast<double>(blocks);
    for (int i = 4; i < 7; ++i) stats[i] = sums[i] / static_cast<double>(blocks * 4);
}

void sampleColorOutput(const uint32_t *output, const int *linearLut, double *stats) {
    int sums[3]{};
    int pixels = 0, clippedInput = 0, clippedOutput = 0;
    for (int y = 8; y < outputHeight; y += 32) {
        for (int x = 8; x < outputWidth; x += 32) {
            uint32_t pixel = output[y * outputWidth + x];
            int r = (pixel >> 16) & 255, g = (pixel >> 8) & 255, b = pixel & 255;
            clippedInput += r == 255 || g == 255 || b == 255;
            r = linearLut[r]; g = linearLut[256 + g]; b = linearLut[512 + b];
            sums[0] += r; sums[1] += g; sums[2] += b;
            clippedOutput += r == 255 || g == 255 || b == 255;
            ++pixels;
        }
    }
    for (int i = 0; i < 3; ++i) stats[7 + i] = sums[i] / static_cast<double>(pixels);
    stats[10] = clippedInput / static_cast<double>(pixels);
    stats[11] = clippedOutput / static_cast<double>(pixels);
}
}
