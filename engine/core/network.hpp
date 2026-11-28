#pragma once
#include <vector>

namespace az {
enum class Model { Squeeze11, Squeeze10 };

struct Prediction {
    std::vector<float> scores;
    std::vector<float> gradient;
    int top;
    float margin;
};

// Input is model-normalized planar RGB. The optional target/competitor defines
// the score difference to differentiate through the frozen graph.
Prediction predict(const std::vector<float>& input, int side, int target = -1,
                   Model model = Model::Squeeze11, bool gradient = true);
}
