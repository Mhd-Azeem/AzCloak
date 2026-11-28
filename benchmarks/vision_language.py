"""Held-out CLIP zero-shot prompt comparison on generated images only."""
import argparse
import csv
import hashlib
import io
import subprocess
import sys
import tempfile
import time
from pathlib import Path

import numpy as np
import onnxruntime as ort
from PIL import Image, ImageDraw, ImageEnhance, ImageOps
from tokenizers import Tokenizer

from independent import fixture

MODEL_SHA = "0898a3facfdb27f0a041e57649b4989cfd094e4a0040d6ae75ed69917dfc7328"
TOKENIZER_SHA = "f7f3b7af117d467b58374797691a6438d3e6b9e9cef800dfd5dced7f697a90cd"
PROMPTS = ("a drawing of a camera", "a drawing of a sailboat on water",
           "a drawing of a mountain landscape", "a drawing of a city street",
           "a portrait of a person", "a photograph of a cat")


def scene():
    image = Image.new("RGB", (512, 512), (155, 205, 232))
    draw = ImageDraw.Draw(image)
    draw.rectangle((0, 276, 511, 511), fill=(20, 85, 135))
    for y in range(305, 512, 19):
        draw.line((0, y, 511, y - 7), fill=(75, 142, 174), width=3)
    draw.polygon(((139, 322), (409, 322), (354, 369), (176, 369)), fill=(110, 44, 37))
    draw.polygon(((264, 91), (264, 312), (144, 312)), fill=(246, 233, 192))
    draw.polygon(((278, 124), (394, 309), (278, 309)), fill=(245, 243, 223))
    return image


def checked(path, expected):
    with path.open("rb") as f:
        if hashlib.file_digest(f, "sha256").hexdigest() != expected:
            raise ValueError(f"Unexpected checksum: {path.name}")
    return path


def codec(image, kind):
    data = io.BytesIO()
    image.convert("RGB").save(data, kind, **({"quality": 80} if kind == "JPEG" else {}))
    data.seek(0)
    with Image.open(data) as decoded:
        return decoded.convert("RGB")


def main(args):
    ort.disable_telemetry_events()
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    model = ort.InferenceSession(str(checked(args.model, MODEL_SHA)), options,
                                 providers=["CPUExecutionProvider"])
    tokenizer = Tokenizer.from_file(str(checked(args.tokenizer, TOKENIZER_SHA)))
    tokenizer.enable_padding(pad_id=49407, pad_token="<|endoftext|>")
    encoded = tokenizer.encode_batch(list(PROMPTS))
    tokens = np.array([entry.ids for entry in encoded], np.int64)
    mask = np.array([entry.attention_mask for entry in encoded], np.int64)
    mean = np.array([.48145466, .4578275, .40821073], dtype=np.float32)
    std = np.array([.26862954, .26130258, .27577711], dtype=np.float32)

    def evaluate(image):
        crop = ImageOps.fit(image.convert("RGB"), (224, 224), Image.Resampling.BICUBIC)
        pixels = ((np.asarray(crop, np.float32) / 255 - mean) / std).transpose(2, 0, 1)[None]
        logits, features = model.run(["logits_per_image", "image_embeds"], {
            "input_ids": tokens, "attention_mask": mask, "pixel_values": pixels,
        })
        return logits[0], features[0]

    transform = {
        "identity": lambda img: img,
        "png": lambda img: codec(img, "PNG"),
        "jpeg80": lambda img: codec(img, "JPEG"),
        "half_size": lambda img: img.resize((256, 256), Image.Resampling.LANCZOS),
        "screenshot_simulation": lambda img: img.resize((384, 384), Image.Resampling.BILINEAR),
        "social_simulation": lambda img: codec(img.resize((256, 256), Image.Resampling.LANCZOS), "JPEG"),
        "brightness": lambda img: ImageEnhance.Brightness(img).enhance(1.03),
        "contrast": lambda img: ImageEnhance.Contrast(img).enhance(1.03),
        "sharpen": lambda img: ImageEnhance.Sharpness(img).enhance(1.25),
    }
    writer = csv.writer(sys.stdout, lineterminator="\n")
    writer.writerow(("fixture", "transform", "candidate", "original_top_prompt",
                     "processed_top_prompt", "correct_prompt_logit_change", "image_embedding_cosine"))
    with tempfile.TemporaryDirectory() as temp:
        source, dest = Path(temp, "in.rgba"), Path(temp, "out.rgba")
        for expected, image in enumerate((fixture(), scene())):
            source.write_bytes(image.convert("RGBA").tobytes())
            results = {"original": image}
            for name, exe, mode in [
                ("v0.2_maximum", args.previous, 3), ("light", args.current, 0),
                ("balanced", args.current, 1), ("strong", args.current, 2), ("maximum", args.current, 3),
            ]:
                start = time.perf_counter()
                subprocess.run([str(exe.resolve()), "cloak", "512", "512", source, dest, str(mode)],
                               check=True)
                results[name] = Image.frombytes("RGBA", (512, 512), dest.read_bytes()).convert("RGB")
                print(f"{PROMPTS[expected]} {name} {time.perf_counter() - start:.3f}s", file=sys.stderr)
            original = np.asarray(image.convert("RGB"), dtype=np.int16)
            differences = (np.asarray(results["maximum"], dtype=np.int16) - original).reshape(-1)
            np.random.default_rng(42).shuffle(differences)
            results["shuffled_deltas"] = Image.fromarray(
                (original + differences.reshape(original.shape)).clip(0, 255).astype(np.uint8))
            for name, apply in transform.items():
                scores, embedding = evaluate(apply(image))
                for candidate, processed in results.items():
                    new_scores, new_embedding = evaluate(apply(processed))
                    cosine = (embedding @ new_embedding /
                              (np.linalg.norm(embedding) * np.linalg.norm(new_embedding)))
                    writer.writerow((PROMPTS[expected], name, candidate, PROMPTS[scores.argmax()],
                                     PROMPTS[new_scores.argmax()],
                                     f"{new_scores[expected]-scores[expected]:.6f}", f"{cosine:.8f}"))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("model", "tokenizer", "previous", "current"):
        parser.add_argument("--" + name, required=True, type=Path)
    main(parser.parse_args())
