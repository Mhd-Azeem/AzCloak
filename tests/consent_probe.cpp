#include "consent.hpp"

#include <fstream>
#include <iostream>
#include <iterator>
#include <stdexcept>
#include <string>

az::consent::Bytes read(const char* path) {
    std::ifstream file(path, std::ios::binary);
    if (!file) throw std::runtime_error("Could not read test input");
    return {std::istreambuf_iterator<char>(file), std::istreambuf_iterator<char>()};
}

int main(int argc, char** argv) {
    try {
        if (argc != 4 && argc != 5) throw std::runtime_error("Operation, input, output and optional packet required");
        auto input = read(argv[2]);
        auto options = argc == 5 ? read(argv[4]) : az::consent::Bytes{};
        const auto data = az::consent::transform(std::stoi(argv[1]), input, options);
        std::ofstream output(argv[3], std::ios::binary);
        if (!data.empty())
            output.write(reinterpret_cast<const char*>(data.data()), static_cast<std::streamsize>(data.size()));
        output.close();
        if (!output) throw std::runtime_error("Failed to write output");
        return 0;
    } catch (const std::exception& error) {
        std::cerr << error.what() << '\n';
        return 1;
    }
}
