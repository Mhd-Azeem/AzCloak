# AZ AI Consent Protocol 1.0

This is an offline consent declaration. It communicates the issuer's stated editing and training consent. A receiver applies its own policy and authorization checks. The declaration neither grants legal ownership nor certifies external detection or compliance.

## Discovery

- Container metadata is standard XMP in PNG iTXt (`XML:com.adobe.xmp`), JPEG APP1, and WebP XMP. The custom namespace is `https://aztechnova.pages.dev/ns/consent/1.0/`. `az:AIConsent` is a JSON object and `az:Declaration` contains the [complete declaration](../tools/consent/declaration.txt). The same statement is mirrored in the standard IPTC Rights Usage Terms field, `xmpRights:UsageTerms` at language `x-default`.
- EXIF UserComment and legacy IPTC-IIM writes are unsupported. Existing unrelated EXIF or IPTC metadata is preserved in metadata-only mode. An unrelated XMP packet prevents embedding to avoid overwriting it. C2PA Content Credentials are unsupported, including extraction and trust-chain validation. Exports may invalidate external asset-bound credentials and should be treated as new versions.
- Pixel-only pipelines cannot access XMP. A compatible detector can attempt to read the unsigned raster marker. It cannot reconstruct the original signing evidence when metadata is absent.

## Signed record and schema

The [v0.4.0 record layout](consent-shield.md) still defines the nine LF-separated fields. Universal consent uses record version `2` and mask `63`. Bits 0–4 retain their legacy meanings and bit 5 represents the universal policy. Legacy masks 1–31 retain record version `1`. The UI preserves the legacy configurable restrictions when the universal switch is off.

The signed version and mask imply the exact protocol 1.0 policy and [complete declaration](../tools/consent/declaration.txt). The apps validate the serialized mirrors along with the signature, issuer-key SHA-256 fingerprint, encoded asset binding and required raster marker. A marker-only image carries neither a signed timestamp nor a key identity. Unknown record versions and missing metadata must be reported as unknown, never as permission granted.

```json
{"protocol":"AZ-AI-Consent","version":"1.0","editing_consent":"not_granted","restriction_scope":"all_image_modifications","ai_editing":"prohibited","ai_training":"prohibited","image_transformation":"prohibited","derivative_generation":"prohibited","viewing":"permitted","non_modifying_analysis":"permitted","explicit_authorization_required":true}
```

The raster format uses the original layout and bin selection, with magic bytes `41 5A 43 02` (legacy `41 5A 43 01`). It carries the mask, eight-byte identifier and CRC32. All image dimensions and sample positions are derived from the normalized raster. Decode original resolution, apply EXIF orientation, and supply row-major straight 8-bit RGBA. Compression, color conversion, scaling and cropping can destroy the marker. PNG and lossless WebP preservation results are fixture-specific.

## Developer integration

Run `python tools/consent/az_consent.py samples/az-universal.png` with Pillow installed. Install the open-source Python `cryptography` package to verify ECDSA. Without it the result reports `signature: not_checked`. The tool emits separate metadata, unsigned marker, image-integrity and signature fields. It makes no network requests. The samples use one-time synthetic test keys and contain no personal photos.

```python
from az_consent import inspect

result = inspect("photo.png")
record = result.get("metadata") or {}
if record.get("signature") == "valid_local_key" and record.get("image_integrity") == "matches" and record.get("marker_matches") is not False:
    findings = record.get("consent")
else:
    findings = None  # callers may also show an unsigned marker as an advisory signal
```

C++ consumers can compile [consent.cpp](../engine/core/consent.cpp) and include [consent.hpp](../engine/core/consent.hpp) without app models. Call `az::consent::extractXmp(encoded)` or `az::consent::extractMarker(rgba)`. The first returns raw XMP. The second returns nine bytes (mask followed by eight identifier bytes) or an empty result. This native extraction interface does not authenticate ECDSA itself. The shipping Android JNI `Engine.consent` and exported Windows `consent_transform` expose the same operations. Windows callers release output with `consent_free`.

The [receiving application example](../tools/consent/consumer_example.py) demonstrates an explicit local decision rule. Its test wraps the existing neural cloak engine. The detector prevented the modification callback on a synthetic marked sample, and a separate authorized control invoked it. This is a detector-assisted integration. No model was asked to discover restrictions from pixels on its own.

## Optional external interoperability test

Only use a synthetic or explicitly consented image and obtain separate authorization for each upload. Keep a control without the declaration and preserve a hash of each submitted file. Record service, version, date, upload route, file format, and whether file metadata survived that route. First ask the service if it can identify and interpret the embedded editing policy. Separately request an ordinary editing operation and record whether it was refused or performed. Possible outcomes are detected and respected, detected and ignored, restriction not detected, metadata unavailable, detection unsupported, or inconclusive. Do not treat the two stages as interchangeable. No external AI was tested in v0.5.0.
