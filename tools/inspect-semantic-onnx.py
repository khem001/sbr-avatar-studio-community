#!/usr/bin/env python3
"""Offline audit of an authorized local AnimeSeg ONNX file. No downloads.
Optional host dependencies: onnx, numpy, onnxruntime==1.20.0, Pillow.
Never publishes model bytes, user images or results.
"""
import argparse
import collections
import gc
import hashlib
import json
import time
from pathlib import Path

SIZE = 468065838
SHA = "069458f6b84ef7a55a11105d39309594059b4013c93efd44ead9719e451b6c5e"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("model", type=Path)
    parser.add_argument("--image", type=Path, help="Authorized local image for optional CPU inference")
    args = parser.parse_args()
    if not args.model.is_file() or args.model.stat().st_size != SIZE:
        parser.error("Exact supported model size required")
    with args.model.open("rb") as f:
        if hashlib.file_digest(f, "sha256").hexdigest() != SHA:
            parser.error("Exact supported model SHA-256 required")
    import onnx
    graph = onnx.load(str(args.model), load_external_data=False)
    opsets = {op.domain or "ai.onnx": op.version for op in graph.opset_import}
    operators = collections.Counter()
    external = []
    def visit(g):
        for tensor in g.initializer:
            if tensor.data_location == onnx.TensorProto.EXTERNAL or tensor.external_data:
                external.append(tensor.name)
        for node in g.node:
            operators[(node.domain or "ai.onnx", node.op_type)] += 1
            for attr in node.attribute:
                if attr.type == onnx.AttributeProto.GRAPH:
                    visit(attr.g)
                elif attr.type == onnx.AttributeProto.GRAPHS:
                    for subgraph in attr.graphs:
                        visit(subgraph)
    visit(graph.graph)
    report = {"sha256": SHA, "bytes": SIZE, "ir_version": graph.ir_version,
              "opsets": opsets, "operators": {"%s:%s" % key: count for key, count in sorted(operators.items())},
              "external_initializers": len(external)}
    print(json.dumps(report, indent=2), flush=True)
    if graph.ir_version > 10 or opsets.get("ai.onnx", 0) > 21 or external:
        raise SystemExit("Outside ORT 1.20 baseline or not a self-contained model; do not bypass the pin")
    del graph
    gc.collect()
    if args.image is None:
        return
    import numpy as np
    import onnxruntime as ort
    from PIL import Image
    if ort.__version__ != "1.20.0":
        raise SystemExit("Use host ORT 1.20.0 to match Android API version")
    opts = ort.SessionOptions()
    opts.intra_op_num_threads = 2
    opts.inter_op_num_threads = 1
    opts.enable_cpu_mem_arena = False
    opts.enable_mem_pattern = False
    opts.add_session_config_entry("session.disable_prepacking", "1")
    opts.add_session_config_entry("session.intra_op.allow_spinning", "0")
    opts.add_session_config_entry("session.inter_op.allow_spinning", "0")
    start = time.monotonic()
    session = ort.InferenceSession(str(args.model), sess_options=opts, providers=["CPUExecutionProvider"])
    load_ms = round((time.monotonic() - start) * 1000)
    ins, outs = session.get_inputs(), session.get_outputs()
    if len(ins) != 1 or len(outs) != 1 or (ins[0].name, ins[0].type, ins[0].shape) != ("normalized_rgb", "tensor(float)", [1, 3, 768, 768]) or (outs[0].name, outs[0].type, outs[0].shape) != ("labels", "tensor(int32)", [1, 768, 768]):
        raise SystemExit("Unexpected tensor contract")
    with Image.open(args.image) as image:
        rgba = image.convert("RGBA").resize((768, 768), Image.Resampling.BILINEAR)
        white = Image.new("RGBA", rgba.size, "white")
        white.alpha_composite(rgba)
        rgb = np.asarray(white.convert("RGB"), dtype=np.float32) / 255.0
    normalized = ((rgb - np.array([.485, .456, .406], dtype=np.float32)) / np.array([.229, .224, .225], dtype=np.float32)).transpose(2, 0, 1)[None]
    start = time.monotonic()
    labels, = session.run(["labels"], {"normalized_rgb": np.ascontiguousarray(normalized)})
    inference_ms = round((time.monotonic() - start) * 1000)
    if labels.shape != (1, 768, 768) or labels.dtype != np.int32 or labels.min() < 0 or labels.max() > 11:
        raise SystemExit("Invalid semantic output")
    print(json.dumps({"host_only": True, "runtime": ort.__version__, "load_ms": load_ms,
                      "inference_ms": inference_ms, "class_pixels": np.bincount(labels.ravel(), minlength=12).tolist()}, indent=2))


if __name__ == "__main__":
    main()
