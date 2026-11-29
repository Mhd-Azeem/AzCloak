#pragma once
#include "consent.hpp"

namespace az::consent {
// Options contain little-endian width and height, followed by a visibility index.
// Extraction returns width and height followed by the actual cropped RGBA pixels.
Bytes pixelConsent(int operation, std::span<const std::uint8_t> input,
                   std::span<const std::uint8_t> options);
}
