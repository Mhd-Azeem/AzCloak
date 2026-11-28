#include "cloak.hpp"
#include <chrono>
#include <iostream>
#include <random>
#include <stdexcept>

void check(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}

int main() {
    for (const int size : {256, 512, 1024, 2048, 3840}) {
        const int height = size == 3840 ? 2160 : size;
        az::Image input{size, height, std::vector<std::uint8_t>(size * height * 4, 255)};
        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < size; ++x) {
                const auto offset = (y * size + x) * 4;
                input.rgba[offset] = 40 + x * 170 / size;
                input.rgba[offset + 1] = 70 + y * 130 / height;
                input.rgba[offset + 2] = 100 + (x + y) * 50 / (size + height);
            }
        }
        input.rgba[3] = 0;
        const auto start = std::chrono::steady_clock::now();
        auto result = az::cloak(input, az::Mode::Balanced);
        const auto seconds = std::chrono::duration<double>(std::chrono::steady_clock::now() - start);
        check(result.quality.ssim >= 0.99 && result.quality.psnr >= 40, "quality");
        check(result.image.rgba[3] == 0 && result.image.rgba[0] == input.rgba[0], "transparent patch");
        check(result.objective > 0 && !result.cancelled, "optimization");
        check(az::cloak(input, az::Mode::Balanced, [](auto) { return false; }).cancelled, "cancel");
        auto noise = input;
        std::mt19937 rng(123);
        for (std::size_t i = 4; i < noise.rgba.size(); ++i) {
            if (i % 4 != 3) noise.rgba[i] += static_cast<int>(rng() % 5) - 2;
        }
        std::cout << size << 'x' << height << ',' << seconds.count() << ',' << result.quality.ssim
                  << ',' << result.quality.psnr << ',' << az::featureShift(input, result.image, false)
                  << ',' << az::featureShift(input, result.image, true) << ','
                  << az::featureShift(input, noise, true) << '\n';
    }
    try {
        az::cloak({0, 4, {}}, az::Mode::Light);
        throw std::runtime_error("invalid input accepted");
    } catch (const std::invalid_argument&) {}
}
