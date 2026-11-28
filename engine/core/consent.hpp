#pragma once
#include <cstdint>
#include <span>
#include <vector>

namespace az::consent {
using Bytes = std::vector<std::uint8_t>;
// 0 removes our packet, 1 extracts it, 2 inserts/replaces it.
// 3 embeds a pixel marker, 4 extracts it from straight RGBA.
Bytes transform(int operation, std::span<const std::uint8_t> input,
                std::span<const std::uint8_t> options);
}
