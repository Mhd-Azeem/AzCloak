# AZ Consent Shield protocol 1

Consent Shield is an offline usage declaration. Its five flags are bit 0 AI editing, bit 1 face swapping, bit 2 deepfake generation, bit 3 AI training, fine-tuning or dataset inclusion, and bit 4 unauthorized manipulation. The default mask is 31. A selected set is rendered in the human-readable declaration. It makes no request to third-party systems to override their policies.

## Signed XMP

Namespace URI is `https://aztechnova.pages.dev/ns/consent/1.0/`. The packet is XMP in PNG `iTXt` with keyword `XML:com.adobe.xmp`, JPEG APP1 with Adobe's XMP identifier, or WebP `XMP `. The application rejects replacing unrelated XMP. Other chunks and encoded image data are copied. Simple WebP gains an extended container header when needed; its image payload stays the same.

The base64 `ConsentRecord` property decodes to nine UTF-8 fields separated by LF, with no final LF:

1. Protocol number `1`.
2. Lowercase hex of a random 64-bit identifier.
3. Decimal bit mask from 1 through 31.
4. UTC time in ISO 8601 with second precision.
5. Lowercase SHA-256 hex of the DER SubjectPublicKeyInfo.
6. Application version.
7. Lowercase SHA-256 hex of the asset container after removing the AZ packet. Strip clears the WebP XMP feature bit if no independent XMP remains and normalizes a simple WebP to VP8X.
8. Base64 of the DER SubjectPublicKeyInfo.
9. `1` if the matching raster marker is required, otherwise `0`.

The detached signature is base64 DER ECDSA with P-256 and SHA-256. Android uses Android Keystore. Windows uses a per-user non-exportable CNG key. Signing and verification use the same octets on both platforms. The verifier checks the canonical serialized XMP, key fingerprint, signature, encoded asset hash, and marker presence when the record requires one. A valid signature establishes that the corresponding key signed this declaration. Legal ownership and external trust require independent evidence. A valid signature with failed asset binding is reported separately as modified content.

## Pixel marker

A versioned 17-byte packet encodes bytes `41 5A 43 01`, the five-bit mask, the eight identifier bytes, and IEEE CRC32 over the preceding 13 bytes in big-endian order. Its bits are read least-significant first from three repetitions spread across consecutive equal-sized bins in the normalized straight RGBA raster. The first fully opaque pixel in each bin contributes its blue-channel low bit. All bins must contain an opaque pixel. Majority decoding tolerates a single changed replica of a bit. Output preserves alpha and changes each selected blue sample by at most one level. The CRC is an error check and provides no cryptographic authentication.

Marker-only export is explicitly unsigned. If signed metadata disappears, marker recovery provides the identifier and selected restrictions with an unsigned partial status. The app uses PNG for pixel-marker and combined exports and validates the saved pixels, quality and selected layers before publishing the file. If the cloaking engine finds no acceptable result or the joint result fails quality, combined export fails visibly.

## Compatibility and testing scope

C2PA Content Credentials are unsupported in this release. The local ECDSA record uses an AZ namespace and is separate from a C2PA manifest. No C2PA Rust/native SDK, claim-engine integration or profile-compliant signing certificate chain was integrated into both builds. The apps also lack signing-key backup and recovery. Windows WebP needs an installed WIC decoder. Multi-frame images are outside the verified raster export scope.

Future authorized interoperability tests can use synthetic or explicitly consented images, compare the same file before and after metadata stripping, and record tool version, exact embedding layers, whether the restrictions were extracted, and whether declared behavior was honored. No such external tests were run for v0.4.0.
