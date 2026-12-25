"""Pack the published color model for the phone. Requires Python 3 and NumPy.

Weights: https://github.com/HuiZeng/Image-Adaptive-3DLUT (Apache-2.0), pretrained_models/sRGB.
Zeng et al., "Learning Image-adaptive 3D Lookup Tables for High Performance Photo Enhancement
in Real-time". Run: python3 -I tools/pack_color_model.py classifier.pth LUTs.pth

Only strings and raw floats are read. No pickle code from the download ever runs.
Output: one float scale and 16-bit values per array, in the order AiColor.kt reads them.
"""

import io
import pickletools
import re
import struct
import sys
from pathlib import Path

import numpy as np

OUTPUT = Path(__file__).parent.parent / "app/src/main/assets/color_model.bin"


def words(stream):
    return [value for op, value, _ in pickletools.genops(stream) if "UNICODE" in op.name]


def arrays(path):
    stream = io.BytesIO(Path(path).read_bytes())
    for _ in range(3):  # Format number, version and platform.
        words(stream)
    names = words(stream)
    data = {}
    for key in words(stream):
        size = struct.unpack("<q", stream.read(8))[0]
        data[key] = np.frombuffer(stream.read(size * 4), "<f4")
    found = {}
    group = name = ""
    for word in names:
        if word in data:
            found[group + name] = data[word]
        elif re.fullmatch(r"\d", word):
            group = word + "."
        elif re.search(r"weight|bias|LUT", word):
            name = word
    return found


def main(classifier, luts):
    network, tables = arrays(classifier), arrays(luts)
    order = []
    # Each convolution, then its normalization when it has one.
    for conv, norm in ((1, 3), (4, 6), (7, 9), (10, 12), (13, None), (16, None)):
        for layer in (conv, norm):
            if layer is not None:
                order += [network[f"model.{layer}.weight"], network[f"model.{layer}.bias"]]
    order += [tables[f"{i}.LUT"] for i in range(3)]
    with OUTPUT.open("wb") as out:
        for values in order:
            scale = float(np.abs(values).max()) / 32767
            out.write(struct.pack("<if", values.size, scale))
            out.write(np.rint(values / scale).astype("<i2").tobytes())
    print(f"{OUTPUT}: {len(order)} arrays, {OUTPUT.stat().st_size} bytes")


if __name__ == "__main__":
    main(*sys.argv[1:])
