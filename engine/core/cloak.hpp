#pragma once

#include <cstdint>
#include <functional>
#include <span>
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
double featureShift(const Image& original, const Image& candidate, bool independent);
Result cloak(const Image& original, Mode mode,
             const std::function<bool(Progress)>& proceed = {});
}
