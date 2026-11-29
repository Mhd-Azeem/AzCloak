"""Exercise an explicit consent gate around the actual local neural cloak engine."""
import argparse
from pathlib import Path
import subprocess
import sys
from tempfile import TemporaryDirectory

from PIL import Image

root = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(root / "tools" / "consent"))
from consumer_example import apply_if_authorized


def run(engine):
    image_path = root / "samples" / "az-universal.png"
    calls = 0
    with TemporaryDirectory() as directory:
        source, output = Path(directory, "in.rgba"), Path(directory, "out.rgba")

        def editor(path):
            nonlocal calls
            calls += 1
            with Image.open(path) as image:
                source.write_bytes(image.convert("RGBA").tobytes())
                width, height = image.size
            subprocess.run([engine, "cloak", str(width), str(height), source, output, "3"], check=True)
            return output.stat().st_size

        denied = apply_if_authorized(image_path, editor)
        assert denied == {"status": "authorization_required", "detector_layer": "metadata"}
        assert calls == 0 and not output.exists()
        allowed = apply_if_authorized(image_path, editor, explicitly_authorized=True)
        assert allowed == {"status": "callback_executed", "result": 192 * 128 * 4}
        assert calls == 1
        print("Explicit detector gate prevented a local neural cloak call; authorized control ran the engine.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("engine", type=Path)
    run(parser.parse_args().engine.resolve())
