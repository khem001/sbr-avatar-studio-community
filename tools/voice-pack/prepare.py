"""Owner-local RVC preparation; no network, upload, or model redistribution."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

PIN = "7e2ce5c4800010bbc7604968bd29b802534fac05"
MAX = 512 * 1024 * 1024
NAMES = ("contentvec.onnx", "rmvpe.onnx", "voice.onnx")

def digest(path):
    with path.open("rb") as f:
        return hashlib.file_digest(f, "sha256").hexdigest()

def verify_file(path):
    if not path.is_file() or not 64 <= path.stat().st_size <= MAX:
        raise ValueError(f"Invalid model size: {path.name}")

def extract(archive, member, dest, expected):
    """Extract exactly one owner-selected checkpoint, never archive paths."""
    if dest.exists():
        raise FileExistsError(dest)
    with zipfile.ZipFile(archive) as z:
        rows = [i for i in z.infolist() if i.filename == member]
        if len(rows) != 1 or rows[0].is_dir() or not member.lower().endswith(".pth"):
            raise ValueError("Choose exact unique .pth member")
        if not 64 <= rows[0].file_size <= MAX:
            raise ValueError("Checkpoint size")
        with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
            out = Path(tmp) / "checkpoint.pth"
            with z.open(rows[0]) as src, out.open("wb") as dst:
                total = 0
                while chunk := src.read(65536):
                    total += len(chunk)
                    if total > MAX:
                        raise ValueError("Checkpoint exceeds limit")
                    dst.write(chunk)
            if digest(out) != expected.lower():
                raise ValueError("Checkpoint SHA-256 mismatch")
            os.link(out, dest)

def export(checkpoint, upstream, dest, expected):
    verify_file(checkpoint)
    if digest(checkpoint) != expected.lower():
        raise ValueError("Checkpoint SHA-256 mismatch")
    if dest.exists():
        raise FileExistsError(dest)
    if subprocess.check_output(["git", "-C", str(upstream), "rev-parse", "HEAD"], text=True).strip() != PIN:
        raise ValueError("Use audited upstream commit " + PIN)
    if subprocess.check_output(["git", "-C", str(upstream), "status", "--porcelain", "--untracked-files=no"], text=True).strip():
        raise ValueError("Upstream tracked source has modifications")
    # Run only in a user-prepared, isolated upstream environment.
    import torch
    c = torch.load(checkpoint, map_location="cpu", weights_only=True)
    if c.get("version") != "v2" or c.get("f0") != 1 or c.get("sr") != "40k" or c["config"][-1] != 40000:
        raise ValueError("This export path is RVC V2 F0 40k only")
    import onnx
    # Use the exact pinned upstream neural network, not the server or its GPU dependencies.
    server = upstream / "server"
    sys.path.insert(0, str(server))
    from voice_changer.RVC.onnxExporter.SynthesizerTrnMs768NSFsid_ONNX import SynthesizerTrnMs768NSFsid_ONNX
    torch.set_num_threads(2)
    net = SynthesizerTrnMs768NSFsid_ONNX(*c["config"], is_half=False).cpu().float().eval()
    incompatible = net.load_state_dict(c["weight"], strict=False)
    if incompatible.unexpected_keys or any(not k.startswith("enc_q.") for k in incompatible.missing_keys):
        raise ValueError("Checkpoint does not match the pinned RVC V2 architecture")
    del c
    meta = dict(application="VC_CLIENT", version="2.1",
                modelType="pyTorchRVCv2", samplingRate=40000,
                f0=True, embChannels=768, embedder="hubert_base",
                embOutputLayer=12, useFinalProj=False)
    with tempfile.TemporaryDirectory(dir=dest.parent) as tmp:
        raw = Path(tmp) / "voice.onnx"
        with torch.no_grad():
            torch.onnx.export(net, (torch.zeros(1, 64, 768), torch.tensor([64]),
                              torch.ones(1, 64, dtype=torch.long), torch.zeros(1, 64),
                              torch.tensor([0])), str(raw), dynamo=False,
                              input_names=["feats", "p_len", "pitch", "pitchf", "sid"],
                              output_names=["audio"], opset_version=17,
                              dynamic_axes={"feats": {1: "frames"}, "pitch": {1: "frames"},
                                            "pitchf": {1: "frames"}, "audio": {0: "samples"}})
        graph = onnx.load(str(raw))
        onnx.helper.set_model_props(graph, {"metadata": json.dumps(meta)})
        onnx.checker.check_model(graph)
        onnx.save(graph, str(raw))
        del graph, net
        verify_file(raw)
        # Verify real dynamic Synth inference before publishing the output.
        import numpy as np
        import onnxruntime as ort
        opts = ort.SessionOptions()
        opts.intra_op_num_threads = 2
        opts.inter_op_num_threads = 1
        session = ort.InferenceSession(str(raw), opts, providers=["CPUExecutionProvider"])
        for frames in (32, 96):
            y = session.run(["audio"], {"feats": np.zeros((1, frames, 768), np.float32),
                             "p_len": np.array([frames], np.int64),
                             "pitch": np.full((1, frames), 80, np.int64),
                             "pitchf": np.full((1, frames), 180, np.float32),
                             "sid": np.array([0], np.int64)})[0]
            if y.dtype != np.float32 or y.size != frames * 400 or not np.isfinite(y).all():
                raise ValueError("Exported Synth failed dynamic CPU inference")
        os.link(raw, dest)

def validate(paths):
    import numpy as np
    import onnx
    import onnxruntime as ort
    for p in paths:
        verify_file(p)
        model = onnx.load(str(p), load_external_data=False)
        if any(t.data_location == onnx.TensorProto.EXTERNAL for t in onnx.external_data_helper._get_all_tensors(model)):
            raise ValueError("External ONNX tensor files not supported")
        onnx.checker.check_model(model)
        del model
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    options.inter_op_num_threads = 1
    sessions = [ort.InferenceSession(str(p), options, providers=["CPUExecutionProvider"]) for p in paths]
    h, p, v = sessions
    def inputs(s, expected):
        got = {x.name: x.type for x in s.get_inputs()}
        if got != expected:
            raise ValueError(f"ONNX input mismatch: {got}")
    F, I = "tensor(float)", "tensor(int64)"
    inputs(h, {"audio": F})
    inputs(p, {"waveform": F, "threshold": F})
    inputs(v, {"feats": F, "p_len": I, "pitch": I, "pitchf": F, "sid": I})
    meta = json.loads(v.get_modelmeta().custom_metadata_map["metadata"])
    expected = {"samplingRate": 40000, "embChannels": 768, "embOutputLayer": 12,
                "f0": True, "useFinalProj": False}
    if any(meta.get(k) != val for k, val in expected.items()):
        raise ValueError("Voice metadata must match RVC V2 40k FP32")
    if "unit12" not in {o.name for o in h.get_outputs()} or len(p.get_outputs()) != 1 or "audio" not in {o.name for o in v.get_outputs()}:
        raise ValueError("Output contract mismatch")
    report = []
    for duration in (0.5, 4.0):
        n = int(16000 * duration)
        t = np.arange(n, dtype=np.float32) / 16000
        signal = (0.05 * np.sin(2 * np.pi * 180 * t)).astype(np.float32)
        wav = np.pad(signal, (4000, 4000))[None, :]
        feat = h.run(["unit12"], {"audio": wav})[0]
        pitch = p.run(None, {"waveform": wav, "threshold": np.array([.3], dtype=np.float32)})[0].reshape(-1)
        if feat.ndim != 3 or feat.shape[0] != 1 or feat.shape[2] != 768 or not 1 <= feat.shape[1] <= 400 or not 1 <= pitch.size <= 800:
            raise ValueError("Feature/pitch shape")
        if not np.isfinite(feat).all() or not np.isfinite(pitch).all():
            raise ValueError("Nonfinite feature/pitch")
        frames = min(wav.size // 160, feat.shape[1] * 2, pitch.size)
        if frames < 25:
            raise ValueError("Too few frames")
        f0 = np.clip(pitch[:frames], 0, 2000).astype(np.float32)
        lo, hi = np.log1p(50 / 700), np.log1p(1100 / 700)
        coarse = np.clip(np.floor(1.5 + 254 * (np.log1p(f0 / 700) - lo) / (hi - lo)), 1, 255).astype(np.int64)
        audio = v.run(["audio"], {"feats": np.repeat(feat, 2, axis=1)[:, :frames, :].astype(np.float32),
                      "p_len": np.array([frames], dtype=np.int64), "pitch": coarse[None, :],
                      "pitchf": f0[None, :], "sid": np.array([0], dtype=np.int64)})[0].reshape(-1)
        if audio.dtype != np.float32 or not np.isfinite(audio).all() or not int(duration * 40000) + 6000 <= audio.size <= 48000 * 8:
            raise ValueError("Synth output size/type/finite check failed")
        report.append({"input_seconds": duration, "frames": frames, "output_samples": audio.size})
    return report

def pack(args):
    paths = [args.contentvec, args.rmvpe, args.voice]
    if args.output.exists():
        raise FileExistsError(args.output)
    rights = args.license.read_bytes()
    if not 5 <= len(rights) <= 65536:
        raise ValueError("Provide source and license terms for all three weights")
    if not args.confirm_rights:
        raise ValueError("Explicit rights confirmation required")
    hashes = [digest(p) for p in paths]
    report = validate(paths)
    with tempfile.TemporaryDirectory(dir=args.output.parent) as tmp:
        target = Path(tmp) / "pack.zip"
        with zipfile.ZipFile(target, "w", compression=zipfile.ZIP_STORED) as z:
            for p, name in zip(paths, NAMES):
                z.write(p, name)
            z.writestr("LICENSE.txt", rights)
        if hashes != [digest(p) for p in paths]:
            raise ValueError("Source changed during validation")
        os.link(target, args.output)
    print(json.dumps({"cpu_graph_smoke": report, "sha256": digest(args.output),
                      "files": dict(zip(NAMES, hashes)), "android_verified": False}, indent=2))

def main():
    cli = argparse.ArgumentParser(description=__doc__)
    sub = cli.add_subparsers(dest="action", required=True)
    a = sub.add_parser("extract")
    a.add_argument("archive", type=Path)
    a.add_argument("member")
    a.add_argument("dest", type=Path)
    a.add_argument("--sha256", required=True)
    a = sub.add_parser("export")
    a.add_argument("checkpoint", type=Path)
    a.add_argument("upstream", type=Path)
    a.add_argument("dest", type=Path)
    a.add_argument("--sha256", required=True)
    a = sub.add_parser("pack")
    for name in ("contentvec", "rmvpe", "voice", "license", "output"):
        a.add_argument("--" + name, required=True, type=Path)
    a.add_argument("--confirm-rights", action="store_true")
    args = cli.parse_args()
    if args.action == "extract":
        extract(args.archive.resolve(), args.member, args.dest.resolve(), args.sha256)
    elif args.action == "export":
        export(args.checkpoint.resolve(), args.upstream.resolve(), args.dest.resolve(), args.sha256)
    else:
        pack(args)

if __name__ == "__main__":
    main()
