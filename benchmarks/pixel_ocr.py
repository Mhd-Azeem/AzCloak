"""Run independent offline OCR on exported Pixel Consent PNGs and transformations."""
import argparse
import csv
import io
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw

MODES = ("minimal", "balanced", "maximum")


def fixture(width, height, texture=False):
    image = Image.new("RGBA", (width, height), "#879bab")
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 0, width, height * 2 // 3), fill="#7798b0")
    draw.ellipse((width * 3 // 5, height // 10, width * 4 // 5, height // 4), fill="#f5d6a7")
    draw.polygon([(0, height // 2), (width // 4, height // 4), (width // 2, height // 2),
                  (width * 3 // 4, height // 3), (width, height // 2), (width, height * 2 // 3),
                  (0, height * 2 // 3)], fill="#415e66")
    if texture:
        for y in range(height * 2 // 3, height, 2):
            for x in range(0, width, 2):
                shade = 131 + (x * 17 + y * 13) % 36
                draw.rectangle((x, y, x + 1, y + 1), fill=(shade, shade + 12, shade + 18))
    return image


def distance(left, right):
    row = list(range(len(right) + 1))
    for index, a in enumerate(left, 1):
        previous, row = row, [index]
        for j, b in enumerate(right, 1):
            row.append(min(row[-1] + 1, previous[j] + 1, previous[j - 1] + (a != b)))
    return row[-1]


def measures(expected, actual):
    chars = lambda value: " ".join(value.upper().split())
    words = lambda value: re.findall(r"[A-Z]+", value.upper())
    c1, c2, w1, w2 = chars(expected), chars(actual), words(expected), words(actual)
    return (round(max(0, 1 - distance(c1, c2)/len(c1)), 4),
            round(max(0, 1 - distance(w1, w2)/len(w1)), 4),
            "complete" if c1 == c2 else "failed" if not w2 else "partial_or_incorrect")


def main(probe, quality, sample_dir):
    with tempfile.TemporaryDirectory() as directory:
        root = Path(directory)
        source, target, arguments = (root / name for name in ("source", "target", "arguments"))

        def native(op, data=b"", options=None):
            source.write_bytes(data)
            cmd = [probe, str(op), source, target]
            if options is not None:
                arguments.write_bytes(options)
                cmd.append(arguments)
            subprocess.run(cmd, check=True)
            return target.read_bytes()

        def crop(image, amplified):
            data = native(10 if amplified else 8, image.convert("RGBA").tobytes(),
                          struct.pack("<IIB", *image.size, 0))
            return Image.frombytes("RGBA", struct.unpack("<II", data[:8]), data[8:])

        def codec(image, fmt, **options):
            buffer = io.BytesIO()
            (image.convert("RGB") if fmt == "JPEG" else image).save(buffer, fmt, **options)
            return Image.open(io.BytesIO(buffer.getvalue())).convert("RGBA")

        def recognize(image, full=False):
            buffer = io.BytesIO()
            image.convert("RGB").save(buffer, "PNG")
            env = dict(os.environ, OMP_THREAD_LIMIT="1")
            return subprocess.check_output(["tesseract", "stdin", "stdout", "-l", "eng",
                                            "--psm", "11" if full else "6"],
                                           input=buffer.getvalue(), env=env, stderr=subprocess.DEVNULL).decode()

        expectation = native(9).decode()
        writer = csv.writer(sys.stdout, lineterminator="\n")
        writer.writerow(("fixture", "resolution", "visibility", "transform", "inspection",
                         "character_accuracy", "word_accuracy", "result", "ssim", "psnr_db", "ocr_text"))
        for texture, width, height in [(False, 640, 480), (False, 1080, 1440),
                                       (False, 1920, 1080), (True, 640, 480)]:
            original = fixture(width, height, texture)
            for level, mode in enumerate(MODES):
                data = native(7, original.tobytes(), struct.pack("<IIB", width, height, level))
                assert data[3::4] == original.tobytes()[3::4]
                assert max(abs(x-y) for x,y in zip(data, original.tobytes())) <= (2,4,8)[level]
                marked = Image.frombytes("RGBA", original.size, data)
                png = codec(marked, "PNG")
                assert png.size == original.size and png.tobytes() == data
                source.write_bytes(original.tobytes())
                target.write_bytes(data)
                ssim, psnr, _ = subprocess.check_output(
                    [quality, "compare", str(width), str(height), source, target], text=True).strip().split(",")
                variants = {"png_export": png}
                if (width, height, level) == (1080, 1440, 2):
                    variants.update(png_reencoded=codec(png, "PNG"),
                        jpeg80=codec(png, "JPEG", quality=80),
                        webp_lossless=codec(png, "WEBP", lossless=True),
                        webp_lossy=codec(png, "WEBP", quality=80),
                        resized=png.resize((720, 960), Image.Resampling.LANCZOS),
                        screenshot_simulation=png.resize((800, 1067), Image.Resampling.BILINEAR),
                        social_simulation=codec(png.resize((720, 960)), "JPEG", quality=75))
                    if sample_dir:
                        sample_dir.mkdir(parents=True, exist_ok=True)
                        original.save(sample_dir / "synthetic-original.png")
                        png.save(sample_dir / "pixel-consent.png")
                        raw = crop(png, False)
                        raw.resize((raw.width*2, raw.height*2), Image.Resampling.NEAREST).save(
                            sample_dir / "magnified-raw.png")
                        amplified = crop(png, True)
                        amplified.resize((amplified.width*2, amplified.height*2), Image.Resampling.NEAREST).save(
                            sample_dir / "magnified-contrast.png")
                for name, image in variants.items():
                    raw_crop = crop(image, False)
                    contrast = crop(image, True)
                    inspections = {"full_original_pixels": image, "crop_original_pixels": raw_crop,
                                   "crop_contrast_original_pixels": contrast,
                                   "crop_contrast_nearest_2x": contrast.resize(
                                       (contrast.width*2, contrast.height*2), Image.Resampling.NEAREST)}
                    for kind, shown in inspections.items():
                        actual = recognize(shown, kind == "full_original_pixels")
                        writer.writerow(("textured" if texture else "flat_patch", f"{width}x{height}", mode,
                                         name, kind, *measures(expectation, actual), ssim if name == "png_export" else "",
                                         psnr if name == "png_export" else "", " ".join(actual.split())))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("probe", type=Path)
    parser.add_argument("quality", type=Path)
    parser.add_argument("--samples", type=Path)
    args = parser.parse_args()
    main(args.probe.resolve(), args.quality.resolve(), args.samples)
