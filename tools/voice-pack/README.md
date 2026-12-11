# Owner-local RVC V2 voice-pack preparation

The app already has a shared ONNX RVC engine. Do not add another engine or commit model weights. The tool is intended for the owner's separate desktop Python environment; it does not download, train, publish, or send voice data to a service.

## Existing model
Common Voice-based RVC V2 Cool Style is an existing 40 kHz F0 checkpoint. The original archive includes a checkpoint, index and feature array. Preserve the archive. Only the checkpoint is needed for this export. Android currently runs without retrieval index. The checkpoint's CC0 declaration and speaker non-identification condition do not establish rights to other model weights.

## Steps
1. Extract the exact PTH member using `python prepare.py extract ARCHIVE EXACT_MEMBER DEST.pth --sha256 EXPECTED_SHA256` (or use a trusted local extraction). The script verifies the byte hash and never extracts archive-provided paths.
2. In a separate, isolated working installation of w-okada/voice-changer at commit 7e2ce5c4800010bbc7604968bd29b802534fac05, install upstream dependencies using its own setup. Run `python prepare.py export DEST.pth UPSTREAM_DIR voice.onnx --sha256 EXPECTED_SHA256`. The CPU FP32 export delegates to the pinned upstream exporter. Alternatively use its CPU FP32 UI export with the same contract. Do not use unknown pickle checkpoints.
3. Obtain compatible ContentVec and RMVPE ONNX assets from their actual upstream sources, record their individual terms, and review rights separately. w-okada WeightDownloader.py points to weights_gpl/content-vec/contentvec-f.onnx and weights_gpl/rmvpe/rmvpe_20231006.onnx. These are NOT bundled or automatically downloaded. Free download does not imply MIT or permission to redistribute them.
4. With Python 3.11+, numpy, onnx and onnxruntime installed, run `python prepare.py pack --contentvec contentvec-f.onnx --rmvpe rmvpe_20231006.onnx --voice voice.onnx --license LICENSE.txt --output SBR-Voice.zip --confirm-rights`. LICENSE.txt must contain the provenance and terms for all three files. The packer validates the actual CPU inference pipeline at two durations and writes exactly the Android archive layout. Synthetic tones exercise graph contracts; they are not evidence of speech quality or identity preservation.
5. Import ZIP into Voice Studio, record a short consented sample, convert, listen, test latency/thermal use, and only then test Stream and live monitor. Android real-time or Discord routing is not certified by desktop graph checks.

No checkpoint, model weights, recordings, credentials or generated ONNX/ZIP should be committed to the public repository.
