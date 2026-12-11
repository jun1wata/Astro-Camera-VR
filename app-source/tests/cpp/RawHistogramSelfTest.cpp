#include "raw_histogram.hpp"
#include "preview_pipeline.hpp"
#include "preview_color.hpp"

#include <algorithm>
#include <cassert>
#include <chrono>
#include <cmath>
#include <iostream>
#include <numeric>
#include <vector>

using qhy::histogram::Counts;
using qhy::histogram::sample;

static int sum(const Counts& bins, int channel) {
    const auto start = bins.begin() + channel * 256;
    return std::accumulate(start, start + 256, 0);
}

static void checkFixtures() {
    Counts counts{};
    assert(!sample(nullptr, 0, 2, 2, 2, 0, 0, counts));
    const int width = 17, height = 19, stride = 23;
    std::vector<uint8_t> raw((height - 1) * stride + width, 254);
    assert(!sample(raw.data(), raw.size(), width, height, stride, -1, 0, counts));
    assert(!sample(raw.data(), raw.size() - 1, width, height, stride, 0, 0, counts));
    assert(!sample(raw.data(), raw.size(), width, height, width - 1, 0, 0, counts));
    assert(!sample(raw.data(), raw.size(), 1, height, stride, 0, 0, counts));
    for (int redY = 0; redY < 2; redY++) {
        for (int redX = 0; redX < 2; redX++) {
            for (const auto& values : std::array<std::array<uint8_t, 4>, 6>{{
                    {{0, 0, 0, 0}}, {{255, 255, 255, 255}}, {{255, 0, 0, 0}},
                    {{0, 255, 255, 0}}, {{0, 0, 0, 255}}, {{51, 11, 22, 233}}
            }}) {
                for (int y = 0; y < height; y++) {
                    for (int x = 0; x < width; x++) {
                        int phase = (((y & 1) ^ redY) * 2) + ((x & 1) ^ redX);
                        raw[y * stride + x] = values[phase];
                    }
                }
                const auto original = raw;
                assert(sample(raw.data(), raw.size(), width, height, stride, redX, redY, counts));
                // x=16 is excluded because its tile would cross the tight right edge.
                Counts expected{};
                expected[values[0]] += 2;
                expected[256 + values[1]] += 2;
                expected[256 + values[2]] += 2;
                expected[512 + values[3]] += 2;
                assert(counts == expected && raw == original);
            }
        }
    }

    // Independent coordinate reference: include only parity-preserving positions in the first
    // two rows/columns of each 16px block, and exclude a partial 2x2 tile at an edge.
    for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) raw[y * stride + x] = static_cast<uint8_t>(y * 7 + x * 3);
    }
    Counts reference{};
    for (int y = 0; y < height - 1; y++) {
        for (int x = 0; x < width - 1; x++) {
            if (x % 16 > 1 || y % 16 > 1) continue;
            // An odd sensor ROI X shifts RGGB to GRBG. Use that delivered phase directly.
            int color = (x & 1) == (y & 1) ? 1 : (y & 1) == 0 ? 0 : 2;
            ++reference[color * 256 + raw[y * stride + x]];
        }
    }
    assert(sample(raw.data(), raw.size(), width, height, stride, 1, 0, counts));
    assert(counts == reference);
    const auto* counterAddress = counts.data();
    assert(sample(raw.data(), raw.size(), width, height, stride, 1, 0, counts));
    assert(counts == reference && counts.data() == counterAddress);
}

int main() {
    checkFixtures();
    constexpr int width = qhypreview::rawWidth, height = qhypreview::rawHeight;
    std::vector<uint8_t> raw(width * height);
    for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
            raw[y * width + x] = static_cast<uint8_t>(x * 13 + y * 19 + (x & 1) * 21 + (y & 1) * 64);
        }
    }
    const auto original = raw;
    Counts counts{};
    assert(sample(raw.data(), raw.size(), width, height, width, 0, 0, counts));
    assert(sum(counts, 0) == 24797 && sum(counts, 1) == 49594 && sum(counts, 2) == 24797);
    const Counts expected = counts;
    Counts reference{};
    for (int y = 0; y < height; y++) {
        for (int x = 0; x < width; x++) {
            if (y % 16 > 1 || x % 16 > 1) continue;
            int color = (x & 1) + (y & 1);
            ++reference[color * 256 + raw[y * width + x]];
        }
    }
    assert(expected == reference);

    std::vector<uint8_t> rgb(raw.size() * 3);
    std::vector<uint32_t> preview(qhypreview::outputWidth * qhypreview::outputHeight);
    qhypreview::debayer(raw.data(), rgb.data(), width, height, qhypreview::Bayer::RGGB);
    int lut[768];
    for (bool color : {false, true}) {
        for (double scale : {0.5, 2.0}) {
            const double x = scale == 0.5 ? 0 : 117, y = scale == 0.5 ? 0 : 219;
            for (double gamma : {1.0, 1.9}) {
                const double gains[] = {43.0 / 82, 43.0 / 107, 1.0};
                for (int i = 0; i < 768; i++) {
                    const double gain = color ? gains[i / 256] : 1.0;
                    lut[i] = static_cast<int>(std::lround(255 * std::pow((i % 256) * gain / 255, 1 / gamma)));
                }
                qhypreview::resize(rgb.data(), preview.data(), scale, x, y);
                if (color) qhypreview::finishColor(preview.data(), lut);
                else qhypreview::finish(preview.data(), false, lut);
                assert(sample(raw.data(), raw.size(), width, height, width, 0, 0, counts) && counts == expected);
                assert(raw == original);
            }
        }
    }
    std::array<double, 300> timings{};
    for (auto& us : timings) {
        auto start = std::chrono::steady_clock::now();
        bool ok = sample(raw.data(), raw.size(), width, height, width, 0, 0, counts);
        auto elapsed = std::chrono::steady_clock::now() - start;
        us = std::chrono::duration<double, std::micro>(elapsed).count();
        assert(ok && counts == expected);
    }
    std::sort(timings.begin(), timings.end());
    const double mean = std::accumulate(timings.begin(), timings.end(), 0.0) / timings.size();
    std::cout << "RawHistogram: all phases, shifted ROI, fixed tiles/stride/bounds, pure colors, gradient, "
              << "synthetic RAW vs independent counts, viewport/mode/Gamma invariance and RAW intact PASS\n"
              << "HOST rawHistogramUs mean=" << mean << " median=" << timings[150]
              << " p95=" << timings[284] << " max=" << timings.back() << " runs=" << timings.size() << "\n"
              << "sampleCount=" << sum(counts, 0) << ',' << sum(counts, 1) << ',' << sum(counts, 2)
              << " saturated=" << counts[255] << ',' << counts[511] << ',' << counts[767] << "\n";
}
