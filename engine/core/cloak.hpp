#pragma once

#include <array>
#include <cstdint>
#include <functional>
#include <string_view>
#include <vector>

namespace az {
struct Image {
    int width;
    int height;
    std::vector<std::uint8_t> rgba;
};

struct Quality {
    double ssim;
    double psnr;
    double meanDifference;
    int maxDifference;
    double meanChromaDifference;
    double sharpnessOriginal;
    double sharpnessCandidate;
    bool alphaPreserved;
    bool passed() const {
        return ssim >= 0.99 && psnr >= 40 && maxDifference <= 3 &&
               alphaPreserved && sharpnessCandidate + 0.05 >= sharpnessOriginal * 0.98;
    }
};

enum class Mode { Light, Balanced, Strong, Maximum, Auto };

struct Progress {
    int iteration;
    int limit;
};

struct Result {
    Image image;
    Quality quality;
    double objective;
    bool cancelled;
};

Quality compare(const Image& original, const Image& candidate);
struct ModelComparison {
    int originalClass, candidateClass;
    double scoreRms, originalMargin, candidateMargin;
};
struct Verification {
    Quality quality;
    std::array<ModelComparison, 2> models;
};
Verification verify(const Image& original, const Image& candidate);
std::string_view engineVersion();
Result cloak(const Image& original, Mode mode,
             const std::function<bool(Progress)>& proceed = {});
}
