#include "cloak.hpp"
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>
#include <string_view>

az::Image read(const char* path, int width, int height) {
    az::Image image{width, height, std::vector<std::uint8_t>(static_cast<std::size_t>(width) * height * 4)};
    std::ifstream stream(path, std::ios::binary);
    stream.read(reinterpret_cast<char*>(image.rgba.data()), image.rgba.size());
    if (!stream || stream.peek() != std::ifstream::traits_type::eof()) {
        throw std::runtime_error("Unexpected RGBA file length");
    }
    return image;
}

int main(int argc, char** argv) {
    try {
        if (argc != 6 && argc != 7) throw std::invalid_argument("Usage: probe cloak|compare width height input output");
        const int width = std::stoi(argv[2]), height = std::stoi(argv[3]);
        if (width <= 0 || height <= 0 || static_cast<long long>(width) * height > 32'000'000)
            throw std::invalid_argument("Invalid dimensions");
        auto original = read(argv[4], width, height);
        const std::string_view operation = argv[1];
        if (operation == "cloak") {
            const auto mode = argc == 7 ? static_cast<az::Mode>(std::stoi(argv[6])) : az::Mode::Balanced;
            auto result = az::cloak(original, mode);
            std::ofstream output(argv[5], std::ios::binary);
            output.write(reinterpret_cast<const char*>(result.image.rgba.data()), result.image.rgba.size());
            output.close();
            if (!output) throw std::runtime_error("Could not write output");
        } else if (operation == "compare") {
            auto candidate = read(argv[5], width, height);
            const auto result = az::verify(original, candidate);
            const auto& quality = result.quality;
            std::cout << quality.ssim << ',' << quality.psnr << ','
                      << result.models[0].scoreRms << '\n';
        } else {
            throw std::invalid_argument("Unknown operation");
        }
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
