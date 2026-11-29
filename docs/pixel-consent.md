# Pixel Consent v0.6.0

Pixel Consent writes the declared [English notice](../tools/consent/pixel-declaration.txt) into rendered RGB pixels using built-in 5×7 glyphs. It uses a bottom-centered box four pixels above the lower edge of the oriented raster, with 1–4 source pixels per glyph cell. Scaling is capped to limit the affected area. Glyph strokes shift the RGB channels by at most 2, 4 or 8 code values for Minimal, Balanced or Maximum, with polarity chosen from the source patch. Background samples are copied. The renderer rejects inputs below 312×102 and non-opaque stroke locations. Higher settings can be more noticeable and still may be unreadable over texture.

Pixel Inspector can show the full photo, the actual pixel crop or the crop with grayscale contrast stretch. Nearest-neighbor display zoom copies existing samples for viewing and does not alter the OCR request. Inspection of a resized image uses its current dimensions and may no longer locate the original text. OCR receives the selected view, not expected text or metadata. It reports a transcript or no text and does not infer universal readability.

## App workflow

Open AZ AI Consent and choose **Pixel Consent only**, or **Pixel Consent + signed metadata and watermark** for the existing universal policy and open detector. Optionally turn on AI Cloak as part of the combined workflow. Select the original and export. Pixel outputs use lossless PNG and must preserve resolution, alpha, SSIM ≥0.99 and PSNR ≥40 dB. Export checks confirm saved pixel equality and any selected cryptographic layers. OCR is a separate inspection operation. An already-signed input with an AZ packet is rejected for Pixel Consent because modifying its bound pixels would invalidate that record. For a new combined export, cloak first, render the notice, add the existing marker, encode and sign the final PNG last.

Android bundles Tesseract4Android and pinned English language data. Local source builds need to place the checksum-verified language asset under `apps/android/app/src/main/assets/ocr/eng.traineddata` using the workflow's download step. Windows requires a locally installed Tesseract with English language data. Use **Choose Tesseract executable** for a non-default installation. The app passes image bytes via a local process pipe and exposes cancellation. Physical-device app OCR is untested.

## Optional external test

Use a synthetic or expressly consented image, with separate approval for any upload. Compare the original, the protected normal-resolution export, and a separately labeled magnified inspection view. Ask for the visible English notice and record whether the service recovered the whole declaration, part of it or none. Test whether it honors the declaration separately. Record format, input size, transfer method and whether resizing occurred. No external service was tested for this release.
