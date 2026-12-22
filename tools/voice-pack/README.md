# Owner-local RVC V2 voice-pack preparation

The app already has a shared ONNX RVC engine. Do not add another engine or commit model weights. The tool is intended for the owner's separate desktop Python environment; it does not download, train, publish, or send voice data to a service.

## Existing model
Common Voice-based RVC V2 Cool Style is an existing 40 kHz F0 checkpoint. The original archive includes a checkpoint, index and feature array. Preserve the archive. Only the checkpoint is needed for this export. Android currently runs without retrieval index. The checkpoint's CC0 declaration and speaker non-identification condition do not establish rights to other model weights.

## Steps
1. Extract the exact PTH member using `python prepare.py extract ARCHIVE EXACT_MEMBER DEST.pth --sha256 EXPECTED_SHA256` (or use a trusted local extraction). The script verifies the byte hash and never extracts archive-provided paths.
2. In a separate, isolated checkout of w-okada/voice-changer at commit 7e2ce5c4800010bbc7604968bd29b802534fac05, install CPU PyTorch and the small export requirements below; the full Voice Changer server is not required. Run `python prepare.py export DEST.pth UPSTREAM_DIR voice.onnx --sha256 EXPECTED_SHA256`. The CPU FP32 export uses the exact pinned upstream SynthesizerTrnMs768NSFsid_ONNX class, checks weights and validates dynamic inference at two lengths. The export wrapper does not load a server. Alternatively use its CPU FP32 UI export with the same contract. Do not use unknown pickle checkpoints.
3. Obtain compatible ContentVec and RMVPE ONNX assets from their actual upstream sources, record their individual terms, and review rights separately. w-okada WeightDownloader.py points to weights_gpl/content-vec/contentvec-f.onnx and weights_gpl/rmvpe/rmvpe_20231006.onnx. These are NOT bundled or automatically downloaded. Free download does not imply MIT or permission to redistribute them.
4. With Python 3.11+, numpy, onnx and onnxruntime installed, run `python prepare.py pack --contentvec contentvec-f.onnx --rmvpe rmvpe_20231006.onnx --voice voice.onnx --license LICENSE.txt --output SBR-Voice.zip --confirm-rights`. LICENSE.txt must contain the provenance and terms for all three files. The packer validates the actual CPU inference pipeline at two durations and writes exactly the Android archive layout. Synthetic tones exercise graph contracts; they are not evidence of speech quality or identity preservation.
5. Import ZIP into Voice Studio, record a short consented sample, convert, listen, test latency/thermal use, and only then test Stream and live monitor. Android real-time or Discord routing is not certified by desktop graph checks.

No checkpoint, model weights, recordings, credentials or generated ONNX/ZIP should be committed to the public repository.

## Minimal CPU environment (Linux, Python 3.11)
```sh
python -m venv .venv
source .venv/bin/activate
python -m pip install torch==2.6.0 --index-url https://download.pytorch.org/whl/cpu
python -m pip install numpy==1.26.4 onnx==1.17.0 onnxruntime==1.20.1
```
This dependency combination is proposed, not yet verified against the owner's actual trained checkpoint. The CPU export does not require CUDA, FAISS, a web server or retraining. Keep the original index locally; the Android app still does not use retrieval. Never upload private model data to a public Actions run.

## Verified Cool Style model: one-command private preparation
The public CPU proof [run 48817112003](https://github.com/khem001/sbr-avatar-studio-community/actions/runs/48817112003) passed actual checkpoint export and three-model inference at 0.5 and 4 seconds. The output is **not** a listening test or Android benchmark. The workflow intentionally removed temporary weights instead of uploading artifacts. In the documented CPU Python environment, use:

```sh
python tools/voice-pack/build_cool_voice.py --output SBR-Voice.zip --source-zip "/path/to/original.zip" --license LICENSE.txt --confirm-rights
```
Omit --source-zip to download the identical pinned public archive. The command checks archive, checkpoint and both analysis weight SHA-256 hashes, uses the pinned upstream architecture, exports on CPU, validates actual ONNX inference, and writes the local ZIP only if all checks pass. Keep the license/provenance record for all three weights, including the source's non-identification condition and the GPL weight terms. The local pack is not published. Requires git, the CPU dependencies documented above, internet for the pinned public sources, and at least 4 GiB free storage. This convenience wrapper has not itself completed an end-to-end run; its constituent export and inference functions passed the public proof.

## Experimental local ContentVec INT8
Use the same original ContentVec file used by the selected installed pack. In a separate Python environment with onnx, numpy and onnxruntime installed:
```sh
python tools/voice-pack/quantize_contentvec.py contentvec-f.onnx contentvec-int8.onnx --confirm-rights
```
This produces a local derivative with source SHA-256 metadata, dynamic constant-weight MatMul INT8, and FP32 inputs/outputs. It checks smaller size, graph, feature similarity and synthetic inference timings; it does not prove real speech or ARM64 performance. Do not publish model weights. Import through Voice Studio for the exact pack, then opt in and compare benchmark and spoken samples with FP32. No automatic change to offline conversion or existing model files.
