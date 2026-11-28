add_library(azcloak_native SHARED bridge.cpp)
target_link_libraries(azcloak_native PRIVATE azcloak)
