# SBR Image-to-VTuber — local GPU Creator

This branch adds an actual single-image path to the isolated Iki Creator. It is not an Android APK or a verified production release.

## Install on a compatible NVIDIA GPU computer
Use Node 22 and a Python environment compatible with See-through. Follow upstream setup and model/license requirements:
https://github.com/shitagaki-lab/see-through/tree/fc4440db7c076518e313f378e28b1504e9886a95
Check out that exact revision. Download/install weights yourself after reviewing their terms. No weights are bundled; no cloud provider or API subscription is configured. See-through requires significant GPU memory and disk space.

From tools/iki-creator:
```sh
npm install
npm test
npm run build
python -m pip install -r requirements.txt
python -m unittest server_test
python server.py --seethrough /absolute/path/to/see-through --python /absolute/path/to/its/python
```
Open http://127.0.0.1:8765. Choose a plain-background, front-facing bust PNG/JPEG, click Create, and wait for semantic separation, inpainting, PSD-to-aligned-layer normalization, Iki mesh/rig/physics generation, sampled fold inspection and WebGL texture validation. Export the .iki only after inspection. Original image is never overwritten. The server accepts only same-origin loopback POST requests, one active inference at a time, and uses temporary files. No idle polling.

## Limits
- Actual GPU inference, npm package resolution, browser render and Android WebView remain unverified in this environment. Exact direct package versions are declared; lockfile not yet verified. Do not distribute APK or claim full E2E success.
- The adapter targets frontal busts and upstream V3 PSD labels. It rejects unsplit eyes, missing roles, glasses and unknown semantic parts. Clothing/accessories may be grouped (reported explicitly). A sampled structural check is not a visual quality guarantee. No auto-repair or full-body articulation promised.
- This local GPU host is a separate process; it is not installed on the tablet. Android/Hub tracking and model library integration remain gated by real rendering and device tests. No existing app or Site/FCM code is changed.
- Manual .iki preview and aligned PNG import remain available.

## Rights
Iki copied DOM helpers: upstream MIT license under upstream/LICENSE (commit 8c27475ce235d71b89983daaef537e9bbd74ac64). See-through is invoked externally at pinned source revision; verify model weights and dependency terms separately. No character art included.

## Android integration (opt-in source review)
Build the browser assets first (`npm install`, `npm run build`), then enable `-PsbrIkiCreator=true` for Android compilation. The Creator workspace opens an internal offline WebView, with native document selection, rights-confirmed local copies and export. The GPU button is intentionally unavailable inside Android until a secured real inference provider exists. The existing ModelLibrary/Studio selection, remote commands, Face Tracking and streaming are unchanged; Iki files are not advertised as compatible with those paths. No network access from the offline renderer. Do not distribute until Android WebView/device and license tests pass.

## Unified local library and renderer
The opt-in Android integration now saves new Iki models in the existing rights-confirmed ModelLibrary, selects them in Studio, and routes rendering through the same native Preview / Face Tracking / overlay / stream entry points. The renderer uses local guarded resources, a verified model hash and the existing pose vector translated to Iki parameters. Head/gaze signs, camera behavior, render timing, thermal behavior and stream output still require physical-device validation; no separate FPS-cap compliance is claimed for Iki. Legacy experimental private Iki archive (if present) is not automatically migrated. GPU inference remains external and unconnected to Android/Hub; no additional remote command is exposed. Export Iki individually before workspace backup until backup/restore format support is verified.

## Lower VRAM and no-GPU import
Default slow profile uses the upstream NF4 4-bit pipeline at 1024 with group offload; install See-through's requirements-inference-bnb.txt to enable it. BF16 block swap at 1024 and group-offload BF16 at 1280 are alternatives. Actual minimum VRAM depends on the model, resolution and GPU; upstream reports approximately 8 GB at 1280 for NF4 or block swap and about 10 GB for group offload, not a guarantee for mobile or for our integration. Jobs run one at a time. No automatic paid provider or retries. A host with no CUDA may start `python server.py` without --seethrough to convert an already decomposed PSD, build a rig, or export an aligned .sbrlayers bundle for the Android Creator. Only GPU inference requires CUDA; using a slower CPU does not remove the CUDA dependency. External PSD services remain optional, manually chosen, and subject to their own limits and privacy terms. The Android bundle import uses the existing Creator and ModelLibrary. Neither GPU inference nor WebView on a physical tablet is verified yet.

### Direct Android PSD import
Use the native Creator's PSD button to convert supported named RGB/RGBA raster PSD v1 (8-bit, normal blend, RAW/RLE, <=24 MiB, <=2048 px, <=32 million aligned pixels) into an internal layer bundle, then run Iki auto-rig in the same workspace. Unsupported layers, masks, effects, ZIP-compressed channels and reversed eye sides are rejected rather than silently flattened. PSD data is never sent to the Hub or GPU provider. Conversion creates a temporary bundle and processes one role at a time, clears old unsaved preview on new jobs, and does not publish automatically. Not a general Photoshop reader or proof that every See-through output is compatible. No GPU single-image inference on Android yet.

### End-to-end browser check and Image Editor handoff
The isolated public CI now runs a synthetic aligned portrait through the built Android-host Creator page, native chunk export and actual WebGL2 runtime pose entry points in headless Chromium. It is not a real CUDA inference or Android camera test. The existing Image Editor can send its validated aligned layers directly into Iki Creator. Separate neck/accessory roles are rejected until explicitly merged or prepared, not discarded. No Hub command, GPU or production APK is enabled by this commit.

### Integration cleanup
Iki uses the main model library for selection, deletion and verified export. The redundant native Iki-only library and exporter were removed. Android SAF multi-selection preserves up to 32 content URIs; background Creator rendering pauses. The FPS/DPR controls are hidden for Iki because the pinned player does not expose a supported render-cap or pixel-ratio API; thermal stop protection remains but no dynamic Iki FPS cap is claimed. Workspace ZIP intentionally excludes Iki until validated restore is implemented; individual .iki export/import is available and the Backup screen explicitly warns about this. Existing SBR V1/V2, PNGTuber, SVG, Hub and FCM paths remain untouched.

## Optional free-tier See-through handoff (Android)
The current public Space (https://huggingface.co/spaces/24yearsold/see-through-demo) uses LayerDiff and Marigold, followed by PSD assembly. In the Space's UI choose 768 resolution and enable **Split arms, eyes and ears into left/right layers**; its actual source calls further_extr with tblr_split and also splits hair when enabled. Some touching parts may still be unsplit. The Android Creator opens the external browser only after consent, never uploads a local image automatically, and accepts the resulting PSD through SAF. The Space does not expose MCP tools; there is no API automation, paid GPU or quota guarantee. Model repository terms differ from the source-code license. Real GPU output and physical tablet import still need QA. The native semantic parser accepts bounded 8-bit RAW/RLE/ZIP and ZIP prediction channels; legacy PSD import retains its earlier rules. CI includes a synthetic PSD generated by the same psd-tools API used by the Space, in addition to malformed-channel tests. This is writer compatibility evidence, not an inference result. Browser rigging rejects reversed or badly placed eyes, reports missing hair/iris/body roles, and retains the source bundle for manual repair when rigging fails. No automated inpainting runs on Android itself.

## PSD mask and Iki backup compatibility
The pinned psd-tools writer creates a user mask when an RGBA layer is written. The semantic reader applies only simple, same-bounds 8-bit masks with normal flags, multiplying transparency by mask coverage; complex masks remain rejected. Legacy PSD semantics are unchanged. The Python converter composites masked layers. Workspace backup v3 includes saved Iki models with the existing rights hash and transactional no-overwrite restore journal. A native envelope check bounds embedded textures before restore; actual model validation and rendering still occur on open. V1/V2 archives remain supported. Voice packs and unsaved Creator state are still excluded. Physical restore QA remains required.

## Runtime motion and stable avatar framing
Use the pinned Iki part-local mesh geometry transformed into model space to derive neutral content bounds, ignoring transparent canvas padding. Face/bust/waist use the face role and keep the upper edge of the artwork (including hats); full uses all parts. A fixed 10% side/top and 4.5% bottom margin is a heuristic, not a sampled posed silhouette; extreme transforms, hidden parts and custom rest deformers may need manual framing. Existing per-model zoom/pan are retained; bounds are computed once, not each tracking frame. The Android overlay receives the stable crop aspect and projected crop floor. Runtime pose parameters interpolate at rAF using elapsed time with faster blink/mouth response. Hold freezes pose/physics, and pause/resume uses an active-time clock to avoid catch-up spring jumps. No claimed 60 FPS or device benchmark; Iki's private render loop is unchanged. The SBR Mesh renderer and original project files are not modified. Unit and browser tests cover motion, hold, fit and native bounds.

## Bounded Rig Inspector and idle motion
The Creator now exposes upstream EditorDocument commands for part position, size, rotation, opacity, order, matrix pivot and existing single-spring settings. Each edit is validated through the actual Iki schema and single-parameter fold checks before the candidate is previewed; rejected edits are inverted, not exported. Undo/redo retains at most 32 successful edits before a new session history boundary. Existing textures, mesh topology and hierarchy remain intact; no atlas remapping or full graphical keyform editor yet. Combined-pose review is a bounded diagnostic (not an all-pose proof or auto-repair). Save as a new model through the existing Android library flow. Runtime uses upstream IdleMotion with a filtered sink only for Breath and AmbientSway at 35% amplitude when physics is enabled; face tracking keeps ownership of head, gaze, blink and lip sync. Hold and pause use the same active clock. Actual device and model quality require physical testing. No Private APK or production changes.

## Graphical rest-pose controls
Select a part or matrix pivot in the existing inspector, enable graphical edit, then drag the purple handle. The preview is held at declared parameter defaults. Upstream landParts supplies the actual landed geometry and wireframe; the pivot probe is an internal synthetic marker used only for math, never saved or rendered as a part. The host estimates a local inverse with finite differences, rejects singular or excessively nonlinear drags, and commits through the existing command/validation/undo path. Pointer preview is a ghost handle, not a live mesh edit. Mesh wireframe is inspection only: no vertex replacement, UV remapping, topology or keyform deletion. Dragging supports touch/pointer input; physical Android QA still needed. Existing numeric controls remain available when a drag cannot be mapped. No original model overwrite, private build or network changes.

Graphical control regression: observe the stable preview stage instead of the visibility-toggled SVG; ignore duplicate size callbacks and cancel an active drag on actual resize. Browser proof now checks handle identity across layout callbacks, actual X movement, undo/redo and exported X. This addresses the DOM-detachment failure without bypassing the rig quality gate.
