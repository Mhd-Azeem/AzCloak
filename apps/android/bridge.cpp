#include "cloak.hpp"

#include <jni.h>
#include <stdexcept>
#include <vector>

extern "C" JNIEXPORT jdoubleArray JNICALL Java_az_cloak_Engine_process(
    JNIEnv* env, jobject, jintArray pixels, jint width, jint height, jint mode,
    jobject callback) {
    try {
        const auto count = static_cast<std::int64_t>(width) * height;
        if (width <= 0 || height <= 0 || count > 32'000'000 ||
            env->GetArrayLength(pixels) != count) {
            throw std::invalid_argument("Invalid image dimensions");
        }
        std::vector<jint> packed(static_cast<std::size_t>(count));
        env->GetIntArrayRegion(pixels, 0, static_cast<jsize>(count), packed.data());
        if (env->ExceptionCheck()) return nullptr;
        az::Image input{width, height, std::vector<std::uint8_t>(count * 4)};
        for (std::size_t i = 0; i < packed.size(); ++i) {
            const auto pixel = static_cast<std::uint32_t>(packed[i]);
            input.rgba[i * 4] = pixel >> 16;
            input.rgba[i * 4 + 1] = pixel >> 8;
            input.rgba[i * 4 + 2] = pixel;
            input.rgba[i * 4 + 3] = pixel >> 24;
        }
        const auto callbackType = env->GetObjectClass(callback);
        const auto proceed = env->GetMethodID(callbackType, "proceed", "(II)Z");
        if (!proceed) return nullptr;
        auto result = az::cloak(input, static_cast<az::Mode>(mode), [&](az::Progress progress) {
            return env->CallBooleanMethod(callback, proceed, progress.iteration, progress.limit)
                && !env->ExceptionCheck();
        });
        if (env->ExceptionCheck()) return nullptr;
        for (std::size_t i = 0; i < packed.size(); ++i) {
            const auto* rgba = &result.image.rgba[i * 4];
            packed[i] = static_cast<jint>((std::uint32_t(rgba[3]) << 24) |
                (std::uint32_t(rgba[0]) << 16) | (std::uint32_t(rgba[1]) << 8) | rgba[2]);
        }
        env->SetIntArrayRegion(pixels, 0, static_cast<jsize>(count), packed.data());
        if (env->ExceptionCheck()) return nullptr;
        const jdouble values[]{result.quality.ssim, result.quality.psnr,
                              result.objective, result.cancelled ? 1.0 : 0.0};
        auto metrics = env->NewDoubleArray(4);
        if (metrics) env->SetDoubleArrayRegion(metrics, 0, 4, values);
        return metrics;
    } catch (const std::exception& error) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), error.what());
        return nullptr;
    }
}
