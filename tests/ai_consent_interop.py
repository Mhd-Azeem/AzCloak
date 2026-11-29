"""Generate synthetic signed examples and test the independent detector."""
from argparse import ArgumentParser
import base64
from hashlib import sha256
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec
from PIL import Image, ImageDraw

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools" / "consent"))
from az_consent import inspect, POLICY


def run(probe, folder, samples):
    key = ec.generate_private_key(ec.SECP256R1())  # Synthetic fixture key, never saved.
    public = key.public_key().public_bytes(serialization.Encoding.DER,
                                           serialization.PublicFormat.SubjectPublicKeyInfo)
    identifier = bytes.fromhex("123456789abcdef0")
    marker = b"\x3f" + identifier
    original = Image.new("RGB", (192, 128), "#789eb3")
    draw = ImageDraw.Draw(original)
    draw.ellipse((134, 16, 169, 51), fill="#f2d491")
    draw.polygon(((0, 95), (55, 33), (114, 101), (160, 62), (192, 96),
                  (192, 128), (0, 128)), fill="#283f45")

    def native(op, data=b"", options=None):
        source, dest, extra = (folder / v for v in ("input", "output", "options"))
        source.write_bytes(data)
        command = [probe, str(op), source, dest]
        if options is not None:
            extra.write_bytes(options)
            command.append(extra)
        subprocess.run(command, check=True)
        return dest.read_bytes()

    declaration = native(5).decode()
    extra_policy = native(6).decode()
    for format_name in ("PNG", "JPEG", "WEBP"):
        watermarked = format_name == "PNG"
        expected = original
        if watermarked:
            raw = native(3, original.convert("RGBA").tobytes(), marker)
            expected = Image.frombytes("RGBA", original.size, raw)
        source = folder / "unsigned"
        expected.save(source, format_name, **({"lossless": True} if format_name == "WEBP" else {}))
        asset = source.read_bytes()
        fields = ["2", identifier.hex(), "63", "2026-11-29T00:00:00Z", sha256(public).hexdigest(),
                  "0.5.0", sha256(native(0, asset)).hexdigest(), base64.b64encode(public).decode(),
                  "1" if watermarked else "0"]
        payload = "\n".join(fields).encode()
        sig = key.sign(payload, ec.ECDSA(hashes.SHA256()))
        packet = (
            '<x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">'
            '<rdf:Description rdf:about="" xmlns:az="https://aztechnova.pages.dev/ns/consent/1.0/">'
            f"<az:Protocol>{fields[0]}</az:Protocol><az:Identifier>{fields[1]}</az:Identifier>"
            f"<az:Restrictions>{fields[2]}</az:Restrictions><az:Created>{fields[3]}</az:Created>"
            f"<az:Issuer>{fields[4]}</az:Issuer><az:Application>{fields[5]}</az:Application>"
            f"<az:Declaration>{declaration}</az:Declaration>{extra_policy}"
            f"<az:Algorithm>ECDSA-P256-SHA256</az:Algorithm><az:ImageDigest>{fields[6]}</az:ImageDigest>"
            f"<az:ConsentRecord>{base64.b64encode(payload).decode()}</az:ConsentRecord>"
            f"<az:Signature>{base64.b64encode(sig).decode()}</az:Signature>"
            "</rdf:Description></rdf:RDF></x:xmpmeta>"
        ).encode()
        output = folder / f"az-universal.{format_name.lower()}"
        output.write_bytes(native(2, asset, packet))
        report = inspect(output)
        assert report["metadata"]["consent"] == POLICY, report
        assert report["metadata"]["signature"] == "valid_local_key", report
        assert report["metadata"]["image_integrity"] == "matches", report
        with Image.open(source) as before, Image.open(output) as after:
            assert before.convert("RGBA").tobytes() == after.convert("RGBA").tobytes()
        if watermarked:
            assert report["watermark"]["consent"] == POLICY
            assert report["metadata"]["marker_matches"]
            stripped = folder / "no-metadata.png"
            stripped.write_bytes(native(0, output.read_bytes()))
            stripped_report = inspect(stripped)
            assert stripped_report["metadata"] is None and stripped_report["watermark"]["mask"] == 63
        if samples is not None:
            samples.mkdir(parents=True, exist_ok=True)
            (samples / output.name).write_bytes(output.read_bytes())
        altered = folder / "altered"
        altered.write_bytes(native(2, asset, packet.replace(b"NOT GRANTED", b"GRANTED")))
        assert inspect(altered)["metadata"]["signature"] == "invalid"
        transplant = folder / "transplant"
        Image.new("RGB", original.size, "red").save(transplant, format_name)
        transplant.write_bytes(native(2, transplant.read_bytes(), packet))
        assert inspect(transplant)["metadata"]["image_integrity"] == "modified"
        print(f"{format_name}: independent metadata, signature, pixel equality and image binding verified")


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("probe", type=Path)
    parser.add_argument("--samples", type=Path)
    args = parser.parse_args()
    with TemporaryDirectory() as directory:
        run(args.probe.resolve(), Path(directory), args.samples)
