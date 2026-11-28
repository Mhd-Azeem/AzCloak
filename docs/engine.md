# Engine

The C++20 engine operates on 8-bit RGBA pixels. Its surrogate feature banks apply horizontal and vertical high-pass filters followed by a bounded nonlinear activation. The optimizer differentiates the feature displacement objective analytically. Updates are projected into a mode-specific per-channel bound. Smooth patches permit one one-level change per channel. Partially transparent patches are excluded. A diagonal filter over overlapping patches provides a held-out feature measurement.

The best candidate must improve the optimization objective and meet mean non-overlapping 8×8 RGB SSIM ≥ 0.99 and RGB PSNR ≥ 40 dB. The engine starts from the original and stops when it finds two consecutive iterations without a meaningful valid improvement. Cancellation checkpoints occur between groups of rows and iterations. No wall-clock deadline is imposed.

No external model weights or image datasets are distributed. The filter banks are project code under Apache-2.0. The Compose stack and .NET/WPF toolchain use their upstream licenses. Platform packaging and a complete transitive license audit are pending verification.

## Prototype limitations

Filter displacement is a research metric. Face-region analysis, trained recognition surrogates, transfer to independent AI models, deepfake resistance, manipulation resistance, and training protection remain unverified. The current release scope has CPU processing only. Android adapts Auto mode for low heap or battery saver and pauses at severe thermal status. Physical thermal behavior and device stability require testing.

Android offers a comparison slider. Windows offers a comparison toggle with zoom. Android has a 12 MP safety cap and Windows has a 16 MP application cap. Windows batches export immediately after internal engine validation. Android retains viable candidates after cancellation. PNG export re-decodes the written file and checks that its pixels equal the validated candidate. There are no JPEG or WebP exporters, GPU acceleration, or Android notification-based processing controls.
