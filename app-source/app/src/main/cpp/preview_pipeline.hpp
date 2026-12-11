#pragma once

#include <cstdint>

namespace qhypreview {
constexpr int rawWidth = 2892, rawHeight = 2180;
constexpr int outputWidth = 1446, outputHeight = 1090;
enum class Bayer { RGGB, BGGR, GRBG, GBRG };
struct Raster {
    int sourceWidth, sourceHeight, width, height;
    double scaleX, scaleY, left, top;
};

// RGB uses three consecutive bytes per pixel. Dimensions must be at least 2 x 2.
void debayer(const uint8_t *raw, uint8_t *rgb, int width, int height, Bayer bayer);
bool validViewport(double scale, double left, double top);
bool validViewport(const Raster& raster);
void resize(const uint8_t *rgb, uint32_t *output, double scale, double left, double top);
void resize(const uint8_t *rgb, uint32_t *output, const Raster& raster);
void finish(uint32_t *output, bool color, const int *gamma);
void finish(uint32_t *output, int count, bool color, const int *gamma);
}
