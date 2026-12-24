# Source-aware mask authoring and shared stencil coverage

Reference: docs/reference-model-budget.md records Mao's 37 clippings, 16 unique combinations and 10 reversed clippings from the official Cubism performance manual. This motivates shared coverage, not copying assets or a claim of equivalence. Aka binary has not been freshly inspected.

The existing layer measurer records opaque runs for iris/pupil/highlight/blush. If a pupil or highlight has nonempty opaque coverage wholly within its iris including crop containment, author the iris as nested mask (already clipped by its eye); otherwise preserve eye-white clipping. Only contained blush gets face clipping; absent evidence leaves art unchanged. Not soft alpha or proof of visual equivalence.

Player reuses the last exactly matching flat or nested stencil coverage within one synchronous render frame. Normal draws don't write stencil. Invalidate on different writes, occlusion and frame reset. No reordering, textures, framebuffer or solver. Regression exercises authoring, missing/empty/gapped source, actual measurement and browser pixel/stencil-clear count with repeated groups. Existing nested invalid fixtures remain.

Parameter-driven occlusion is not dynamic draw order. True keyed order and composite group authoring remain separate work requiring format/editor/runtime round-trip and visual tests. No APK, Site/Plugin, or physical-device claim.
