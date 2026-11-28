#include "cloak.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace az {
namespace {
void validate(const Image& image) {
    if (image.width <= 0 || image.height <= 0 ||
        static_cast<std::uint64_t>(image.width) * image.height > 32'000'000 ||
        image.rgba.size() != static_cast<std::size_t>(image.width) * image.height * 4) {
        throw std::invalid_argument("Invalid RGBA image or more than 32 megapixels");
    }
}

void sameSize(const Image& original, const Image& candidate) {
    validate(original);
    validate(candidate);
    if (original.width != candidate.width || original.height != candidate.height) {
        throw std::invalid_argument("Image dimensions differ");
    }
}

// Fixed differentiable filter banks. These are feature surrogates, not pretrained
// recognition networks. The third bank is reserved for validation.
constexpr std::array<std::array<float, 4>, 3> kernels{{
    {1, -1, 1, -1}, {1, 1, -1, -1}, {1, -1, -1, 1}
}};

struct Response {
    float value;
    float derivative;
};

Response response(const Image& image, const std::array<std::size_t, 4>& offsets,
                  int channel, int model) {
    float sum = 0;
    for (int i = 0; i < 4; ++i) {
        sum += kernels[model][i] * image.rgba[offsets[i] + channel];
    }
    const float value = std::tanh(sum / 36.f);
    return {value, (1 - value * value) / 36.f};
}

std::array<std::size_t, 4> patch(const Image& image, int x, int y) {
    const auto top = (static_cast<std::size_t>(y) * image.width + x) * 4;
    const auto stride = static_cast<std::size_t>(image.width) * 4;
    return {top, top + 4, top + stride, top + stride + 4};
}

double shift(const Image& original, const Image& candidate, int begin, int end) {
    double total = 0;
    std::size_t count = 0;
    const int step = begin == 2 ? 1 : 2;
    for (int y = 0; y + 1 < original.height; y += step) {
        for (int x = 0; x + 1 < original.width; x += step) {
            const auto offsets = patch(original, x, y);
            if (std::any_of(offsets.begin(), offsets.end(),
                            [&](auto offset) { return original.rgba[offset + 3] != 255; })) {
                continue;
            }
            for (int model = begin; model < end; ++model) {
                for (int channel = 0; channel < 3; ++channel) {
                    const double difference = response(candidate, offsets, channel, model).value -
                        response(original, offsets, channel, model).value;
                    total += difference * difference;
                    ++count;
                }
            }
        }
    }
    return count ? std::sqrt(total / count) : 0;
}

struct Parameters { int iterations; int bound; int models; };
Parameters parameters(Mode mode, std::size_t pixels) {
    switch (mode) {
        case Mode::Light: return {2, 1, 1};
        case Mode::Balanced: return {4, 2, 2};
        case Mode::Strong: return {7, 3, 2};
        case Mode::Maximum: return {10, 4, 2};
        case Mode::Auto: return parameters(pixels > 4'000'000 ? Mode::Light : Mode::Balanced, pixels);
    }
    throw std::invalid_argument("Unknown cloak mode");
}
}

Quality compare(const Image& original, const Image& candidate) {
    sameSize(original, candidate);
    double squaredError = 0;
    double windowTotal = 0;
    std::size_t windows = 0;
    for (int y = 0; y < original.height; y += 8) {
        for (int x = 0; x < original.width; x += 8) {
            for (int channel = 0; channel < 3; ++channel) {
                double a = 0, b = 0, aa = 0, bb = 0, ab = 0;
                int n = 0;
                for (int row = y; row < std::min(y + 8, original.height); ++row) {
                    for (int col = x; col < std::min(x + 8, original.width); ++col) {
                        const auto offset = (static_cast<std::size_t>(row) * original.width + col) * 4;
                        const double p = original.rgba[offset + channel];
                        const double q = candidate.rgba[offset + channel];
                        squaredError += (p - q) * (p - q);
                        a += p; b += q; aa += p * p; bb += q * q; ab += p * q;
                        ++n;
                    }
                }
                a /= n; b /= n; aa = aa / n - a * a;
                bb = bb / n - b * b; ab = ab / n - a * b;
                constexpr double c1 = 6.5025, c2 = 58.5225;
                windowTotal += ((2 * a * b + c1) * (2 * ab + c2)) /
                    ((a * a + b * b + c1) * (aa + bb + c2));
                ++windows;
            }
        }
    }
    const double mse = squaredError / (original.rgba.size() / 4 * 3);
    return {std::min(1.0, windowTotal / windows),
            mse > 0 ? 10 * std::log10(65025 / mse) : std::numeric_limits<double>::infinity()};
}

double featureShift(const Image& original, const Image& candidate, bool independent) {
    sameSize(original, candidate);
    return independent ? shift(original, candidate, 2, 3) : shift(original, candidate, 0, 2);
}

Result cloak(const Image& original, Mode mode, const std::function<bool(Progress)>& proceed) {
    validate(original);
    const auto settings = parameters(mode, original.rgba.size() / 4);
    Image candidate = original;
    Result best{original, {1, std::numeric_limits<double>::infinity()}, 0, false};
    int stagnant = 0;
    for (int iteration = 0; iteration < settings.iterations; ++iteration) {
        for (int y = 0; y + 1 < original.height; y += 2) {
            if (y % 32 == 0 && proceed && !proceed({iteration, settings.iterations})) {
                best.cancelled = true;
                return best;
            }
            for (int x = 0; x + 1 < original.width; x += 2) {
                const auto offsets = patch(original, x, y);
                if (std::any_of(offsets.begin(), offsets.end(),
                                [&](auto offset) { return original.rgba[offset + 3] != 255; })) {
                    continue;
                }
                for (int channel = 0; channel < 3; ++channel) {
                    std::array<float, 4> gradient{};
                    for (int model = 0; model < settings.models; ++model) {
                        const auto reference = response(original, offsets, channel, model);
                        const auto current = response(candidate, offsets, channel, model);
                        // The small feature-space target offset breaks the zero-gradient
                        // symmetry at the original image. No pixel noise is injected.
                        const float direction = reference.value > 0 ? -1.f : 1.f;
                        const float slope = (current.value - reference.value + 0.01f * direction) *
                            current.derivative;
                        for (int i = 0; i < 4; ++i) {
                            gradient[i] += slope * kernels[model][i];
                        }
                    }
                    const auto [low, high] = std::minmax_element(offsets.begin(), offsets.end(),
                        [&](auto a, auto b) {
                            return original.rgba[a + channel] < original.rgba[b + channel];
                        });
                    const bool smooth = original.rgba[*high + channel] -
                        original.rgba[*low + channel] < 8;
                    const auto strongest = std::max_element(gradient.begin(), gradient.end(),
                        [](float a, float b) { return std::abs(a) < std::abs(b); });
                    const int bound = smooth ? 1 : settings.bound;
                    for (int i = 0; i < 4; ++i) {
                        if (smooth && (iteration != 0 || gradient.begin() + i != strongest)) {
                            continue;
                        }
                        const auto index = offsets[i] + channel;
                        const int base = original.rgba[index];
                        const int step = (gradient[i] > 0) - (gradient[i] < 0);
                        const int value = std::clamp(candidate.rgba[index] + step,
                                                     std::max(0, base - bound),
                                                     std::min(255, base + bound));
                        candidate.rgba[index] = static_cast<std::uint8_t>(value);
                    }
                }
            }
        }
        if (proceed && !proceed({iteration, settings.iterations})) {
            best.cancelled = true;
            return best;
        }
        const auto quality = compare(original, candidate);
        const double objective = shift(original, candidate, 0, settings.models);
        if (quality.ssim >= 0.99 && quality.psnr >= 40 && objective > best.objective + 1e-6) {
            best = {candidate, quality, objective, false};
            stagnant = 0;
        } else if (++stagnant == 2) {
            break;
        }
    }
    if (proceed && !proceed({settings.iterations, settings.iterations})) {
        best.cancelled = true;
    }
    return best;
}
}
