#pragma once
#include <cstdint>
#include <span>
#include <vector>

namespace az::consent {
using Bytes = std::vector<std::uint8_t>;
Bytes maximumConsent(std::span<const std::uint8_t> base, std::span<const std::uint8_t> options);
// 0 removes our packet, 1 extracts it, 2 inserts/replaces it.
// 3 embeds a pixel marker, 4 extracts it from straight RGBA.
// 5 returns the universal declaration; 6 returns the universal XMP policy mirror.
Bytes transform(int operation, std::span<const std::uint8_t> input,
                std::span<const std::uint8_t> options = {});
inline Bytes extractXmp(std::span<const std::uint8_t> encoded) { return transform(1, encoded); }
inline Bytes extractMarker(std::span<const std::uint8_t> rgba) { return transform(4, rgba); }
}
