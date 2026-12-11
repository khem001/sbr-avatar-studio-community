"""Build a private, verified SBR Voice ZIP using the tested public model sources.

Run inside the documented Python 3.11 CPU environment. No upload or publication.
"""
import argparse
import hashlib
import shutil
import subprocess
import tempfile
import urllib.request
import zipfile
from pathlib import Path
from types import SimpleNamespace
from prepare import PIN, MAX, extract, export, pack, digest

SOURCE = (
    "https://huggingface.co/ayurukaaa/RVC_MODEL/resolve/4f0597391c2af5c4e2ae7f2952f9a812e9ae9dcc/20230525_v2%E7%89%88_CommonVoice%E3%83%99%E3%83%BC%E3%82%B9RVC%E3%83%A2%E3%83%87%E3%83%AB_%E3%82%AF%E3%83%BC%E3%83%AB%E7%B3%BB_.zip",
    "74ef99fae18caaa4e42b9f727b97266ad62ee7da9d438d141ca65dcdfbb8d276",
)
CHECKPOINT = "58358e9d0c2b6201e154313f2b4ce9f23b026db152b2c705c6e1d871678e4014"
ANALYSIS = {
    "contentvec.onnx": (
        "https://huggingface.co/wok000/weights_gpl/resolve/c2f3e4a8884dba0995347dfe24dc0ad40acb9eb7/content-vec/contentvec-f.onnx",
        "4b31ed3d95a568fab7952de923ff7f7d3d17128ea6fce69f665509d24c3156db",
    ),
    "rmvpe.onnx": (
        "https://huggingface.co/wok000/weights_gpl/resolve/4e52f49020cfef782268184e44a9a67798c6061e/rmvpe/rmvpe_20231006.onnx",
        "84f0586308e36157f75b77c8591bf636d6719c0c4ba95f8faf3df479e7566219",
    ),
}

def fetch(source, target, limit=MAX):
    url, expected = source
    print("Download:", target.name, flush=True)
    total = 0
    with urllib.request.urlopen(url, timeout=60) as inp, target.open("xb") as out:
        while chunk := inp.read(1024 * 1024):
            total += len(chunk)
            if total > limit:
                raise ValueError("Download exceeds allowed size")
            out.write(chunk)
    if digest(target) != expected:
        raise ValueError("SHA-256 mismatch: " + target.name)

def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--output", type=Path, required=True)
    cli.add_argument("--source-zip", type=Path, help="Use the existing identical owner-local ZIP instead of downloading it")
    cli.add_argument("--license", type=Path, required=True, help="Reviewed notices and sources for all three weights")
    cli.add_argument("--confirm-rights", action="store_true")
    args = cli.parse_args()
    if not args.confirm_rights:
        cli.error("Review the source terms and explicitly confirm rights before creating the pack")
    out = args.output.resolve()
    license_path = args.license.resolve()
    if out.exists() or not out.parent.is_dir():
        cli.error("Choose a new output file in an existing directory")
    if not license_path.is_file() or not 5 <= license_path.stat().st_size <= 65536:
        cli.error("A reviewed license/provenance file is required")
    if shutil.disk_usage(out.parent).free < 4 * 1024**3:
        cli.error("At least 4 GiB of free working storage is required")
    import torch, onnx, onnxruntime, numpy
    with tempfile.TemporaryDirectory(prefix="sbr-rvc-", dir=out.parent) as folder:
        root = Path(folder).resolve()
        archive = root / "source.zip"
        if args.source_zip:
            archive = args.source_zip.resolve()
            if digest(archive) != SOURCE[1]:
                raise ValueError("Owner ZIP differs from verified source")
        else:
            fetch(SOURCE, archive, 250000000)
        with zipfile.ZipFile(archive) as z:
            matches = [i.filename for i in z.infolist()
                       if not i.is_dir() and i.filename.rsplit("/", 1)[-1] == "CommonVoice02a8V2.pth"]
        if len(matches) != 1:
            raise ValueError("Expected one checkpoint")
        checkpoint = root / "source.pth"
        extract(archive, matches[0], checkpoint, CHECKPOINT)
        upstream = root / "upstream"
        subprocess.run(["git", "init", str(upstream)], check=True)
        subprocess.run(["git", "-C", str(upstream), "fetch", "--depth=1", "https://github.com/w-okada/voice-changer.git", PIN], check=True)
        subprocess.run(["git", "-C", str(upstream), "checkout", "--detach", "FETCH_HEAD"], check=True)
        print("Export trained RVC on CPU", flush=True)
        export(checkpoint, upstream, root / "voice.onnx", CHECKPOINT)
        for name, source in ANALYSIS.items():
            fetch(source, root / name)
        print("Validate three actual ONNX models and create private ZIP", flush=True)
        pack(SimpleNamespace(contentvec=root / "contentvec.onnx", rmvpe=root / "rmvpe.onnx",
                             voice=root / "voice.onnx", license=license_path, output=out,
                             confirm_rights=True))
    print("Local pack:", out, flush=True)

if __name__ == "__main__":
    main()
