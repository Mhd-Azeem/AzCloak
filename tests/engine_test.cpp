#include "cloak.hpp"
#include "network.hpp"

#include <algorithm>
#include <chrono>
#include <cmath>
#include <iostream>
#include <random>
#include <stdexcept>

void check(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}

int main() {
    std::mt19937 random(42);
    std::vector<float> input(3 * 48 * 48);
    for (auto& value : input) value = (static_cast<int>(random() % 200) - 100) / 100.f;
    auto verifyGradient = [&](az::Model model) {
        const auto baseline = az::predict(input, 48, -1, model);
        check(baseline.scores.size() == 1000, "pretrained classifier output count");
        const auto strongest = std::max_element(baseline.gradient.begin(), baseline.gradient.end(),
            [](float a, float b) { return std::abs(a) < std::abs(b); });
        const auto index = strongest - baseline.gradient.begin();
        check(std::abs(*strongest) > 0.001f, "expected a nonzero input gradient");
        constexpr float step = 0.001f;
        input[index] += step;
        const auto forward = az::predict(input, 48, baseline.top, model);
        input[index] -= 2 * step;
        const auto backward = az::predict(input, 48, baseline.top, model);
        input[index] += step;
        const float numerical = (forward.margin - backward.margin) / (2 * step);
        check(std::abs(numerical - *strongest) < std::max(0.025f, std::abs(*strongest) * 0.12f),
              "native backpropagation did not agree with finite difference");
        return baseline.scores;
    };
    check(verifyGradient(az::Model::Squeeze11) != verifyGradient(az::Model::Squeeze10),
          "the bundled checkpoints must produce distinct results");

    for (const int size : {256, 512, 1024, 2048, 3840, 4032}) {
        const int height = size == 3840 ? 2160 : size == 4032 ? 3024 : size;
        az::Image image{size, height, std::vector<std::uint8_t>(size * height * 4, 255)};
        for (int y = 0; y < height; ++y) {
            for (int x = 0; x < size; ++x) {
                const auto offset = (y * size + x) * 4;
                image.rgba[offset] = 40 + x * 170 / size;
                image.rgba[offset + 1] = 70 + y * 130 / height;
                image.rgba[offset + 2] = 100 + (x + y) * 50 / (size + height);
            }
        }
        image.rgba[3] = 0;
        const auto start = std::chrono::steady_clock::now();
        const auto result = az::cloak(image, az::Mode::Balanced);
        const auto seconds = std::chrono::duration<double>(std::chrono::steady_clock::now() - start).count();
        check(result.quality.passed(), "quality guard");
        check(result.image.width == size && result.image.height == height, "resolution");
        check(result.image.rgba[3] == 0 && result.image.rgba[0] == image.rgba[0], "alpha and RGB");
        check(result.objective > 0 && !result.cancelled, "optimization");
        const auto verification = az::verify(image, result.image);
        check(verification.quality.passed() && verification.models[0].scoreRms > 0, "verification");
        std::cout << size << 'x' << height << ',' << seconds << ',' << result.quality.ssim << ','
                  << result.quality.psnr << ',' << result.quality.meanDifference << ','
                  << result.quality.maxDifference << ',' << result.objective << ','
                  << verification.models[0].scoreRms << '\n';
        if (size != 256) continue;
        std::vector<int> limits;
        for (auto mode : {az::Mode::Light, az::Mode::Balanced, az::Mode::Strong, az::Mode::Maximum}) {
            const auto cancelled = az::cloak(image, mode, [&](auto progress) {
                if (progress.iteration == 0) limits.push_back(progress.limit);
                return false;
            });
            check(cancelled.cancelled && cancelled.image.rgba == image.rgba, "cancel before optimization");
        }
        check(std::is_sorted(limits.begin(), limits.end()) &&
              std::adjacent_find(limits.begin(), limits.end()) == limits.end(), "mode differentiation");
        const auto partial = az::cloak(image, az::Mode::Maximum, [](auto p) { return p.iteration < 2; });
        check(partial.cancelled && partial.objective > 0 && partial.quality.passed(), "cancel after valid candidate");
        const auto strong = az::cloak(image, az::Mode::Strong);
        check(strong.objective > 0 && strong.quality.passed() && strong.image.rgba != result.image.rgba,
              "two-model optimization produced no distinct valid candidate");
        auto wrong = image;
        wrong.width /= 2;
        wrong.rgba.resize(wrong.rgba.size() / 2);
        try {
            az::verify(image, wrong);
            throw std::runtime_error("mismatched dimensions accepted");
        } catch (const std::invalid_argument&) {}
    }
}
