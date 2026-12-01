#include "cloak.hpp"
#include "consent.hpp"
#include "pixel_consent.hpp"

#include <algorithm>
#include <stdexcept>
#include <utility>

namespace az::consent {
Bytes maximumConsent(std::span<const std::uint8_t> base, std::span<const std::uint8_t> options) {
    // Dimensions (9), marker (9), then the original decoded RGBA.
    if (options.size() < 18 || options.size() - 18 != base.size() || options[9] != 63)
        throw std::invalid_argument("Invalid Maximum Protection input");
    const auto number = [&](int offset) {
        std::uint32_t value = 0;
        for (int i = 0; i < 4; ++i) value |= std::uint32_t(options[offset + i]) << (i * 8);
        return value;
    };
    const auto width = number(0), height = number(4);
    if (!width || !height || width > 32768 || height > 32768 ||
        std::uint64_t(width) * height * 4 != base.size() || base.size() / 4 > 32'000'000)
        throw std::invalid_argument("Invalid Maximum Protection dimensions");
    const auto original = options.subspan(18);
    const Image before{static_cast<int>(width), static_cast<int>(height), {original.begin(), original.end()}};
    Bytes dimensions(options.begin(), options.begin() + 9);
    const auto marker = options.subspan(9, 9);
    const auto withinQuality = [&](Bytes& bytes) {
        Image candidate{before.width, before.height, std::move(bytes)};
        const auto quality = compare(before, candidate);
        bytes = std::move(candidate.rgba);
        return quality.ssim >= .99 && quality.psnr >= 40 && quality.alphaPreserved &&
            quality.sharpnessCandidate + .05 >= quality.sharpnessOriginal * .98;
    };
    const auto attachMarker = [&](std::span<const std::uint8_t> pixels) {
        try { return transform(3, pixels, marker); }
        catch (const std::invalid_argument&) { return Bytes{}; }
    };
    const auto pack = [&](Bytes bytes, int layers, int visibility) {
        // Preserve existing layers, then attempt the optical rights notice.
        for (int level = 2; level >= 0; --level) {
            dimensions[8] = static_cast<std::uint8_t>(level);
            try {
                auto optical = pixelConsent(12, bytes, dimensions);
                if (layers & 1) optical = attachMarker(optical);
                if (!optical.empty() && optical != bytes && withinQuality(optical)) {
                    bytes = std::move(optical);
                    layers |= 4;
                    break;
                }
            } catch (const std::invalid_argument&) { break; }
        }
        bytes.insert(bytes.begin(), {static_cast<std::uint8_t>(layers),
                                      static_cast<std::uint8_t>(visibility)});
        return bytes;
    };
    // Prefer more layers, then stronger microtext, on the chosen cloak raster.
    int bestVisibility = -1;
    Bytes pixelOnly, combinedFallback;
    int fallbackVisibility = -1;
    for (int level = 2; level >= 0; --level) {
        dimensions[8] = static_cast<std::uint8_t>(level);
        Bytes pixel;
        try { pixel = pixelConsent(7, base, dimensions); }
        catch (const std::invalid_argument&) { break; }
        auto combined = attachMarker(pixel);
        if (!combined.empty() && withinQuality(combined)) {
            auto packed = pack(combined, 3, level);
            if (packed[0] & 4) return packed;
            if (combinedFallback.empty()) {
                combinedFallback = std::move(packed);
                fallbackVisibility = level;
            }
        }
        if (pixelOnly.empty() && withinQuality(pixel)) {
            pixelOnly = std::move(pixel);
            bestVisibility = level;
        }
    }
    if (fallbackVisibility >= 0) return combinedFallback;
    if (!pixelOnly.empty()) return pack(std::move(pixelOnly), 2, bestVisibility);
    auto marked = attachMarker(base);
    if (!marked.empty() && withinQuality(marked)) return pack(std::move(marked), 1, 255);
    return pack(Bytes(base.begin(), base.end()), 0, 255);
}
}
