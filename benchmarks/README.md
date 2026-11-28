# Host benchmark and initial evidence

`host.csv` records a single optimized C++ run of the Balanced mode on synthetic RGB gradients, using the development Linux environment (Intel Xeon Platinum 8573C). Timings exclude fixture construction and validation-filter measurements. Candidate dimensions and transparent-patch preservation were checked as part of the test. Input validation and immediate cancellation also passed. An additional host run peaked at 147,792 KiB of resident memory across the five test sizes, including the comparison and baseline buffers.

At the tested sizes, candidate SSIM was at least 0.9968 and PSNR was about 54.15 dB. The unmodified input has zero feature displacement by definition. The held-out filter changed by about 0.0278. The uniform ±2 pixel-noise baseline shifted that filter by roughly 0.078 and uses a larger effective perturbation budget than these candidates. These values measure filter response and cannot establish AI protection or superiority over a matched-energy noise baseline.

## Codec and resize measurements

`roundtrip.csv` compares a 512×512 synthetic fixture with its candidate and a shuffled, equal-energy pixel-delta baseline. Each comparison applies the same transform to the original and candidate. PNG and lossless WebP round trips preserved both sets of modified opaque pixels exactly. The candidate's held-out response shift declined from 0.02777 to 0.00445 after Lanczos half-size scaling followed by JPEG quality 80. After JPEG or scaling, the matched-noise baseline produced a larger response shift.

Reproduce with Pillow and a C++20 compiler:

```sh
g++ -std=c++20 -O3 -Iengine/core engine/core/cloak.cpp benchmarks/probe.cpp -o /tmp/azcloak-probe
python benchmarks/roundtrip.py /tmp/azcloak-probe
```

These are codec simulations, separate from the applications' export implementations. Screenshot testing, independent AI models, thermal behavior, battery usage, physical device compatibility, and GPU usage have no measured results in this report.
