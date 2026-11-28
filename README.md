# AZ Cloak v0.1.0

AZ Cloak is an experimental offline image-cloaking prototype for Android and Windows. It applies bounded gradient-guided pixel changes and retains candidates that meet its visual-quality thresholds. AI protection effectiveness remains unverified.

## Platform builds

- Android uses Kotlin, Compose, and the shared C++ engine through JNI. Build with JDK 17, Gradle 8.11.1, Android SDK 35, NDK 27.0.12077973, and CMake 3.22.1. From `apps/android`, run `gradle lintRelease assembleRelease -PprototypeSigning=true`. The experimental APK uses a development key. Preserve your key privately if you need future updates to install over an existing APK.
- Windows uses WPF over the shared C++ engine. Build with Visual Studio 2022 C++ tools, CMake and the .NET 8 SDK. From the repository root, run `cmake -S . -B build -A x64`, then `cmake --build build --config Release`. Run `dotnet publish apps/windows/AzCloak.csproj -c Release -r win-x64 --self-contained true -p:NativeEngine=ABSOLUTE_PATH_TO_DLL -o artifacts/portable`. The native DLL is normally located at `build/apps/windows/Release/azcloak_native.dll`. Launch `AzCloak.exe` from the resulting folder. With Inno Setup installed, compile `apps/windows/installer.iss` from a checkout containing the portable folder.

Android supports a single image, on-device preview, and gallery PNG export. Windows accepts one or more images and writes PNGs to a selected folder. Windows WebP import requires a compatible system imaging codec. Both applications strip source metadata during PNG export. Processing uses the CPU and stops on convergence, iteration limit, or cancellation. Core modes use different filter counts, pixel bounds, and iteration budgets.

## Verification

Run `cmake -S . -B build -DCMAKE_BUILD_TYPE=Release && cmake --build build && ctest --test-dir build --output-on-failure`. See [technical notes](docs/engine.md), [benchmark and effectiveness report](benchmarks/README.md), and [privacy policy](PRIVACY.md).
