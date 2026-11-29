#include "cloak.hpp"
#include "network.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <limits>
#include <stdexcept>

namespace az {
namespace {
void validate(const Image& image) {
    if (image.width <= 0 || image.height <= 0 || image.width > 32768 || image.height > 32768 ||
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

struct Parameters { int iterations; int bound; int side; int patience; int step; };

Parameters parameters(Mode mode, std::size_t pixels) {
    switch (mode) {
        case Mode::Light: return {3, 1, 48, 3, 1};
        case Mode::Balanced: return {8, 2, 64, 5, 1};
        case Mode::Strong: return {14, 2, 80, 6, 1};
        case Mode::Maximum: return {24, 3, 96, 8, 1};
        case Mode::Auto: return parameters(pixels > 4'000'000 ? Mode::Light : Mode::Balanced, pixels);
    }
    throw std::invalid_argument("Unknown cloak mode");
}

constexpr std::array<float, 3> mean{0.485f, 0.456f, 0.406f};
constexpr std::array<float, 3> sigma{0.229f, 0.224f, 0.225f};

std::vector<float> sampleImage(const Image& image, int side) {
    const int area = side * side;
    std::vector<float> result(area * 3);
    for (int y = 0; y < side; ++y) {
        const int firstY = (y * image.height + side - 1) / side;
        const int lastY = ( (y + 1) * image.height + side - 1) / side;
        for (int x = 0; x < side; ++x) {
            const int firstX = (x * image.width + side - 1) / side;
            const int lastX = ((x + 1) * image.width + side - 1) / side;
            std::array<double, 3> sums{};
            const int top = std::min(firstY, image.height - 1);
            const int left = std::min(firstX, image.width - 1);
            const int bottom = std::max(top + 1, lastY);
            const int right = std::max(left + 1, lastX);
            for (int iy = top; iy < bottom; ++iy) {
                for (int ix = left; ix < right; ++ix) {
                    const auto i = (static_cast<std::size_t>(iy) * image.width + ix) * 4;
                    const double alpha = image.rgba[i + 3] / 255.0;
                    for (int c = 0; c < 3; ++c)
                        sums[c] += alpha * image.rgba[i + c] / 255.0 + (1 - alpha) * mean[c];
                }
            }
            const double count = static_cast<double>(bottom - top) * (right - left);
            for (int c = 0; c < 3; ++c)
                result[c * area + y * side + x] = static_cast<float>((sums[c] / count - mean[c]) / sigma[c]);
        }
    }
    return result;
}

float luminance(const std::uint8_t* rgba) {
    return (54 * rgba[0] + 183 * rgba[1] + 19 * rgba[2]) / 256.f;
}
}

std::string_view engineVersion() { return "0.6.0"; }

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
    double absolute = 0, color = 0, sharpBefore = 0, sharpAfter = 0;
    int maximum = 0;
    bool alpha = true;
    std::size_t edges = 0;
    for (int y = 0; y < original.height; ++y) {
        for (int x = 0; x < original.width; ++x) {
            const auto offset = (static_cast<std::size_t>(y) * original.width + x) * 4;
            const auto* a = original.rgba.data() + offset;
            const auto* b = candidate.rgba.data() + offset;
            alpha &= a[3] == b[3];
            for (int c = 0; c < 3; ++c) {
                const int difference = std::abs(a[c] - b[c]);
                absolute += difference;
                maximum = std::max(maximum, difference);
            }
            color += std::abs((a[0] - a[1]) - (b[0] - b[1])) +
                     std::abs((a[2] - a[1]) - (b[2] - b[1]));
            const auto addEdge = [&](std::size_t stride) {
                if (a[3] != 255 || a[stride + 3] != 255) return;
                sharpBefore += std::abs(luminance(a) - luminance(a + stride));
                sharpAfter += std::abs(luminance(b) - luminance(b + stride));
                ++edges;
            };
            if (x + 1 < original.width) addEdge(4);
            if (y + 1 < original.height) addEdge(static_cast<std::size_t>(original.width) * 4);
        }
    }
    const auto pixels = original.rgba.size() / 4;
    return {std::min(1.0, windowTotal / windows),
            mse > 0 ? 10 * std::log10(65025 / mse) : std::numeric_limits<double>::infinity(),
            absolute / (pixels * 3), maximum, color / (pixels * 2),
            edges ? sharpBefore / edges : 0, edges ? sharpAfter / edges : 0, alpha};
}

Verification verify(const Image& original, const Image& candidate) {
    sameSize(original, candidate);
    constexpr int side = 64;
    const auto originalInput = sampleImage(original, side);
    const auto candidateInput = sampleImage(candidate, side);
    Verification result{compare(original, candidate), {}};
    for (std::size_t i = 0; i < result.models.size(); ++i) {
        const auto model = static_cast<Model>(i);
        const auto before = predict(originalInput, side, -1, model, false);
        const auto after = predict(candidateInput, side, before.top, model, false);
        double squared = 0;
        for (std::size_t j = 0; j < before.scores.size(); ++j) {
            const double difference = before.scores[j] - after.scores[j];
            squared += difference * difference;
        }
        result.models[i] = {before.top, after.top, std::sqrt(squared / before.scores.size()),
                            before.margin, after.margin};
    }
    return result;
}

Result cloak(const Image& original, Mode mode, const std::function<bool(Progress)>& proceed) {
    validate(original);
    const auto settings = parameters(mode, original.rgba.size() / 4);
    const int side = settings.side;
    const int area = side * side;
    std::vector<int> deltas(area * 3);
    Image candidate = original;
    Result best{original, compare(original, original), 0, false};
    if (proceed && !proceed({0, settings.iterations})) {
        best.cancelled = true;
        return best;
    }
    const int modelCount = (mode == Mode::Strong || mode == Mode::Maximum) ? 2 : 1;
    const auto originalInput = sampleImage(original, side);
    std::array<Prediction, 2> current{};
    std::array<int, 2> targets{};
    std::array<float, 2> referenceMargins{};
    for (int m = 0; m < modelCount; ++m) {
        current[m] = predict(originalInput, side, -1, static_cast<Model>(m));
        targets[m] = current[m].top;
        referenceMargins[m] = current[m].margin;
    }
    int stagnant = 0;
    for (int iteration = 1; iteration <= settings.iterations; ++iteration) {
        if (proceed && !proceed({iteration, settings.iterations})) {
            best.cancelled = true;
            return best;
        }
        std::array<double, 2> gradientScale{};
        for (int m = 0; m < modelCount; ++m) {
            for (const float value : current[m].gradient) gradientScale[m] += std::abs(value);
            gradientScale[m] = std::max(gradientScale[m], 1e-12);
        }
        bool changed = false;
        for (std::size_t i = 0; i < deltas.size(); ++i) {
            double g = 0;
            for (int m = 0; m < modelCount; ++m) g += current[m].gradient[i] / gradientScale[m];
            const int direction = (g > 0) - (g < 0);
            const int next = std::clamp(deltas[i] + direction * settings.step,
                                        -settings.bound * 4, settings.bound * 4);
            changed |= next != deltas[i];
            deltas[i] = next;
        }
        if (!changed) break;
        for (int y = 0; y < original.height; ++y) {
            if (y % 128 == 0 && proceed && !proceed({iteration, settings.iterations})) {
                best.cancelled = true;
                return best;
            }
            const int gridRow = y * side / original.height * side;
            for (int x = 0; x < original.width; ++x) {
                const int grid = gridRow + x * side / original.width;
                const auto offset = (static_cast<std::size_t>(y) * original.width + x) * 4;
                if (original.rgba[offset + 3] != 255) continue;
                for (int c = 0; c < 3; ++c) {
                    const int quarters = deltas[c * area + grid];
                    // Deterministic fractional quantization of the learned direction.
                    // The pattern never introduces a change where the model update is zero.
                    const int rank = (x + 3 * y + c) & 3;
                    const int delta = (quarters < 0 ? -1 : 1) * ((std::abs(quarters) + rank) / 4);
                    candidate.rgba[offset + c] = static_cast<std::uint8_t>(
                        std::clamp(original.rgba[offset + c] + delta, 0, 255));
                }
            }
        }
        const auto candidateInput = sampleImage(candidate, side);
        double objective = 0;
        for (int m = 0; m < modelCount; ++m) {
            if (proceed && !proceed({iteration, settings.iterations})) {
                best.cancelled = true;
                return best;
            }
            current[m] = predict(candidateInput, side, targets[m], static_cast<Model>(m));
            objective += (current[m].margin - referenceMargins[m]) / modelCount;
        }
        const auto quality = compare(original, candidate);
        if (quality.passed() && objective > best.objective + 1e-4) {
            best = {candidate, quality, objective, false};
            stagnant = 0;
        } else if (++stagnant >= settings.patience) {
            break;
        }
    }
    return best;
}
}
