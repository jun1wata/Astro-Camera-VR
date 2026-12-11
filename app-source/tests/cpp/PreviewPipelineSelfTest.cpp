#include "preview_pipeline.hpp"

#include <algorithm>
#include <array>
#include <chrono>
#include <cmath>
#include <cstdlib>
#include <iostream>
#include <vector>

using namespace qhypreview;

namespace {
constexpr int rawPixels = rawWidth * rawHeight;
constexpr int outputPixels = outputWidth * outputHeight;
constexpr double scales[] = {0.5, 0.75, 0.98, 1.0, 1.5, 2.0, 2.11, 3.0, 4.0};
constexpr char patterns[][5] = {"RGGB", "BGGR", "GRBG", "GBRG"};
using Color = std::array<int, 3>;
using Clock = std::chrono::steady_clock;

void check(bool result, const char *name) {
    if (!result) {
        std::cerr << "FAIL: " << name << '\n';
        std::exit(1);
    }
}

uint32_t pack(Color rgb) {
    return 0xff000000u | (rgb[0] << 16) | (rgb[1] << 8) | rgb[2];
}

Color gray(int value) { return {value, value, value}; }

int luma(Color c) { return (77 * c[0] + 150 * c[1] + 29 * c[2] + 128) >> 8; }

void mosaic(uint8_t *raw, int width, int height, int bayer, Color input) {
    for (int y = 0; y < height; ++y) {
        for (int x = 0; x < width; ++x) {
            char site = patterns[bayer][(y & 1) * 2 + (x & 1)];
            raw[y * width + x] = static_cast<uint8_t>(input[site == 'R' ? 0 : site == 'G' ? 1 : 2]);
        }
    }
}

void checkBayerPhases() {
    constexpr int width = 9, height = 7;
    std::array<uint8_t, width * height> raw{};
    std::array<uint8_t, width * height * 3 + 1> rgb{};
    rgb.back() = 0xa5;
    for (int mode = 0; mode < 4; ++mode) {
        for (Color c : {Color{231, 69, 21}, Color{255, 0, 0}, Color{0, 255, 0}, Color{0, 0, 255},
                        Color{250, 12, 3}, gray(0), gray(255)}) {
            mosaic(raw.data(), width, height, mode, c);
            auto original = raw;
            debayer(raw.data(), rgb.data(), width, height, static_cast<Bayer>(mode));
            for (size_t i = 0; i < raw.size(); ++i) {
                check(rgb[3 * i] == c[0] && rgb[3 * i + 1] == c[1] && rgb[3 * i + 2] == c[2],
                      "CFA phase or edge does not exactly reconstruct a uniform color");
            }
            check(raw == original && rgb.back() == 0xa5, "RAW unchanged and RGB output bounds");
        }
    }

    const uint8_t micro[4] = {240, 20, 40, 10};
    uint8_t edge[12]{};
    debayer(micro, edge, 2, 2, Bayer::RGGB);
    check(edge[0] == 240 && edge[1] == 30 && edge[2] == 10, "Reflected corner averages opposite CFA samples");
    check(edge[3] == 240 && edge[4] == 20 && edge[5] == 10, "Green edge color directions");
    check(edge[9] == 240 && edge[10] == 30 && edge[11] == 10, "Opposite corner reflection");
}

void checkNonuniformBayer() {
    for (int w : {2, 3, 4, 5, 10, 17, 64}) {
        for (int h : {2, 3, 6, 15}) {
            std::vector<uint8_t> raw(w * h), actual(w * h * 3 + 1, 0xa5);
            uint32_t random = 917;
            for (auto &sample : raw) {
                random = random * 1664525u + 1013904223u;
                sample = static_cast<uint8_t>(random >> 24);
            }
            for (int phase = 0; phase < 4; phase++) {
                debayer(raw.data(), actual.data(), w, h, static_cast<Bayer>(phase));
                for (int y = 0; y < h; ++y) {
                    for (int x = 0; x < w; ++x) {
                        Color sums{}, counts{};
                        const int center = (y & 1) * 2 + (x & 1);
                        const char known = patterns[phase][center];
                        for (int dy = -1; dy <= 1; ++dy) {
                            for (int dx = -1; dx <= 1; ++dx) {
                                const int px = x + dx < 0 ? 1 : x + dx >= w ? w - 2 : x + dx;
                                const int py = y + dy < 0 ? 1 : y + dy >= h ? h - 2 : y + dy;
                                const char site = patterns[phase][(py & 1) * 2 + (px & 1)];
                                if (site == known && (dx || dy)) continue;
                                const int c = site == 'R' ? 0 : site == 'G' ? 1 : 2;
                                sums[c] += raw[py*w + px];
                                counts[c]++;
                            }
                        }
                        for (int c = 0; c < 3; ++c) {
                            const int expected = (sums[c] + counts[c] / 2) / counts[c];
                            check(actual[3*(y*w + x) + c] == expected, "Nonuniform Bayer and reflected edge match");
                        }
                    }
                }
                check(actual.back() == 0xa5, "Nonuniform Bayer output guard");
            }
        }
    }
}

bool uniform(const std::vector<uint32_t> &output, uint32_t expected) {
    return std::all_of(output.begin(), output.begin() + outputPixels, [=](uint32_t pixel) { return pixel == expected; });
}

long long micros(Clock::time_point begin, Clock::time_point end) {
    return std::chrono::duration_cast<std::chrono::microseconds>(end - begin).count();
}

void checkFullPipeline() {
    std::vector<uint8_t> raw(rawPixels), rgb(rawPixels * 3 + 1);
    std::vector<uint32_t> output(outputPixels + 1);
    std::array<int, 256> identity{}, gamma{};
    for (int value = 0; value < 256; ++value) {
        identity[value] = value;
        gamma[value] = static_cast<int>(std::lround(255 * std::pow(value / 255.0, 1 / 1.8)));
    }
    const Color input = {242, 58, 17};
    const Color corrected = {gamma[input[0]], gamma[input[1]], gamma[input[2]]};
    const int luminance = luma(input);
    int minRaw = 255, maxRaw = 0;
    mosaic(raw.data(), rawWidth, rawHeight, 0, input);
    for (int phase : {0, 1, rawWidth, rawWidth + 1}) {
        minRaw = std::min(minRaw, int(raw[phase]));
        maxRaw = std::max(maxRaw, int(raw[phase]));
    }
    check(minRaw < maxRaw, "Fixture contains a raw Bayer-period pattern");
    const auto original = raw;
    rgb.back() = 0xa5;
    output.back() = 0x13572468;
    for (double scale : scales) {
        const double left = rawWidth - outputWidth / scale;
        const double top = 0;
        check(validViewport(scale, left, top), "Corner viewport is valid");
        const auto begin = Clock::now();
        debayer(raw.data(), rgb.data(), rawWidth, rawHeight, Bayer::RGGB);
        const auto decoded = Clock::now();
        resize(rgb.data(), output.data(), scale, left, top);
        const auto zoomed = Clock::now();
        finish(output.data(), true, identity.data());
        const auto finished = Clock::now();
        check(uniform(output, pack(input)), "Full color, identity Gamma and zero residual phase spread");
        finish(output.data(), true, gamma.data());
        check(uniform(output, pack(corrected)), "Per-channel Gamma after RGB resampling");
        resize(rgb.data(), output.data(), scale, left, top);
        finish(output.data(), false, identity.data());
        check(uniform(output, pack(gray(luminance))), "Monochrome weighted luminance, zero Bayer grid");
        resize(rgb.data(), output.data(), scale, left, top);
        finish(output.data(), false, gamma.data());
        check(uniform(output, pack(gray(gamma[luminance]))), "Monochrome Gamma after luma conversion");
        check(raw == original && rgb.back() == 0xa5 && output.back() == 0x13572468, "Same buffers, no out-of-bounds or RAW mutation");
        std::cout << "HOST_TIMING scale=" << scale << " debayerUs=" << micros(begin, decoded)
                  << " zoomUs=" << micros(decoded, zoomed) << " gammaUs=" << micros(zoomed, finished)
                  << " phaseLumaSpread=0" << '\n';
    }
    std::cout << "CFA neutralization: rawPhaseSpread=" << maxRaw - minRaw << " renderedPhaseLumaSpread=0\n";

    // Nonuniform ramp checks coordinate use and interpolation, not just constant preservation.
    for (int y = 0; y < rawHeight; ++y) {
        for (int x = 0; x < rawWidth; ++x) {
            const size_t i = (y * rawWidth + x) * 3;
            rgb[i] = static_cast<uint8_t>(x % 200);
            rgb[i + 1] = static_cast<uint8_t>(y % 200);
            rgb[i + 2] = 99;
        }
    }
    for (double scale : scales) {
        const double left = scale == 0.5 ? 0 : 3;
        const double top = scale == 0.5 ? 0 : 5;
        resize(rgb.data(), output.data(), scale, left, top);
        constexpr int x = 41, y = 47;
        const int r = static_cast<int>(std::lround(left + (x + 0.5) / scale - 0.5));
        const int g = static_cast<int>(std::lround(top + (y + 0.5) / scale - 0.5));
        const uint32_t pixel = output[y * outputWidth + x];
        check(std::abs(int((pixel >> 16) & 255) - r) <= 1 && std::abs(int((pixel >> 8) & 255) - g) <= 1
              && (pixel & 255) == 99, "Ramp coordinates and interpolation");
        if (scale == 1.0) check(pixel == pack({r, g, 99}), "1:1 crop retains exact RGB samples");
    }
    check(!validViewport(0.49, 0, 0) && !validViewport(4.01, 0, 0) && !validViewport(1, 0.5, 0)
          && !validViewport(4, -1, 0) && !validViewport(4, rawWidth, 0), "Reject invalid viewport");
}
}

int main() {
    checkBayerPhases();
    checkNonuniformBayer();
    checkFullPipeline();
    std::cout << "PreviewPipeline: four CFA orders, pure RGB/H-alpha, CFA suppression, edges, nine zoom scales, modes, Gamma and reuse PASS\n";
}
