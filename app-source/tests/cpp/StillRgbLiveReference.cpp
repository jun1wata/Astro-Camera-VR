#include "preview_pipeline.hpp"

#include <array>
#include <cassert>
#include <fstream>
#include <iostream>
#include <string>

int main() {
    constexpr int width = 13, height = 11;
    std::array<uint8_t, width * height> mosaic{};
    for (int i = 0; i < width * height; ++i) {
        mosaic[i] = static_cast<uint8_t>(i * 113 + i / width * 29 + 7);
    }
    for (int pattern = 0; pattern < 4; ++pattern) {
        std::array<uint8_t, width * height * 3> live{}, still{};
        qhypreview::debayer(mosaic.data(), live.data(), width, height, static_cast<qhypreview::Bayer>(pattern));
        std::ifstream in("still-rgb8-" + std::to_string(pattern) + ".bin", std::ios::binary);
        in.read(reinterpret_cast<char*>(still.data()), still.size());
        assert(in && in.peek() == std::char_traits<char>::eof() && live == still);
    }
    std::cout << "StillRgbLiveReference PASS: RGB8 before correction, all 1716 samples match existing C++ debayer\n";
}
