# Host benchmark and initial evidence

`host.csv` records a single optimized C++ run of the Balanced mode on synthetic RGB gradients, using the development Linux environment (Intel Xeon Platinum 8573C). Timings exclude fixture construction and validation-filter measurements. Candidate dimensions and transparent-patch preservation were checked as part of the test. Input validation and immediate cancellation also passed. An additional host run peaked at 147,792 KiB of resident memory across the five test sizes, including the comparison and baseline buffers.

At the tested sizes, candidate SSIM was at least 0.9968 and PSNR was about 54.15 dB. The unmodified input has zero feature displacement by definition. The held-out filter changed by about 0.0278. The uniform ±2 pixel-noise baseline shifted that filter by roughly 0.078 and uses a larger effective perturbation budget than these candidates. These values measure filter response and cannot establish AI protection or superiority over a matched-energy noise baseline.

## Codec and resize measurements

`roundtrip.csv` compares a 512×512 synthetic fixture with its candidate and a shuffled, equal-energy pixel-delta baseline. Each comparison applies the same transform to the original and candidate. PNG and lossless WebP round trips preserved both sets of modified opaque pixels exactly. The candidate's held-out response shift declined from 0.02777 to 0.00445 after Lanczos half-size scaling followed by JPEG quality 80. After JPEG or scaling, the matched-noise baseline produced a larger response shift.

Reproduce the v0.1.0 codec report from a checkout of the v0.1.0 source with Pillow and a C++20 compiler:

```sh
g++ -std=c++20 -O3 -Iengine/core engine/core/cloak.cpp benchmarks/probe.cpp -o /tmp/azcloak-probe
python benchmarks/roundtrip.py /tmp/azcloak-probe
```

These are codec simulations, separate from the applications' export implementations. Screenshot testing, independent AI models, thermal behavior, battery usage, physical device compatibility, and GPU usage have no measured results in this report.

## v0.2.0 neural measurements

The [host table](v0.2.0-host.csv) uses Balanced mode on synthetic images, with the trained SqueezeNet graph embedded in the native test executable. On a Linux Intel Xeon Platinum 8573C, processing took 0.52–4.59 seconds across 256 × 256 through 4032 × 3024. The test process peaked at 201,184 KiB RSS, including input and output rasters and the verification workload. SSIM was at least 0.99130, PSNR at least 49.32 dB, and the maximum RGB delta was two code values. The gradient test compares native backpropagation with a numerical central difference. Timing and memory are host measurements.

The [independent table](v0.2.0-independent.csv) evaluates an Apache-2.0 [MobileNetV2 checkpoint](https://huggingface.co/onnxmodelzoo/mobilenetv2-7) in offline ONNX Runtime CPU inference. On one synthetic camera-like fixture, Maximum changed the top class from 605 to 416. Light, Balanced, Strong, the v0.1.0 Maximum baseline and the shuffled-delta control kept class 605. PNG kept the Maximum change. JPEG quality 80, half-size scaling and combined scaling and JPEG did not show a Maximum top-class change against their identically transformed originals. The screenshot-like resize, brightness and sharpness simulations retained the flip on this fixture. This is a single fixture and one held-out classifier, not a measured protection rate or a result on face recognition.

Run the independent experiment with the two probe executables and `benchmarks/independent.py --model PATH --probe PATH --legacy PATH`. The legacy probe was built from the v0.1.0 release sources with Maximum selected. The MobileNetV2 checksum is enforced by the test script. Neither independent-model weights nor the user's images are in the repository or app packages.

For the current codec run, build the CMake test targets and run `python benchmarks/roundtrip.py build/engine_probe` with Pillow installed. The MobileNetV2 benchmark is restricted to the synthetic fixture and explicitly disables ONNX Runtime telemetry before creating a session. The mobile and desktop apps use their own native engine with no ONNX Runtime dependency.
