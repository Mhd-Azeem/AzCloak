# Host benchmark and initial evidence

`host.csv` records a single optimized C++ run of the Balanced mode on synthetic RGB gradients, using the development Linux environment (Intel Xeon Platinum 8573C). Timings exclude fixture construction and validation-filter measurements. Candidate dimensions and transparent-patch preservation were checked as part of the test. Input validation and immediate cancellation also passed.

At the tested sizes, candidate SSIM was at least 0.9968 and PSNR was about 54.15 dB. The unmodified input has zero feature displacement by definition. The held-out filter changed by about 0.0278. The uniform ±2 pixel-noise baseline shifted that filter by roughly 0.078 and uses a larger effective perturbation budget than these candidates. These values measure filter response and cannot establish AI protection or superiority over a matched-energy noise baseline.

PNG/JPEG/WebP round trips, JPEG compression, social-media transforms, screenshots, independent AI models, thermal behavior, battery usage, physical device compatibility, and GPU usage have no measured results in this report.
