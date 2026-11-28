#pragma once

#include "cloak.hpp"

#include <array>

namespace az {
inline std::array<double, 17> verificationFields(const Verification& result) {
    const auto& q = result.quality;
    const auto& a = result.models[0];
    const auto& b = result.models[1];
    return {q.ssim, q.psnr, q.meanDifference, static_cast<double>(q.maxDifference),
            q.meanChromaDifference, q.sharpnessOriginal, q.sharpnessCandidate,
            q.alphaPreserved ? 1.0 : 0.0, q.passed() ? 1.0 : 0.0,
            static_cast<double>(a.originalClass), static_cast<double>(a.candidateClass),
            a.scoreRms, a.candidateMargin - a.originalMargin,
            static_cast<double>(b.originalClass), static_cast<double>(b.candidateClass),
            b.scoreRms, b.candidateMargin - b.originalMargin};
}
}
