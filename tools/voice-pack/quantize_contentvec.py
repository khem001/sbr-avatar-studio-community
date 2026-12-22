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

def convert(source, dest, extended=False):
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
    # Select named constant-weight matrix multiplies; preserve graph order.
    weights = {t.name:tuple(t.dims) for t in graph.graph.initializer}
    eligible = [(n.name, weights[n.input[1]]) for n in graph.graph.node
                if n.op_type == "MatMul" and n.name and len(n.input) == 2
                and n.input[1] in weights and len(weights[n.input[1]]) == 2]
    if not eligible or len({name for name,_ in eligible}) != len(eligible):
        raise ValueError("Expected unique named constant-weight MatMul nodes")
    # Prefer feed-forward matrices with expansion/contraction dimensions.
    # The attention projections and earlier encoder stages can stay FP32.
    ffn = [name for name,dims in eligible if min(dims)>0 and max(dims)>=2*min(dims)]
    names_all = [name for name,_ in eligible]
    preferred = ffn or names_all
    plans = [("all-matmul", names_all), ("feed-forward", preferred)]
    for div in (2,4,8):
        count = max(1,len(preferred)//div)
        plans.extend([(f"last-1/{div}",preferred[-count:]),(f"first-1/{div}",preferred[:count])])
    plans.append(("last-single",preferred[-1:]))
    if extended:
        # The verified 12-node plan remains available as the baseline.
        # Search a bounded set of larger mixed variants, not just all-or-nothing.
        attention = [name for name in names_all if name not in set(preferred)]
        extra = []
        for count in (16,18,20,22):
            if count < len(preferred):
                extra.extend([(f"last-{count}",preferred[-count:]),(f"first-{count}",preferred[:count])])
        for count in (12,24,36):
            if count <= len(attention):
                extra.append((f"late-ffn12-attention{count}",preferred[-12:]+attention[-count:]))
        # Larger compression first. Preserve the previously tested default
        # conversion path when extended is false.
        extra.sort(key=lambda p:sum(__import__("math").prod(dict(eligible)[n]) for n in p[1]),reverse=True)
        plans = plans[:2] + extra + plans[2:]
    unique_plans, seen = [], set()
    for label,nodes in plans:
        key=tuple(nodes)
        if key not in seen:
            seen.add(key)
            unique_plans.append((label,nodes))
    print(json.dumps({"eligible_matmul":len(eligible),"feed_forward_candidates":len(ffn),"candidate_plans":[[label,len(nodes)] for label,nodes in unique_plans]}),flush=True)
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
    names, original, base_ms = measure(source)
    attempts = []
    with tempfile.TemporaryDirectory(dir=dest.parent) as folder:
        candidate = Path(folder)/"candidate.onnx"
        for label,nodes in unique_plans:
            candidate.unlink(missing_ok=True)
            quantize_dynamic(str(source), str(candidate), per_channel=True,
                             weight_type=QuantType.QInt8, op_types_to_quantize=["MatMul"],
                             nodes_to_quantize=nodes,
                             extra_options={"MatMulConstBOnly":True})
            graph = onnx.load(str(candidate), load_external_data=False)
            if any(t.data_location == onnx.TensorProto.EXTERNAL for t in onnx.external_data_helper._get_all_tensors(graph)):
                raise ValueError("External quantized tensors are not supported")
            converted = sum(n.op_type == "MatMulInteger" for n in graph.graph.node)
            if not converted:
                del graph
                print(json.dumps({"plan":label,"rejected":"No quantized MatMul"}),flush=True)
                continue
            props = {p.key:p.value for p in graph.metadata_props}
            props.update({SOURCE_KEY:source_hash,METHOD_KEY:METHOD,
                          "sbr.contentvec.quantization_plan":label,
                          "sbr.contentvec.quantized_matmul":str(converted)})
            onnx.helper.set_model_props(graph, props)
            onnx.checker.check_model(graph)
            onnx.save(graph, str(candidate))
            del graph
            verify_file(candidate)
            size=candidate.stat().st_size
            if size >= source.stat().st_size:
                print(json.dumps({"plan":label,"rejected":"Candidate not smaller","bytes":size}),flush=True)
                continue
            new_names, reduced, new_ms = measure(candidate)
            if names != new_names:
                raise ValueError("Output names changed")
            results, failures = [], []
            for x,a,b in zip(probes,original,reduced):
                row={}
                for name,i,j in zip(names,a,b):
                    try:
                        row[name]=check_similarity(i,j)
                    except ValueError as e:
                        failures.append({"samples":int(x.size),"output":name,"reason":str(e)})
                results.append({"samples":int(x.size),"outputs":row})
            attempt={"plan":label,"selected_nodes":len(nodes),"quantized_matmul":converted,
                     "candidate_bytes":size,"int8_cpu_ms":new_ms,"failures":failures}
            attempts.append(attempt)
            print(json.dumps(attempt),flush=True)
            if failures:
                continue
            if digest(source) != source_hash:
                raise ValueError("Source changed during conversion")
            output_hash = digest(candidate)
            os.link(candidate, dest)
            break
        else:
            raise ValueError("No smaller quantized variant met the unchanged feature similarity thresholds; retain FP32")
    return {"source_sha256":source_hash,"candidate_sha256":output_hash,
            "source_bytes":source.stat().st_size,"candidate_bytes":dest.stat().st_size,
            "selected_plan":label,"quantized_matmul":converted,"attempts":attempts,
            "fp32_cpu_ms":base_ms,"int8_cpu_ms":new_ms,"synthetic_features":results,
            "android_verified":False,"speech_quality_verified":False}

if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("source",type=Path)
    p.add_argument("output",type=Path)
    p.add_argument("--confirm-rights",action="store_true")
    p.add_argument("--extended-search",action="store_true",help="Search more mixed variants with the same feature thresholds")
    args = p.parse_args()
    if not args.confirm_rights:
        p.error("Review source model terms before making a local derivative")
    print(json.dumps(convert(args.source.resolve(),args.output.resolve(),extended=args.extended_search),indent=2))
