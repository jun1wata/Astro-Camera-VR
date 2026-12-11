#include "preview_pipeline.hpp"

#include <algorithm>
#include <cmath>
#include <vector>

namespace qhypreview {
namespace {
constexpr char patterns[][5] = {"RGGB", "BGGR", "GRBG", "GBRG"};

constexpr uint32_t pack(int r, int g, int b) {
    return 0xff000000u | (static_cast<uint32_t>(r) << 16) | (static_cast<uint32_t>(g) << 8) | b;
}

struct Tap {
    int first;
    int count;
    float weights[3];
    double start, end;

    float weight(int j) const {
        if (count <= 3) return weights[j];
        const int x = first + j;
        return static_cast<float>((std::min(x + 1.0, end) - std::max(x + 0.0, start)) / (end - start));
    }
};

// Edges are in RAW pixel units. Bilinear samples use RAW pixel centers.
void prepareTaps(std::vector<Tap> &taps, double scale, double origin, int length) {
    for (size_t i = 0; i < taps.size(); ++i) {
        auto &tap = taps[i];
        const double start = origin + i / scale;
        if (scale < 1) {
            const double end = std::min(static_cast<double>(length), origin + (i + 1) / scale);
            tap.first = static_cast<int>(start);
            tap.count = static_cast<int>(std::ceil(end)) - tap.first;
            // Ignore a possible floating-point speck at an integer edge in legacy 0.5–1x.
            if (scale >= 0.5) tap.count = std::min(3, tap.count);
            tap.start = start;
            tap.end = end;
            for (int j = 0; j < std::min(tap.count, 3); ++j) {
                const int x = tap.first + j;
                tap.weights[j] = static_cast<float>((std::min(x + 1.0, end) - std::max(x + 0.0, start)) / (end - start));
            }
        } else {
            const double center = std::clamp(start + 0.5 / scale - 0.5, 0.0, length - 1.0);
            tap.first = static_cast<int>(center);
            tap.count = tap.first == length - 1 ? 1 : 2;
            tap.weights[1] = static_cast<float>(center - tap.first);
            tap.weights[0] = 1 - tap.weights[1];
        }
    }
}

int rounded(float value) {
    return std::clamp(static_cast<int>(value + 0.5f), 0, 255);
}

template<bool Wide>
void renderTaps(const uint8_t *rgb, uint32_t *output, int sourceWidth,
                const std::vector<Tap> &columns, const std::vector<Tap> &rows) {
    for (const auto &vertical : rows) {
        for (const auto &horizontal : columns) {
            float r = 0, g = 0, b = 0;
            const int yCount = Wide ? vertical.count : std::min(3, vertical.count);
            const int xCount = Wide ? horizontal.count : std::min(3, horizontal.count);
            for (int y = 0; y < yCount; ++y) {
                const uint8_t *pixel = rgb + ((vertical.first + y) * sourceWidth + horizontal.first) * 3;
                const float yWeight = Wide ? vertical.weight(y) : vertical.weights[y];
                for (int x = 0; x < xCount; ++x, pixel += 3) {
                    const float weight = yWeight * (Wide ? horizontal.weight(x) : horizontal.weights[x]);
                    r += pixel[0] * weight;
                    g += pixel[1] * weight;
                    b += pixel[2] * weight;
                }
            }
            *output++ = pack(rounded(r), rounded(g), rounded(b));
        }
    }
}

template<bool Green, bool RedRow>
inline void debayerPixel(const uint8_t *row, const uint8_t *above, const uint8_t *below,
                         int x, int before, int after, uint8_t *out) {
    const int horizontal = row[before] + row[after];
    const int vertical = above[x] + below[x];
    if constexpr (Green) {
        out[0] = static_cast<uint8_t>(((RedRow ? horizontal : vertical) + 1) / 2);
        out[1] = row[x];
        out[2] = static_cast<uint8_t>(((RedRow ? vertical : horizontal) + 1) / 2);
    } else {
        const int opposite = (above[before] + above[after] + below[before] + below[after] + 2) / 4;
        out[0] = static_cast<uint8_t>(RedRow ? row[x] : opposite);
        out[1] = static_cast<uint8_t>((horizontal + vertical + 2) / 4);
        out[2] = static_cast<uint8_t>(RedRow ? opposite : row[x]);
    }
}

template<bool GreenFirst, bool RedRow>
void debayerRow(const uint8_t *row, const uint8_t *above, const uint8_t *below,
                int width, uint8_t *out) {
    // Reflect the first and last pixels separately. Interior pairs alternate
    // between green and the same red or blue phase for the entire row.
    debayerPixel<GreenFirst, RedRow>(row, above, below, 0, 1, 1, out);
    int x = 1;
    for (; x + 1 < width - 1; x += 2) {
        debayerPixel<!GreenFirst, RedRow>(row, above, below, x, x - 1, x + 1, out + 3*x);
        debayerPixel<GreenFirst, RedRow>(row, above, below, x + 1, x, x + 2, out + 3*(x + 1));
    }
    if (x < width - 1) {
        debayerPixel<!GreenFirst, RedRow>(row, above, below, x, x - 1, x + 1, out + 3*x);
    }
    const int last = width - 1;
    if (last & 1) {
        debayerPixel<!GreenFirst, RedRow>(row, above, below, last, last - 1, last - 1, out + 3*last);
    } else {
        debayerPixel<GreenFirst, RedRow>(row, above, below, last, last - 1, last - 1, out + 3*last);
    }
}
}

void debayer(const uint8_t *raw, uint8_t *rgb, int width, int height, Bayer bayer) {
    const char *pattern = patterns[static_cast<int>(bayer)];
    for (int y = 0; y < height; ++y) {
        const auto *row = raw + y * width;
        // Reflect at the boundary to preserve the opposite CFA phase of adjacent samples.
        const auto *above = raw + (y == 0 ? 1 : y - 1) * width;
        const auto *below = raw + (y == height - 1 ? y - 1 : y + 1) * width;
        const char *phase = pattern + (y & 1) * 2;
        if (phase[0] == 'G') {
            if (phase[1] == 'R') debayerRow<true, true>(row, above, below, width, rgb);
            else debayerRow<true, false>(row, above, below, width, rgb);
        } else {
            if (phase[0] == 'R') debayerRow<false, true>(row, above, below, width, rgb);
            else debayerRow<false, false>(row, above, below, width, rgb);
        }
        rgb += 3 * width;
    }
}

bool validViewport(double scale, double left, double top) {
    return scale >= 0.5 && scale <= 4
            && (scale != 0.5 || (left == 0 && top == 0))
            && (scale != 1 || (left == std::floor(left) && top == std::floor(top)))
            && validViewport({rawWidth, rawHeight, outputWidth, outputHeight, scale, scale, left, top});
}

void resize(const uint8_t *rgb, uint32_t *output, double scale, double left, double top) {
    resize(rgb, output, {rawWidth, rawHeight, outputWidth, outputHeight, scale, scale, left, top});
}

bool validViewport(const Raster& r) {
    constexpr double tolerance = 1e-7;
    return r.sourceWidth >= 2 && r.sourceHeight >= 2 && r.width > 0 && r.height > 0
            && int64_t{r.sourceWidth} * r.sourceHeight <= 12000000 && int64_t{r.width} * r.height <= 12000000
            && r.scaleX > 0 && r.scaleX <= 4 && r.scaleY > 0 && r.scaleY <= 4
            && r.left >= 0 && r.top >= 0
            && r.left + r.width / r.scaleX <= r.sourceWidth + tolerance
            && r.top + r.height / r.scaleY <= r.sourceHeight + tolerance;
}

void resize(const uint8_t *rgb, uint32_t *output, const Raster& r) {
    const bool integral = r.left == std::floor(r.left) && r.top == std::floor(r.top);
    if (r.scaleX == 0.5 && r.scaleY == 0.5 && integral) {
        for (int y = 0; y < r.height; ++y) {
            const uint8_t *a = rgb + ((static_cast<int>(r.top) + 2*y) * r.sourceWidth + static_cast<int>(r.left)) * 3;
            const uint8_t *b = a + r.sourceWidth * 3;
            for (int x = 0; x < r.width; ++x, a += 6, b += 6) {
                *output++ = pack((a[0] + a[3] + b[0] + b[3] + 2) / 4,
                                 (a[1] + a[4] + b[1] + b[4] + 2) / 4,
                                 (a[2] + a[5] + b[2] + b[5] + 2) / 4);
            }
        }
        return;
    }
    if (r.scaleX == 1 && r.scaleY == 1 && integral) {
        for (int y = 0; y < r.height; ++y) {
            const uint8_t *pixel = rgb + ((static_cast<int>(r.top) + y) * r.sourceWidth + static_cast<int>(r.left)) * 3;
            for (int x = 0; x < r.width; ++x, pixel += 3) *output++ = pack(pixel[0], pixel[1], pixel[2]);
        }
        return;
    }

    thread_local std::vector<Tap> columns;
    thread_local std::vector<Tap> rows;
    columns.resize(r.width);
    rows.resize(r.height);
    prepareTaps(columns, r.scaleX, r.left, r.sourceWidth);
    prepareTaps(rows, r.scaleY, r.top, r.sourceHeight);
    if (r.scaleX >= 0.5 && r.scaleY >= 0.5) {
        renderTaps<false>(rgb, output, r.sourceWidth, columns, rows);
    } else {
        renderTaps<true>(rgb, output, r.sourceWidth, columns, rows);
    }
}

void finish(uint32_t *output, bool color, const int *gamma) {
    finish(output, outputWidth * outputHeight, color, gamma);
}

void finish(uint32_t *output, int count, bool color, const int *gamma) {
    for (int i = 0; i < count; ++i) {
        const uint32_t pixel = output[i];
        int r = (pixel >> 16) & 255, g = (pixel >> 8) & 255, b = pixel & 255;
        if (color) {
            output[i] = pack(gamma[r], gamma[g], gamma[b]);
        } else {
            const int gray = gamma[(77 * r + 150 * g + 29 * b + 128) >> 8];
            output[i] = pack(gray, gray, gray);
        }
    }
}
}
