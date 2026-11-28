#include "cloak.hpp"
#include <algorithm>
#include <new>

using Callback = int (*)(int, int);

extern "C" __declspec(dllexport) int process(
    std::uint8_t* pixels, int width, int height, int mode, Callback callback, double* metrics) {
    try {
        const auto count = static_cast<std::int64_t>(width) * height;
        if (!pixels || !metrics || width <= 0 || height <= 0 || count > 32'000'000) return -1;
        az::Image input{width, height, std::vector<std::uint8_t>(pixels, pixels + count * 4)};
        auto result = az::cloak(input, static_cast<az::Mode>(mode), [&](az::Progress p) {
            return !callback || callback(p.iteration, p.limit) != 0;
        });
        std::copy(result.image.rgba.begin(), result.image.rgba.end(), pixels);
        metrics[0] = result.quality.ssim;
        metrics[1] = result.quality.psnr;
        metrics[2] = result.objective;
        return result.cancelled ? 1 : 0;
    } catch (const std::bad_alloc&) {
        return -2;
    } catch (...) {
        return -1;
    }
}
