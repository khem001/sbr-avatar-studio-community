# V4.1.0 first Professional Mesh Editor increment
Base RC12 passed CI. Keep V14 format, 320 layers, 8192 total vertices, 169 per drawable. Shared selection weights computed once per gesture and applied relative to captured starting offsets; smoothstep radial falloff, no cumulative drag drift; no added runtime mesh or AI. Four modes: single, tap-select, group drag, soft. Orange selection and weighted preview. Full previous keyform snapshot for one undo; cancel restores snapshot, no save. Existing split triangle and conversion remain. Tests hard/soft, clamp, duplicate rejection and command integration. Remaining: lasso, neutral UV editing with topology checks, vertex removal/retriangulation, deformation quality inspector, advanced warp and 2D parameter grid. CI and physical touch QA not yet confirmed. No APK or Hub change. Original implementation based on existing editor and math; no imported third-party code.

## r2
Added Vertex IDs, numeric UV editing, original keyform preservation and per-key fold inspector in app and Connect. UV and neutral positions are coupled in existing format; full freeform topology editing and lasso remain future work. No third-party code reused. CI/device QA pending.

## r3
Lasso touch selection, exact UV interior insertion, conservative convex interior vertex removal. Existing Keyform interpolation/remapping. Boundary removal, arbitrary face topology, and combined-pose inspection not implemented. CI and device touch QA pending.

## r4
Combined authored keyform inspection up to 81 samples on editor worker, signed triangle area ratio and worst sample IDs. Explicit Connect pose inputs with custom mapping. No renderer changes; continuous pose, graph and physics checks remain outside this inspector. CI pending.
