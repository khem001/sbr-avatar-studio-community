"""Owner-local, experimental ContentVec INT8; no network or model upload."""
import argparse
import json
import os
import tempfile
import time
from pathlib import Path
from prepare import digest, verify_file

SOURCE_KEY = "sbr.contentvec.source_sha256"
METHOD_KEY = "sbr.contentvec.quantization"
METHOD = "dynamic-matmul-qint8-v1"

def check_similarity(reference, candidate):
    import numpy as np
    if reference.shape != candidate.shape or reference.dtype != np.float32 or candidate.dtype != np.float32:
        raise ValueError("Feature shape/type mismatch")
    if reference.size == 0 or not np.isfinite(reference).all() or not np.isfinite(candidate).all():
        raise ValueError("Nonfinite/empty features")
    a, b = reference.astype(np.float64).ravel(), candidate.astype(np.float64).ravel()
    norm = np.linalg.norm(a)
    other = np.linalg.norm(b)
    if norm < 1e-8:
        cosine = 1.0 if other < 1e-8 else 0.0
    else:
        cosine = float(np.dot(a, b) / max(norm * other, 1e-30))
    error = float(np.linalg.norm(a-b) / max(norm, 1e-8))
    if cosine < .98 or error > .20:
        raise ValueError(f"Feature drift: cosine={cosine:.4f}, relative error={error:.4f}")
    return cosine, error

def convert(source, dest):
    import numpy as np
    import onnx
    import onnxruntime as ort
    from onnxruntime.quantization import quantize_dynamic, QuantType
    verify_file(source)
    if source.resolve() == dest.resolve() or dest.exists():
        raise FileExistsError(dest)
    source_hash = digest(source)
    graph = onnx.load(str(source), load_external_data=False)
    if any(t.data_location == onnx.TensorProto.EXTERNAL for t in onnx.external_data_helper._get_all_tensors(graph)):
        raise ValueError("External tensors are not supported")
    onnx.checker.check_model(graph)
    del graph
    options = ort.SessionOptions()
    options.intra_op_num_threads = 3
    options.inter_op_num_threads = 1
    options.add_session_config_entry("session.intra_op.allow_spinning", "0")
    probes = []
    for n in (7040, 8640, 11840, 19840, 40640):
        t = np.arange(n, dtype=np.float32) / 16000
        probes.append((.08*np.sin(2*np.pi*173*t)+.03*np.sin(2*np.pi*347*t)).astype(np.float32)[None,:])
    probes.append(np.zeros((1, 11840), dtype=np.float32))
    def measure(path):
        session = ort.InferenceSession(str(path), options, providers=["CPUExecutionProvider"])
        if {x.name:x.type for x in session.get_inputs()} != {"audio":"tensor(float)"}:
            raise ValueError("ContentVec input contract")
        names = sorted(x.name for x in session.get_outputs())
        if "unit12" not in names:
            raise ValueError("Expected ContentVec unit12")
        outputs, times = [], []
        for x in probes:
            session.run(names, {"audio":x})
            begin = time.perf_counter()
            row = session.run(names, {"audio":x})
            times.append(round((time.perf_counter()-begin)*1000,2))
            outputs.append(row)
        return names, outputs, times
    with tempfile.TemporaryDirectory(dir=dest.parent) as folder:
        candidate = Path(folder)/"candidate.onnx"
        # Quantize constant-weight MatMul only. Keep convolution, normalization,
        # softmax and public FP32 tensors unchanged.
        quantize_dynamic(str(source), str(candidate), per_channel=True,
                         weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul"],
                         extra_options={"MatMulConstBOnly":True})
        graph = onnx.load(str(candidate), load_external_data=False)
        if any(t.data_location == onnx.TensorProto.EXTERNAL for t in onnx.external_data_helper._get_all_tensors(graph)):
            raise ValueError("External quantized tensors are not supported")
        if not any(n.op_type == "MatMulInteger" for n in graph.graph.node):
            raise ValueError("No quantized MatMul")
        props = {p.key:p.value for p in graph.metadata_props}
        props.update({SOURCE_KEY:source_hash, METHOD_KEY:METHOD})
        onnx.helper.set_model_props(graph, props)
        onnx.checker.check_model(graph)
        onnx.save(graph, str(candidate))
        del graph
        verify_file(candidate)
        if candidate.stat().st_size >= source.stat().st_size:
            raise ValueError("Candidate not smaller")
        names, original, base_ms = measure(source)
        new_names, reduced, new_ms = measure(candidate)
        if names != new_names:
            raise ValueError("Output names changed")
        results = []
        for x, a, b in zip(probes, original, reduced):
            results.append({"samples":x.size, "outputs":dict(zip(names,[check_similarity(i,j) for i,j in zip(a,b)]))})
        if digest(source) != source_hash:
            raise ValueError("Source changed during conversion")
        output_hash = digest(candidate)
        os.link(candidate, dest)
    return {"source_sha256":source_hash, "candidate_sha256":output_hash,
            "source_bytes":source.stat().st_size, "candidate_bytes":dest.stat().st_size,
            "fp32_cpu_ms":base_ms,"int8_cpu_ms":new_ms,"synthetic_features":results,
            "android_verified":False,"speech_quality_verified":False}

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("source",type=Path)
    p.add_argument("output",type=Path)
    p.add_argument("--confirm-rights",action="store_true")
    args = p.parse_args()
    if not args.confirm_rights:
        p.error("Review source model terms before making a local derivative")
    print(json.dumps(convert(args.source.resolve(),args.output.resolve()),indent=2))
