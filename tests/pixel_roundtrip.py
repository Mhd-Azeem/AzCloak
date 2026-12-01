"""Check pixel render, exact PNG export and compatibility with the legacy marker."""
import argparse
import struct
import subprocess
from pathlib import Path
from tempfile import TemporaryDirectory

from PIL import Image


def run(probe):
    with TemporaryDirectory() as directory:
        folder = Path(directory)
        source, dest, args = (folder / name for name in ("in", "out", "args"))

        def native(op, image=b"", options=None, ok=True):
            source.write_bytes(image)
            command = [probe, str(op), source, dest]
            if options is not None:
                args.write_bytes(options)
                command.append(args)
            result = subprocess.run(command, capture_output=True)
            assert (result.returncode == 0) == ok, result.stderr
            return dest.read_bytes() if ok else None

        width, height = 640, 480
        before = Image.new("RGBA", (width, height), (105, 120, 135, 255)).tobytes()
        for mode, bound in enumerate((2, 4, 8)):
            dimensions = struct.pack("<IIB", width, height, mode)
            stamped = native(7, before, dimensions)
            assert len(stamped) == len(before) and stamped[3::4] == before[3::4]
            assert max(abs(a-b) for a,b in zip(stamped,before)) == bound
            path = folder / "export.png"
            Image.frombytes("RGBA", (width, height), stamped).save(path)
            with Image.open(path) as actual:
                assert actual.size == (width, height) and actual.convert("RGBA").tobytes() == stamped
            crop = native(8, stamped, dimensions)
            w, h = struct.unpack("<II", crop[:8])
            assert len(crop) == 8 + w * h * 4
            assert crop != native(8, before, dimensions)
            marked = native(3, stamped, b"\x3fAZCPPv06")
            assert native(4, marked) == b"\x3fAZCPPv06"
        native(7, bytes(128 * 128 * 4), struct.pack("<IIB", 128, 128, 1), ok=False)
        native(7, bytes(width * height * 4), struct.pack("<IIB", width, height, 1), ok=False)
        marker = b"\x3fAZCPPv07"
        def maximum(data, width, height):
            return native(11, data, struct.pack("<IIB", width, height, 2) + marker + data)
        combined = maximum(before, width, height)
        assert combined[0] & 3 == 3 and combined[1] in range(3)
        assert combined[0] & 4, 'Optical layer missing on opaque fixture'
        assert len(combined[2:]) == len(before)
        assert native(4, combined[2:]) == marker
        tight = bytes([120, 120, 120, 255]) * 312 * 104
        tight_result = maximum(tight, 312, 104)
        assert tight_result[0] == 3 and tight_result[1] == 0
        tiny = bytes([105, 120, 135, 255]) * 24 * 24
        marked_only = maximum(tiny, 24, 24)
        assert marked_only[:2] == bytes([1, 255])
        assert native(4, marked_only[2:]) == marker
        transparent = bytes(width * height * 4)
        assert maximum(transparent, width, height) == bytes([0, 255]) + transparent
        no_marker = bytearray(before)
        for i in range(width * height // 408):
            no_marker[i * 4 + 3] = 0
        assert maximum(no_marker, width, height)[0] & 3 == 2
        print("Maximum Protection: combined, marker-only, pixel-only and no-raster-layer paths passed.")
        print("Pixel Consent: all visibility bounds, dimensions, alpha, PNG, crop and legacy watermark passed.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("probe", type=Path)
    run(parser.parse_args().probe.resolve())
