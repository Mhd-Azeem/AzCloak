# Engine v0.2.0

The shared CPU engine implements forward and reverse passes through the pretrained SqueezeNet 1.1 ONNX Model Zoo network. It differentiates the margin of the original top-ranked class against its strongest current competitor. The model works on a normalized RGB sampled grid. The optimizer projects each update onto mode-specific integer RGB bounds and applies updates to the source raster. Resampling is limited to model input. The output raster retains its decoded original dimensions and alpha values.

| Mode | Model grid | Maximum iterations | Per-channel bound | Patience |
|---|---:|---:|---:|---:|
| Light | 48 × 48 | 3 | 1 | 3 |
| Balanced | 64 × 64 | 8 | 2 | 5 |
| Strong | 80 × 80 | 14 | 2 | 6 |
| Maximum | 96 × 96 | 24 | 3 | 8 |

All modes use one network. Auto selects Light or Balanced according to image size and, on Android, power saver and heap. Iterations stop on a stationary projected update, a plateau in valid objective improvement, the iteration limit, or cancellation. Android retains the existing thermal pause. There is no wall-clock deadline.

Candidate gating requires matching dimensions, alpha preservation, RGB SSIM of at least 0.99, PSNR of at least 40 dB, a maximum RGB delta of three code values and a luminance edge check. An app decodes each exported PNG or Android lossless WebP again and checks exact pixel equality with the already validated full-resolution candidate. The manual verifier reports model output at a common 64 × 64 resolution and rejects mismatched dimensions before computing pixel metrics. Both verification views show a sampled difference image amplified by a factor of 32.

SqueezeNet 1.1 is declared Apache-2.0 by its [ONNX Model Zoo model card](https://huggingface.co/onnxmodelzoo/squeezenet1.1-7). All weights are bundled at build time. Its small-input adaptation uses global spatial averaging. The manual verifier uses this same network, so its findings do not establish independent transfer. Face recognition, deepfake resistance and AI training protection have not been demonstrated. Processing is CPU-only, and device-level calibration and full dependency review are pending.
