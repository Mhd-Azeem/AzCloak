"""Convert the pinned ONNX Model Zoo SqueezeNet checkpoint into C++ build input."""
import argparse
import hashlib
from pathlib import Path
import urllib.request

import onnx

URL = "https://huggingface.co/onnxmodelzoo/squeezenet1.1-7/resolve/main/squeezenet1.1-7.onnx"
SHA256 = "1eeff551a67ae8d565ca33b572fc4b66e3ef357b0eb2863bb9ff47a918cc4088"


ALT_URL = "https://huggingface.co/onnxmodelzoo/squeezenet1.0-12/resolve/0e6cddd4291d78516c22543bc5a347d5916154a0/squeezenet1.0-12.onnx"
ALT_SHA256 = "dec81a8684617770b3cf13fadc1d92565d1d453d23935fc6388b792d99c992bd"


def prepare(destination: Path, checkpoint: Path | None, alternate: bool = False) -> None:
    url, digest = (ALT_URL, ALT_SHA256) if alternate else (URL, SHA256)
    if checkpoint is None:
        with urllib.request.urlopen(url, timeout=90) as response:
            data = response.read(5_100_000)
    else:
        data = checkpoint.read_bytes()
    if hashlib.sha256(data).hexdigest() != digest:
        raise ValueError("SqueezeNet checkpoint SHA-256 mismatch")
    model = onnx.load_model_from_string(data)
    tensors = {t.name: onnx.numpy_helper.to_array(t) for t in model.graph.initializer}
    outputs = {model.graph.input[0].name: 0}
    weights = []
    layers = []
    for node in model.graph.node:
        op = node.op_type
        if op in ("Dropout",):
            outputs[node.output[0]] = outputs[node.input[0]]
            continue
        if op in ("AveragePool", "GlobalAveragePool", "Reshape", "Softmax"):
            continue
        attrs = {a.name: onnx.helper.get_attribute_value(a) for a in node.attribute}
        args = [outputs[node.input[0]], 0, 0, 0, 1, 0, 0]
        if op == "Conv":
            weight, bias = (tensors[name] for name in node.input[1:])
            n, _, kernel, _ = weight.shape
            args[2:] = [n, kernel, attrs["strides"][0], attrs["pads"][0], len(weights)]
            weights.extend(weight.flat)
            weights.extend(bias.flat)
        elif op == "MaxPool":
            args[3:5] = [attrs["kernel_shape"][0], attrs["strides"][0]]
        elif op == "Concat":
            assert attrs["axis"] == 1
            args[1] = outputs[node.input[1]]
        elif op != "Relu":
            raise ValueError(f"Unsupported layer {op}")
        layers.append(f"    {{Op::{op}, {', '.join(map(str, args))}}},\n")
        outputs[node.output[0]] = len(layers)
    assert len(layers) == 63 and len(weights) == 1_235_496, (len(layers), len(weights))
    destination.parent.mkdir(parents=True, exist_ok=True)
    with destination.open("w", encoding="utf-8") as output:
        output.write("constexpr Layer layers[] = {\n" + "".join(layers) + "};\n")
        output.write("constexpr float weights[] = {\n")
        for row in range(0, len(weights), 16):
            output.write(",".join(float(w).hex() + "f" for w in weights[row:row + 16]) + ",\n")
        output.write("};\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("destination", type=Path)
    parser.add_argument("--checkpoint", type=Path)
    parser.add_argument("--alternate-checkpoint", type=Path)
    options = parser.parse_args()
    prepare(options.destination, options.checkpoint)
    prepare(options.destination.with_name("squeeze_alternate.inc"), options.alternate_checkpoint, True)
