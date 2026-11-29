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

## v0.3.0 synthetic comparisons

- [Host quality and timing](v0.3.0-host.csv) covers Balanced at six sizes, 256 × 256 through 4032 × 3024. SSIM was at least 0.9913, PSNR at least 49.32 dB, and time was 0.54–4.16 seconds. Peak RSS of the full test process was 206,180 KiB. The process also tests both gradients and Strong candidate retention.
- [Held-out MobileNetV2](v0.3.0-mobilenet.csv) retained the v0.2 Maximum top-class change from 605 to 416 on the camera fixture, with a smaller score RMS shift in v0.3.0 (0.301 versus 0.392). JPEG quality 80, half-size resize and the screenshot simulation each eliminated the v0.3 Maximum top-class change. PNG preserved it.
- [Held-out CLIP](v0.3.0-clip.csv) ranked the correct camera and sailboat prompts first before and after Maximum, including all simulated transforms. Without transforms, Maximum image embedding cosine was 0.98093 for the camera and 0.98644 for the sailboat; correct prompt logits increased by 0.442 and 0.386. There is no demonstrated reduction in prompt recognition in this experiment. CLIP ranks fixed text prompts and does not generate captions.
- On the 512 × 512 CLIP fixtures, Maximum took 4.71–5.21 seconds on the Linux host versus 2.71–2.88 seconds in v0.2.0. These isolated fixture trials do not estimate handset performance.

The CLIP research script requires one local MIT-listed [quantized checkpoint](https://huggingface.co/Xenova/clip-vit-base-patch32/tree/acbc9fc) and the matching tokenizer. It verifies both SHA-256 checksums. Fetch these assets separately from the pinned revision, then run the synthetic evaluation in a network-disabled environment. The successful Linux run used:

```sh
unshare --user --map-root-user --net python benchmarks/vision_language.py \
  --model model_quantized.onnx --tokenizer tokenizer.json \
  --previous /path/to/v0.2.0/engine_probe --current build/engine_probe
```

The installed apps contain neither ONNX Runtime nor CLIP. VLM optimization, generated captions, in-app independent inference, facial privacy, and physical device performance remain unverified or unimplemented.

## Consent Shield v0.4.0

[Consent recovery data](v0.4.0-consent.csv) comes from a generated 256 × 256 RGB gradient with opaque alpha. Native tests embedding and extracting XMP in PNG, JPEG and WebP recovered the consent packet and identical decoded pixels. They exercised all five single flags and the combined mask, one corrected marker bit, malformed containers and 49 unmarked raster samples. These are fixture tests, not field error-rate measurements.

The marker survived exact PNG re-encoding, lossless WebP conversion and removal of the AZ metadata in this fixture. JPEG and lossy WebP conversion, resizing, simulated screenshot and social processing, cropping, and the tested brightness and contrast adjustments defeated recovery. The original combined output recovered both layers. Ordinary re-encoding discarded XMP in these tests. Signed record tamper and content binding are tested separately in Windows CI using the production record implementation. Android Keystore runtime and physical device tests are pending.

## AZ AI Consent v0.5.0

Pillow 13 independently parsed the signed universal XMP in the 192×128 synthetic PNG, JPEG and WebP examples. The standalone Python detector recovered the policy fields, verified ECDSA and the encoded-file digest, and detected both an altered declaration and a transplanted packet. ExifTool 13.64 independently extracted the exact standard Rights Usage Terms declaration from all three. XMP insertion preserved all decoded pixels of each encoded input. The PNG also carries the new marker. The standalone detector recovered the unsigned universal policy after XMP removal.

[Universal marker durability](v0.5.0-consent.csv) was measured on a 256×256 synthetic raster. PNG re-encoding, metadata stripping and lossless WebP conversion retained the marker. JPEG, lossy WebP, resizing, cropping, simulated screenshot and social processing, and the tested brightness and contrast adjustments removed it. Encoded-image changes can also invalidate a signed record's image binding. No AI-native detection, compliance, C2PA verification or physical-device tests were performed.

On the 256×256 gradient, the universal marker changed 207 blue samples by one level. The engine measured SSIM 0.999984 and PSNR 77.91 dB without a resolution change. The detector-assisted test blocked the local neural cloak callback on the marked sample with no authorization and invoked it on the same sample in an authorized control. This is a test of the receiving wrapper's chosen policy, separate from AI-native recognition.

## Pixel Consent v0.6.0

[Independent OCR results](v0.6.0-ocr.csv) use Tesseract 5.5.0 English on four generated fixtures, with 76 tested full-image or crop views. No transcript exactly matched the complete notice. Full-image OCR found no text in these tests. At 1080×1440, Maximum yielded 99.26% normalized character and 94.59% word accuracy in the raw crop, and 99.63% character and 97.30% word accuracy in the contrast-enhanced crop at the same source pixel dimensions. Nearest-neighbor enlargement reduced that contrast crop's word accuracy to 72.97%. The textured fixture had zero word accuracy in every tested contrast view at original crop resolution. The scores use edit distance with normalized whitespace and case. They are measurements on synthetic fixtures.

Across direct exports, the lowest SSIM was 0.991473 and the lowest PSNR was 48.32 dB, with exact saved PNG round trips and unchanged source dimensions. For 1080×1440 Maximum, SSIM was 0.994469 and PSNR 50.59 dB. PNG re-encoding and lossless WebP conversion gave the same OCR results; for the contrast crop at original pixel dimensions, JPEG quality 80 scored 83.78%, lossy WebP 56.76%, resize and simulated screenshot 35.14%, and simulated social compression 16.22% word accuracy. After a transform, the fixed-location inspector may miss part of the original box as well as lose pixel contrast.

Run `python benchmarks/pixel_ocr.py build/consent_probe build/engine_probe` with Pillow, Tesseract and English language data. Samples separate the [actual output](../samples/pixel-consent/pixel-consent.png), [raw magnification](../samples/pixel-consent/magnified-raw.png) and [contrast-enhanced magnification](../samples/pixel-consent/magnified-contrast.png).
