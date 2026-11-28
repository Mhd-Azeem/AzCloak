"""Measure codec and resize effects on a synthetic image with Pillow and the C++ probe."""

import argparse
import io
import random
import subprocess
import tempfile
from pathlib import Path

from PIL import Image


def measure(probe: Path, directory: Path) -> None:
    size = 512
    original = Image.new("RGBA", (size, size))
    original.putdata([
        (40 + x * 170 // size, 70 + y * 130 // size, 100 + (x + y) * 25 // size, 255)
        for y in range(size) for x in range(size)
    ])

    def invoke(action: str, dimensions: tuple[int, int], a: Path, b: Path) -> str:
        return subprocess.check_output(
            [probe, action, *map(str, dimensions), a, b], text=True
        ).strip()

    original_path = directory / "original.rgba"
    candidate_path = directory / "candidate.rgba"
    original_path.write_bytes(original.tobytes())
    invoke("cloak", original.size, original_path, candidate_path)
    candidate = Image.frombytes("RGBA", original.size, candidate_path.read_bytes())
    source_pixels = original.tobytes()
    deltas = [b - a for i, (a, b) in enumerate(zip(source_pixels, candidate.tobytes())) if i % 4 < 3]
    random.Random(123).shuffle(deltas)
    noise_pixels = bytearray(source_pixels)
    for i, delta in enumerate(deltas):
        index = i // 3 * 4 + i % 3
        noise_pixels[index] = max(0, min(255, noise_pixels[index] + delta))
    noise = Image.frombytes("RGBA", original.size, bytes(noise_pixels))

    def round_trip(image: Image.Image, codec: str, **settings) -> Image.Image:
        stream = io.BytesIO()
        if codec == "JPEG":
            image = image.convert("RGB")
        image.save(stream, format=codec, **settings)
        stream.seek(0)
        with Image.open(stream) as decoded:
            return decoded.convert("RGBA")

    transforms = [
        ("identity", lambda image: image),
        ("png", lambda image: round_trip(image, "PNG")),
        ("webp_lossless", lambda image: round_trip(image, "WEBP", lossless=True)),
        ("jpeg_95", lambda image: round_trip(image, "JPEG", quality=95)),
        ("jpeg_80", lambda image: round_trip(image, "JPEG", quality=80)),
        ("resize_half", lambda image: image.resize((256, 256), Image.Resampling.LANCZOS)),
        ("resize_half_jpeg_80", lambda image: round_trip(
            image.resize((256, 256), Image.Resampling.LANCZOS), "JPEG", quality=80
        )),
    ]
    print("transform,candidate,ssim,psnr_db,squeezenet_score_rms")
    for name, transform in transforms:
        reference = transform(original)
        reference_path = directory / "reference.rgba"
        reference_path.write_bytes(reference.tobytes())
        for method, image in [("cloak", candidate), ("matched_noise", noise)]:
            decoded = transform(image)
            if name in ("png", "webp_lossless") and decoded.tobytes() != image.tobytes():
                raise AssertionError(f"{name} did not preserve opaque RGBA pixels")
            candidate_path.write_bytes(decoded.tobytes())
            result = invoke("compare", reference.size, reference_path, candidate_path)
            print(f"{name},{method},{result}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("probe", type=Path)
    args = parser.parse_args()
    with tempfile.TemporaryDirectory() as folder:
        measure(args.probe.resolve(), Path(folder))
