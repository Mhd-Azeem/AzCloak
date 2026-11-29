"""Exercise the actual PNG/JPEG/WebP files and publish marker durability data."""
import argparse
import csv
import io
import random
import subprocess
import sys
import tempfile
from pathlib import Path

from PIL import Image, ImageEnhance


def fixture():
    im = Image.new("RGBA", (256, 256))
    im.putdata([(x, y, (x+y)//2, 255) for y in range(256) for x in range(256)])
    return im


def main(probe):
    rng = random.Random(724)
    original = fixture()
    with tempfile.TemporaryDirectory() as directory:
        folder = Path(directory)

        def transform(op, data, options=None, accept=True):
            source, target, extra = (folder / n for n in ("in", "out", "extra"))
            source.write_bytes(data)
            cmd = [probe, str(op), source, target]
            if options is not None:
                extra.write_bytes(options)
                cmd.append(extra)
            result = subprocess.run(cmd, capture_output=True)
            assert (result.returncode == 0) == accept, result.stderr.decode()
            return target.read_bytes() if accept else b""

        def encode(im, format, **kwargs):
            file = io.BytesIO()
            (im.convert("RGB") if format == "JPEG" else im).save(file, format=format, **kwargs)
            return file.getvalue()

        def decode(data):
            return Image.open(io.BytesIO(data)).convert("RGBA")

        xml = (b'<x:xmpmeta><az:ConsentRecord xmlns:az="https://aztechnova.pages.dev/ns/consent/1.0/">'
               b'</az:ConsentRecord><az:ConsentRecord>record</az:ConsentRecord></x:xmpmeta>')
        for fmt in ("PNG", "JPEG", "WEBP"):
            raw = encode(original, fmt)
            tagged = transform(2, raw, xml)
            assert transform(1, tagged) == xml
            assert transform(0, tagged) == transform(0, raw)
            if fmt != "WEBP":
                assert transform(0, tagged) == raw
            assert decode(tagged).tobytes() == decode(raw).tobytes()
            assert transform(2, tagged, xml) == tagged
            transform(2, raw[:20], xml, accept=False)

        raw = original.tobytes()
        for flags in (1, 2, 4, 8, 16, 31, 63):
            marker = bytes([flags]) + b"AZC-v0.4"
            marked = transform(3, raw, marker)
            assert transform(4, marked) == marker
            assert len(marked) == len(raw)
            assert max(abs(a-b) for a,b in zip(raw, marked)) == 1
            assert marked[3::4] == raw[3::4]
        corrected = bytearray(marked)
        corrected[2] ^= 1
        assert transform(4, corrected) == marker
        assert not transform(4, raw)
        for _ in range(48):
            random_pixels = bytearray(rng.randbytes(4096))
            random_pixels[3::4] = b"\xff" * 1024
            assert not transform(4, random_pixels)

        im = Image.frombytes("RGBA", original.size, marked)
        sealed = transform(2, encode(im, "PNG"), xml)
        metadata_removed = transform(0, sealed)
        assert transform(4, decode(metadata_removed).tobytes()) == marker
        variants = {
            "original_export": sealed, "metadata_removed": metadata_removed,
            "png_reencode": encode(im, "PNG"), "jpeg_80": encode(im, "JPEG", quality=80),
            "webp_lossless": encode(im, "WEBP", lossless=True),
            "webp_lossy": encode(im, "WEBP", quality=80),
            "resize_half": encode(im.resize((128, 128)), "PNG"),
            "screenshot_simulation": encode(im.resize((192, 192)).convert("RGB"), "PNG"),
            "minor_crop": encode(im.crop((2, 2, 254, 254)), "PNG"),
            "brightness_3_percent": encode(ImageEnhance.Brightness(im).enhance(1.03), "PNG"),
            "contrast_3_percent": encode(ImageEnhance.Contrast(im).enhance(1.03), "PNG"),
            "social_simulation": encode(im.resize((128, 128)), "JPEG", quality=75),
        }
        writer = csv.writer(sys.stdout, lineterminator="\n")
        writer.writerow(("transformation", "xmp_recovered", "watermark_recovered"))
        for name, data in variants.items():
            writer.writerow((name, transform(1, data) == xml, transform(4, decode(data).tobytes()) == marker))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("probe", type=Path)
    main(parser.parse_args().probe.resolve())
