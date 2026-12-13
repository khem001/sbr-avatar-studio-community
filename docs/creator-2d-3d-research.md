# Creator 2D / 3D research gate

- See-through (https://github.com/shitagaki-lab/see-through; https://arxiv.org/abs/2602.03749) separates semantic decomposition, diffusion reconstruction and pseudo-depth. Existing MobileSAM cannot infer roles without prompts. Compare licensed PSD outputs on identical images before replacing segmentation.
- Depth Anything V2 (https://github.com/DepthAnything/Depth-Anything-V2) estimates relative depth. Small model Apache-2.0 per upstream README; other variants have different terms. Imported depth evidence now supported; no local inference until verified pinned ONNX export, tensor contract and device benchmarks.
- UniRig (https://github.com/VAST-AI-Research/UniRig) predicts 3D skeleton and skinning weights from 3D geometry. Study structure-first rigging; do not import a 3D rig as a 2D solution. Current attachment candidates are role heuristics.
- Mao and Inochi remain reference fixtures for visual and quantitative rig comparison. No third-party source or model copied here.

Implemented original alpha-based centroid/visible anchor, candidate parent, full overlap and optional relative depth diagnostics. Only exclusive visible pixels contribute depth; candidates require overlapping masks and separated quantiles. No automatic draw order, joint prediction, hidden art reconstruction or semantic recognition. Preserve Iki format.

Next: rights-cleared common inputs and ground-truth layers, IoU and boundary error, order accuracy against labeled overlap pairs, landmark/rig deformation tests, real memory and elapsed time on tablet. Compare with See-through and existing point prompts. No benchmark has been run yet.
