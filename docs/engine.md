# Engine v0.3.0

The shared CPU engine implements forward and reverse passes through two distinct pretrained ONNX Model Zoo SqueezeNet checkpoints. It differentiates the margin of the original top-ranked class against its strongest current competitor. The model works on a normalized RGB sampled grid. The optimizer projects each update onto mode-specific integer RGB bounds and applies updates to the source raster. Resampling is limited to model input. The output raster retains its decoded original dimensions and alpha values.

| Mode | Model grid | Maximum iterations | Per-channel bound | Patience |
|---|---:|---:|---:|---:|
| Light | 48 × 48 | 3 | 1 | 3 |
| Balanced | 64 × 64 | 8 | 2 | 5 |
| Strong | 80 × 80 | 14 | 2 | 6 |
| Maximum | 96 × 96 | 24 | 3 | 8 |

Light, Balanced and Auto use SqueezeNet 1.1-7. Strong and Maximum evaluate SqueezeNet 1.1-7 and the separately weighted 1.0-12 checkpoint sequentially. The optimizer sums input gradients after per-model L1 normalization and retains valid candidates by mean margin improvement. Both checkpoints are from the SqueezeNet family. Auto selects Light or Balanced according to image size and, on Android, power saver and heap. Iterations stop on a stationary projected update, a plateau in valid objective improvement, the iteration limit, or cancellation. Android retains the existing thermal pause. There is no wall-clock deadline.

Candidate gating requires matching dimensions, alpha preservation, RGB SSIM of at least 0.99, PSNR of at least 40 dB, a maximum RGB delta of three code values and a luminance edge check. An app decodes each exported PNG or Android lossless WebP again and checks exact pixel equality with the already validated full-resolution candidate. The manual verifier reports model output at a common 64 × 64 resolution and rejects mismatched dimensions before computing pixel metrics. Both verification views show a sampled difference image amplified by a factor of 32.

Both checkpoints are listed as Apache-2.0 in the [model notices](../models/NOTICE.txt). Their SHA-256 hashes are checked before build-time conversion. The app includes native weights and runs CPU-only. Models are evaluated sequentially to release transient tensors between evaluations. The verifier shows both checkpoints as optimization-capable, without labeling them independent. The separate synthetic benchmark uses MobileNetV2 and CLIP, which neither app ships. Face recognition, deepfake resistance and AI training protection have not been demonstrated. Processing is CPU-only, and device-level calibration and full dependency review are pending.

The CLIP research benchmark evaluates prompt rankings and image embedding cosine similarity. It provides no generated captions or object detection, and v0.3.0 lacks a CLIP gradient path and an in-app VLM comparison dashboard. A score change alone is insufficient evidence of disrupted understanding. The user-reported unchanged v0.2.0 class is compatible with its score-RMS metric, which reports logit displacement irrespective of top-class changes. The exact private photo pair was not used in these synthetic benchmarks.
