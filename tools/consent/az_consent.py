"""Offline AZ consent detector for PNG, JPEG, WebP or decoded RGBA."""
import argparse
import base64
from hashlib import sha256
import io
import json
from pathlib import Path
import re
import sys
from xml.etree import ElementTree
import zlib

from PIL import Image, ImageOps

NS = "{https://aztechnova.pages.dev/ns/consent/1.0/}"
RIGHTS = "{http://ns.adobe.com/xap/1.0/rights/}"
RDF = "{http://www.w3.org/1999/02/22-rdf-syntax-ns#}"
POLICY = {
    "protocol": "AZ-AI-Consent", "version": "1.0",
    "editing_consent": "not_granted", "restriction_scope": "all_image_modifications",
    "ai_editing": "prohibited", "ai_training": "prohibited",
    "image_transformation": "prohibited", "derivative_generation": "prohibited",
    "viewing": "permitted", "non_modifying_analysis": "permitted",
    "explicit_authorization_required": True,
}


def _legacy_declaration(mask):
    labels = ("AI image editing", "face swapping", "deepfake generation",
              "AI model training", "unauthorized manipulation")
    terms = [label for n, label in enumerate(labels) if mask & (1 << n)]
    selection = terms[0] if len(terms) == 1 else ", ".join(terms[:-1]) + " and " + terms[-1]
    return ("This image contains a digital consent restriction. The issuer prohibits "
            + selection + " without explicit permission.")


def marker_from_rgba(rgba: bytes) -> dict | None:
    """Return an unsigned marker from a straight, row-major RGBA8 raster."""
    count = len(rgba) // 4
    if count < 408 or len(rgba) % 4:
        return None
    samples = []
    for slot in range(408):
        first, last = slot * count // 408, (slot + 1) * count // 408
        for i in range(first, last):
            if rgba[i * 4 + 3] == 255:
                samples.append(rgba[i * 4 + 2] & 1)
                break
        else:
            return None
    packet = bytearray(17)
    for bit in range(136):
        if samples[bit] + samples[bit + 136] + samples[bit + 272] >= 2:
            packet[bit // 8] |= 1 << (bit % 8)
    mask, marker_version = packet[4], packet[3]
    if (packet[:3] != b"AZC" or
        not ((marker_version == 1 and 1 <= mask <= 31) or
             (marker_version == 2 and mask == 63)) or
        zlib.crc32(packet[:13]) != int.from_bytes(packet[13:], "big")):
        return None
    result = {"format_version": marker_version, "restriction_id": packet[5:13].hex(),
              "mask": mask, "authenticated": False}
    if marker_version == 2:
        result["consent"] = dict(POLICY)
    return result


def _exact_asset(encoded: bytes, packet: bytes, format_name: str) -> bytes:
    if format_name == "PNG":
        prefix = b"iTXtXML:com.adobe.xmp\0\0\0\0\0"
        chunk = prefix + packet
        target = (len(chunk) - 4).to_bytes(4, "big") + chunk + zlib.crc32(chunk).to_bytes(4, "big")
    elif format_name == "JPEG":
        segment = b"http://ns.adobe.com/xap/1.0/\0" + packet
        target = b"\xff\xe1" + (len(segment) + 2).to_bytes(2, "big") + segment
    elif format_name == "WEBP":
        target = b"XMP " + len(packet).to_bytes(4, "little") + packet + bytes(len(packet) % 2)
    else:
        raise ValueError("Unsupported asset binding")
    if encoded.count(target) != 1:
        raise ValueError("Missing or duplicate exact AZ packet")
    cleaned = encoded.replace(target, b"", 1)
    if format_name == "WEBP":
        if cleaned[12:16] != b"VP8X":
            raise ValueError("Extended WebP header required")
        cleaned = (cleaned[:4] + (len(cleaned) - 8).to_bytes(4, "little") +
                   cleaned[8:20] + bytes([cleaned[20] & 251]) + cleaned[21:])
    return cleaned


def _metadata(encoded, packet, format_name, marker):
    if b"<!DOCTYPE" in packet.upper() or len(packet) > 8192:
        raise ValueError("Unsupported XMP packet")
    root = ElementTree.fromstring(packet)
    def field(label):
        return root.findtext(".//" + NS + label)
    if field("ConsentRecord") is None:
        return None
    result = {
        "schema": "AZ-Consent-Record", "signature": "not_checked", "image_integrity": "not_checked",
        "declaration": field("Declaration"), "consent": None,
    }
    try:
        payload = base64.b64decode(field("ConsentRecord"), validate=True)
        version, rid, flags, created, issuer, app, binding, key64, has_marker = payload.decode().split("\n")
        mask = int(flags)
        if not re.fullmatch("[0-9a-f]{16}", rid) or not (
                (version == "1" and 1 <= mask <= 31) or (version == "2" and mask == 63)):
            raise ValueError("Unsupported signed record")
        if has_marker not in ("0", "1"):
            raise ValueError("Unsupported marker requirement")
        mirror = {"Protocol": version, "Identifier": rid, "Restrictions": flags, "Created": created,
                  "Issuer": issuer, "Application": app, "ImageDigest": binding,
                  "Algorithm": "ECDSA-P256-SHA256"}
        if any(field(name) != value for name, value in mirror.items()):
            raise ValueError("Unsigned mirror disagrees with signed record")
        if version == "2":
            policy = json.loads(field("AIConsent"))
            expected_declaration = Path(__file__).with_name("declaration.txt").read_text(encoding="utf-8").rstrip("\n")
            rights = root.findtext(".//" + RIGHTS + "UsageTerms/" + RDF + "Alt/" + RDF + "li")
            if policy != POLICY or rights != expected_declaration or result["declaration"] != rights:
                raise ValueError("Consent declaration or policy mirror is altered")
            result["consent"] = dict(POLICY)
        elif result["declaration"] != _legacy_declaration(mask):
            raise ValueError("Legacy consent declaration is altered")
        result.update(record_version=int(version), restriction_id=rid, mask=mask,
                      issuer_key_id=issuer, creation_timestamp=created, application_version=app,
                      marker_matches=(marker is not None and marker["restriction_id"] == rid and marker["mask"] == mask)
                      if has_marker == "1" else None)
        key_der = base64.b64decode(key64, validate=True)
        if sha256(key_der).hexdigest() != issuer:
            raise ValueError("Key fingerprint mismatch")
        result["image_integrity"] = ("matches" if
            sha256(_exact_asset(encoded, packet, format_name)).hexdigest() == binding else "modified")
        try:
            from cryptography.exceptions import InvalidSignature
            from cryptography.hazmat.primitives import hashes, serialization
            from cryptography.hazmat.primitives.asymmetric import ec
        except ImportError:
            return result
        key = serialization.load_der_public_key(key_der)
        if not isinstance(key, ec.EllipticCurvePublicKey) or not isinstance(key.curve, ec.SECP256R1):
            raise ValueError("Unsupported signature key")
        try:
            key.verify(base64.b64decode(field("Signature"), validate=True), payload, ec.ECDSA(hashes.SHA256()))
        except InvalidSignature:
            result["signature"] = "invalid"
            return result
        result["signature"] = "valid_local_key"
        return result
    except (ValueError, TypeError, KeyError, UnicodeError) as error:
        result.update(signature="invalid", validation_error=str(error))
        return result


def inspect(path: str | Path) -> dict:
    """Inspect a local file. Missing metadata never confers permission."""
    file = Path(path)
    with file.open("rb") as source:
        encoded = source.read(64 * 1024 * 1024 + 1)
    if len(encoded) > 64 * 1024 * 1024:
        raise ValueError("File exceeds 64 MiB")
    with Image.open(io.BytesIO(encoded)) as image:
        if image.format not in ("PNG", "JPEG", "WEBP") or image.width * image.height > 16_000_000:
            raise ValueError("Unsupported image format or size")
        format_name = image.format
        image.load()
        raw_packet = image.info.get("xmp") or image.info.get("XML:com.adobe.xmp")
        packet = raw_packet.encode() if isinstance(raw_packet, str) else raw_packet
        marker = marker_from_rgba(ImageOps.exif_transpose(image).convert("RGBA").tobytes())
        try:
            metadata = _metadata(encoded, packet, format_name, marker) if packet else None
        except (ValueError, ElementTree.ParseError) as error:
            metadata = {"status": "unreadable", "validation_error": str(error)}
    return {"format": format_name, "metadata": metadata, "watermark": marker,
            "content_credentials": "unsupported", "external_ai_compliance": "not_tested"}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path)
    args = parser.parse_args()
    try:
        print(json.dumps(inspect(args.image), indent=2))
    except (ValueError, OSError) as error:
        print(json.dumps({"status": "verification_unsupported", "reason": str(error)}))
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
