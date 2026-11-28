"""Compare the frozen MobileNetV2 checkpoint on reference and processed images."""

import argparse
import hashlib
import random
import subprocess
import tempfile
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageDraw, ImageEnhance, ImageOps

MOBILE_SHA256 = "c1c513582d56afceff8516c73804e484c81c6a830712ab6d682253f4a3cd042f"


def fixture() -> Image.Image:
    image = Image.new("RGB", (512, 512))
    image.putdata([(40 + x * 170 // 512, 70 + y * 130 // 512, 100 + (x + y) * 25 // 512)
                   for y in range(512) for x in range(512)])
    draw = ImageDraw.Draw(image)
    draw.rectangle((80, 115, 430, 405), fill=(164, 155, 142), outline=(65, 61, 57), width=11)
    draw.ellipse((170, 160, 340, 361), fill=(110, 108, 104), outline=(39, 42, 45), width=14)
    draw.ellipse((208, 199, 302, 323), fill=(43, 82, 120), outline=(63, 133, 161), width=8)
    draw.rectangle((104, 143, 156, 169), fill=(206, 196, 158))
    return image


def main(args) -> None:
    if hashlib.sha256(args.model.read_bytes()).hexdigest() != MOBILE_SHA256:
        raise ValueError("Unexpected MobileNetV2 checkpoint SHA-256")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(str(args.model), options, providers=["CPUExecutionProvider"])
    input_name = session.get_inputs()[0].name
    mean = np.array([0.485, 0.456, 0.406], dtype=np.float32)
    sigma = np.array([0.229, 0.224, 0.225], dtype=np.float32)

    def logits(image):
        cropped = ImageOps.fit(image.convert("RGB"), (224, 224), Image.Resampling.BILINEAR)
        scaled = (np.asarray(cropped, dtype=np.float32) / 255 - mean) / sigma
        return session.run(None, {input_name: scaled.transpose(2, 0, 1)[None]})[0][0]

    original = (fixture() if args.image is None else
                ImageOps.exif_transpose(Image.open(args.image))).convert("RGBA")
    width, height = original.size
    with tempfile.TemporaryDirectory() as folder:
        input_path = Path(folder, "source.rgba")
        output_path = Path(folder, "output.rgba")
        input_path.write_bytes(original.tobytes())

        def run(probe, mode=None):
            command = [str(probe.resolve()), "cloak", str(width), str(height),
                       str(input_path), str(output_path)]
            if mode is not None:
                command.append(str(mode))
            subprocess.run(command, check=True)
            return Image.frombytes("RGBA", original.size, output_path.read_bytes())

        candidates = {"original": original}
        if args.legacy is not None:
            candidates["prototype_maximum"] = run(args.legacy)
        for mode, label in enumerate(("light", "balanced", "strong", "maximum")):
            candidates[label] = run(args.probe, mode)
        reference_pixels = np.asarray(original, dtype=np.int16)
        delta = (np.asarray(candidates["maximum"], dtype=np.int16) - reference_pixels)[:, :, :3].copy().reshape(-1)
        random.Random(42).shuffle(delta)
        noise = reference_pixels.copy()
        noise[:, :, :3] += delta.reshape(height, width, 3)
        candidates["shuffled_maximum_deltas"] = Image.fromarray(noise.clip(0, 255).astype(np.uint8))

        def codec(img, fmt, **kwargs):
            import io
            buf = io.BytesIO()
            (img.convert("RGB") if fmt == "JPEG" else img).save(buf, format=fmt, **kwargs)
            buf.seek(0)
            with Image.open(buf) as decoded:
                return decoded.convert("RGBA")

        transforms = {
            "identity": lambda img: img,
            "png": lambda img: codec(img, "PNG"),
            "jpeg80": lambda img: codec(img, "JPEG", quality=80),
            "half_size": lambda img: img.resize((width // 2, height // 2), Image.Resampling.LANCZOS),
            "half_size_jpeg80": lambda img: codec(
                img.resize((width // 2, height // 2), Image.Resampling.LANCZOS), "JPEG", quality=80),
            "screenshot_simulation": lambda img: img.resize(
                (width * 3 // 4, height * 3 // 4), Image.Resampling.BILINEAR).convert("RGB"),
            "brightness_3_percent": lambda img: ImageEnhance.Brightness(img).enhance(1.03),
            "sharpness_25_percent": lambda img: ImageEnhance.Sharpness(img).enhance(1.25),
        }
        print("transform,mode,original_class,processed_class,original_class_score_delta,score_rms,cosine")
        for name, transform in transforms.items():
            before = logits(transform(original))
            baseline_class = int(np.argmax(before))
            for mode, candidate in candidates.items():
                after = logits(transform(candidate))
                rms = float(np.sqrt(np.mean((after - before) ** 2)))
                cosine = float(before @ after / (np.linalg.norm(before) * np.linalg.norm(after)))
                print(f"{name},{mode},{baseline_class},{np.argmax(after)},"
                      f"{after[baseline_class]-before[baseline_class]:.6g},{rms:.6g},{cosine:.8g}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--model", required=True, type=Path)
    parser.add_argument("--probe", required=True, type=Path)
    parser.add_argument("--legacy", type=Path)
    parser.add_argument("--image", type=Path)
    main(parser.parse_args())
