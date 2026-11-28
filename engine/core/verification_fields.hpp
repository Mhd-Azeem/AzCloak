#pragma once

#include "cloak.hpp"

#include <array>

namespace az {
inline std::array<double, 13> verificationFields(const Verification& result) {
    const auto& q = result.quality;
    return {q.ssim, q.psnr, q.meanDifference, static_cast<double>(q.maxDifference),
            q.meanChromaDifference, q.sharpnessOriginal, q.sharpnessCandidate,
            q.alphaPreserved ? 1.0 : 0.0, q.passed() ? 1.0 : 0.0,
            static_cast<double>(result.originalClass), static_cast<double>(result.candidateClass),
            result.scoreRms, result.candidateMargin - result.originalMargin};
}
}
