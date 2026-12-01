# AZ Cloak v0.8.0

AZ Cloak is an experimental offline image-cloaking prototype for Android and Windows. It applies bounded pretrained SqueezeNet-guided pixel changes and retains candidates that meet its visual-quality thresholds. AI protection effectiveness remains unverified.

## Build-time model setup

From the repository root, install Python 3.12 and run:

```sh
python -m pip install onnx==1.23.2
python models/prepare.py build/squeeze_weights.inc
```

The generator verifies both upstream SHA-256 hashes and embeds the weights in the compiled native library. The installed apps do not contact the model host. See [model notice](models/NOTICE.txt) and [engine notes](docs/engine.md).

## Platform builds

- Android uses Kotlin, Compose, and the shared C++ engine through JNI. Build with JDK 17, Gradle 8.11.1, Android SDK 35, NDK 27.0.12077973, and CMake 3.22.1. From `apps/android`, run `gradle lintRelease assembleRelease -PprototypeSigning=true`. The experimental APK uses a development key. Preserve your key privately if you need future updates to install over an existing APK.
- Windows uses WPF over the shared C++ engine. Build with Visual Studio 2022 C++ tools, CMake and the .NET 8 SDK. From the repository root, run `cmake -S . -B build -A x64`, then `cmake --build build --config Release`. Run `dotnet publish apps/windows/AzCloak.csproj -c Release -r win-x64 --self-contained true -p:NativeEngine=ABSOLUTE_PATH_TO_DLL -o artifacts/portable`. The native DLL is normally located at `build/apps/windows/Release/azcloak_native.dll`. Launch `AzCloak.exe` from the resulting folder. With Inno Setup installed, compile `apps/windows/installer.iss` from a checkout containing the portable folder.

Android supports a single image, on-device preview, and gallery PNG or lossless WebP export. Windows accepts one or more images and writes PNGs to a selected folder. Windows WebP import requires a compatible system imaging codec. Both applications validate decoded lossless exports pixel-for-pixel and strip source metadata. The Verify Protection view detects dimension mismatches and reports quality metrics and both bundled classifiers’ outputs. Processing uses the CPU and stops on convergence, iteration limit, or cancellation. Core modes use different filter counts, pixel bounds, and iteration budgets.

## Verification

Run `cmake -S . -B build -DCMAKE_BUILD_TYPE=Release && cmake --build build && ctest --test-dir build --output-on-failure`. See [technical notes](docs/engine.md), [benchmark and effectiveness report](benchmarks/README.md), and [privacy policy](PRIVACY.md).

Strong and Maximum use two pretrained SqueezeNet checkpoints. Independent MobileNetV2 and CLIP research runs separately on synthetic inputs. See [benchmarks](benchmarks/README.md) for the measured results.

## Consent Shield

Open **Consent** on Android or **Consent Shield** on Windows to embed restrictions or verify a file. Home retains AI Cloak Only. Consent Shield offers signed metadata, an unsigned pixel marker, or both. Enable **Also apply AI Cloak** for combined export. See [protocol and compatibility](docs/consent-shield.md) and [recovery tests](benchmarks/v0.4.0-consent.csv).

AZ AI Consent adds a default universal editing restriction, standard XMP usage terms, and a standalone [offline JSON detector](tools/consent/az_consent.py). See the [protocol and integration guide](docs/ai-consent-protocol.md) and [synthetic samples](samples).

Pixel Consent adds an English notice rendered into existing image pixels and a Pixel Inspector with offline OCR. See [settings, layout and limitations](docs/pixel-consent.md).

### Maximum Protection

In **AZ AI Consent**, select the original photo and use **Maximum Protection**. It tries the existing cloak profiles from Maximum through Light until it finds a valid candidate, tries Pixel Consent from Maximum readability down, and uses the existing watermark where the image supports it. The preset prefers both raster consent layers where they fit the quality budget. It verifies and signs the final universal consent record. The result shows which layers were applied or omitted. Images already carrying an AZ consent record or detectable marker are rejected for reprocessing. AI-native recognition and compliance remain unverified.

### Optical Consent Shield
Maximum Protection attempts a faint, repeated pixel-rendered notice: **AI EDITING NOT AUTHORIZED**. It is composited before final watermark and signature verification, and omitted if size, opacity or quality gates prevent application. AI recognition and refusal remain unverified. Other consent modes are unchanged.
