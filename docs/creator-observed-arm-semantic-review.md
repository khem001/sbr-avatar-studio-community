# Observed arm and semantic review upgrade

- Existing MediaPipe pose evidence can guide one hanging arm when the opposite side is missing observations; fully observed incompatible poses still refuse both. Preserve source/plan binding and the existing prompt/role/pixel budget.
- AnimeSeg imported palette seeds for body and clothing now require interior points in a face-centered corridor, reducing distant skin-island selection. No new model or automatic anatomical inference.
- Wrist landmarks rank only silhouette-supported wrist candidates; invalid/outside observations retain the original geometry selection.
- GPT native preview plan reserves cases for declared arm/elbow/wrist/leg channels, up to the existing 12-case limit. Actual PNG visual review is still required; no auto-acceptance or new remote service.
- Independent finger rig, pinned semantic checkpoint qualification and real-device measurements remain outstanding. Existing models and Gradle settings unchanged.
