#include "network.hpp"

#include <algorithm>
#include <iterator>
#include <span>
#include <numeric>
#include <stdexcept>
#include <utility>

namespace az {
namespace {
enum class Op { Conv, Relu, MaxPool, Concat };
struct Layer {
    Op op;
    int input, other, channels, kernel, stride, pad;
    unsigned offset;
};
namespace primary {
#include "squeeze_weights.inc"
}
namespace secondary {
#include "squeeze_alternate.inc"
}

struct Tensor {
    int channels, side;
    std::vector<float> values;
    Tensor(int c, int s) : channels(c), side(s), values(c * s * s) {}
    int index(int c, int y, int x) const { return (c * side + y) * side + x; }
};

using Indices = std::vector<int>;
Tensor evaluate(const Layer& layer, const Tensor& input, const Tensor& other, Indices& picks, const float* weights) {
    switch (layer.op) {
        case Op::Relu: {
            auto result = input;
            for (auto& value : result.values) value = std::max(0.f, value);
            return result;
        }
        case Op::Concat: {
            Tensor result(input.channels + other.channels, input.side);
            auto tail = std::copy(input.values.begin(), input.values.end(), result.values.begin());
            std::copy(other.values.begin(), other.values.end(), tail);
            return result;
        }
        case Op::MaxPool: {
            Tensor result(input.channels, (input.side - layer.kernel) / layer.stride + 1);
            picks.resize(result.values.size());
            for (int c = 0; c < result.channels; ++c) {
                for (int y = 0; y < result.side; ++y) {
                    for (int x = 0; x < result.side; ++x) {
                        int best = input.index(c, y * layer.stride, x * layer.stride);
                        for (int ky = 0; ky < layer.kernel; ++ky) {
                            for (int kx = 0; kx < layer.kernel; ++kx) {
                                int i = input.index(c, y * layer.stride + ky, x * layer.stride + kx);
                                if (input.values[i] > input.values[best]) best = i;
                            }
                        }
                        int i = result.index(c, y, x);
                        result.values[i] = input.values[best];
                        picks[i] = best;
                    }
                }
            }
            return result;
        }
        case Op::Conv: {
            const int kernel = layer.kernel;
            const int count = input.channels * kernel * kernel;
            Tensor result(layer.channels, (input.side + 2 * layer.pad - kernel) / layer.stride + 1);
            const float* w = weights + layer.offset;
            for (int c = 0; c < result.channels; ++c) {
                for (int y = 0; y < result.side; ++y) {
                    for (int x = 0; x < result.side; ++x) {
                        float sum = w[result.channels * count + c];
                        for (int k = 0; k < input.channels; ++k) {
                            for (int ky = 0; ky < kernel; ++ky) {
                                const int iy = y * layer.stride + ky - layer.pad;
                                if (iy < 0 || iy >= input.side) continue;
                                for (int kx = 0; kx < kernel; ++kx) {
                                    const int ix = x * layer.stride + kx - layer.pad;
                                    if (ix >= 0 && ix < input.side)
                                        sum += input.values[input.index(k, iy, ix)] *
                                            w[c * count + (k * kernel + ky) * kernel + kx];
                                }
                            }
                        }
                        result.values[result.index(c, y, x)] = sum;
                    }
                }
            }
            return result;
        }
    }
    throw std::logic_error("Invalid model layer");
}

void backprop(const Layer& layer, const Tensor& result, const Tensor& input, const Indices& picks,
              const std::vector<float>& gradient, std::vector<float>& dx, std::vector<float>& dy,
              const float* weights) {
    switch (layer.op) {
        case Op::Relu:
            for (std::size_t i = 0; i < dx.size(); ++i)
                if (input.values[i] > 0) dx[i] += gradient[i];
            return;
        case Op::Concat:
            for (std::size_t i = 0; i < dx.size(); ++i) dx[i] += gradient[i];
            for (std::size_t i = 0; i < dy.size(); ++i) dy[i] += gradient[i + dx.size()];
            return;
        case Op::MaxPool:
            for (std::size_t i = 0; i < picks.size(); ++i) dx[picks[i]] += gradient[i];
            return;
        case Op::Conv:
            const int kernel = layer.kernel;
            const int count = input.channels * kernel * kernel;
            const float* w = weights + layer.offset;
            for (int c = 0; c < result.channels; ++c) {
                for (int y = 0; y < result.side; ++y) {
                    for (int x = 0; x < result.side; ++x) {
                        const float upstream = gradient[result.index(c, y, x)];
                        if (upstream == 0) continue;
                        for (int k = 0; k < input.channels; ++k) {
                            for (int ky = 0; ky < kernel; ++ky) {
                                const int iy = y * layer.stride + ky - layer.pad;
                                if (iy < 0 || iy >= input.side) continue;
                                for (int kx = 0; kx < kernel; ++kx) {
                                    const int ix = x * layer.stride + kx - layer.pad;
                                    if (ix >= 0 && ix < input.side)
                                        dx[input.index(k, iy, ix)] += upstream *
                                            w[c * count + (k * kernel + ky) * kernel + kx];
                                }
                            }
                        }
                    }
                }
            }
    }
}
}

Prediction predict(const std::vector<float>& input, int side, int target,
                   Model model, bool gradient) {
    const auto layers = model == Model::Squeeze11 ? std::span<const Layer>{primary::layers}
                                                  : std::span<const Layer>{secondary::layers};
    const float* weights = model == Model::Squeeze11 ? primary::weights : secondary::weights;
    if (side < 31 || side > 224 || input.size() != static_cast<unsigned>(3 * side * side))
        throw std::invalid_argument("Invalid SqueezeNet input");
    std::vector<Tensor> tensors;
    tensors.reserve(std::size(layers) + 1);
    tensors.emplace_back(3, side);
    tensors.front().values = input;
    std::vector<Indices> picks(std::size(layers));
    for (std::size_t i = 0; i < std::size(layers); ++i) {
        const auto& layer = layers[i];
        tensors.push_back(evaluate(layer, tensors[layer.input], tensors[layer.other], picks[i], weights));
    }
    const auto& final = tensors.back();
    const int area = final.side * final.side;
    Prediction result;
    result.scores.resize(final.channels);
    for (int c = 0; c < final.channels; ++c) {
        auto begin = final.values.begin() + c * area;
        result.scores[c] = std::accumulate(begin, begin + area, 0.f) / area;
    }
    result.top = static_cast<int>(std::max_element(result.scores.begin(), result.scores.end()) -
                                  result.scores.begin());
    if (target < 0) target = result.top;
    if (target >= final.channels) throw std::invalid_argument("Invalid class index");
    int challenger = target == 0 ? 1 : 0;
    for (int c = 0; c < final.channels; ++c)
        if (c != target && result.scores[c] > result.scores[challenger]) challenger = c;
    result.margin = result.scores[challenger] - result.scores[target];
    if (!gradient) return result;
    std::vector<std::vector<float>> gradients;
    gradients.reserve(tensors.size());
    for (const auto& tensor : tensors) gradients.emplace_back(tensor.values.size());
    std::fill_n(gradients.back().begin() + challenger * area, area, 1.f / area);
    std::fill_n(gradients.back().begin() + target * area, area, -1.f / area);
    for (std::size_t i = std::size(layers); i > 0; --i) {
        const auto& layer = layers[i - 1];
        backprop(layer, tensors[i], tensors[layer.input], picks[i - 1], gradients[i],
                 gradients[layer.input], gradients[layer.other], weights);
    }
    result.gradient = std::move(gradients.front());
    return result;
}
}
