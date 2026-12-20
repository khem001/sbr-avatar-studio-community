# SBR Creator shared tools and runtime

The application has one maintained SBR Creator UI in `tools/sbr-mesh-core/examples/editor`.
This folder provides shared layer/rig utilities, the runtime renderer, and the optional
loopback See-through/PSD adapter. The old isolated browser Creator was removed.

## Optional local GPU host

Use Node 22, pnpm 11.25.0 and a Python environment compatible with See-through.
Review the pinned See-through source and model-weight license before installing:
https://github.com/shitagaki-lab/see-through/tree/fc4440db7c076518e313f378e28b1504e9886a95

From the repository root, using a fresh disposable `upstream-iki` directory:

```sh
node tools/iki-upstream/prepare.mjs upstream-iki
cd upstream-iki
pnpm --filter @ikijs/editor-app... install --frozen-lockfile --ignore-scripts
pnpm --filter @ikijs/editor-app build --base=./
cd ../tools/iki-creator
python -m pip install -r requirements.txt
python -m unittest server_test
python server.py --seethrough /absolute/path/to/see-through --python /absolute/path/to/python
```

Open the printed loopback URL with `?local=1`. In SBR Creator, expand Local image-to-VTuber.
Select a source PNG/JPEG and GPU profile (NF4 1024, BF16 block swap 1024 or BF16 1280).
The server runs one actual local job at a time, returns aligned layers, and the main editor uses
the bounded auto-rig path. You can also convert a decomposed PSD without configuring a GPU,
import an existing .sbrlayers bundle and save the bundle even if rigging fails.
No inference provider or model weights are bundled. Native Android does not invoke this server.
Transfer the saved .sbrlayers bundle to Android and select PSD / Layer in SBR Creator. The existing native import bridge validates aligned PNGs and runs the same bounded rig path; original bundle bytes are retained on successful model save. No automatic upload or remote service is required.
Actual CUDA inference and physical Android camera/renderer tests remain unverified.

## Verification and compatibility

`npm test` checks shared limits, motion, atlas planning and runtime timing. The CI builds the
single editor and runtime, exercises real Chromium WebGL, model export/reopen, rig edits and
undo/redo. The synthetic fixture is not an AI inference result. New Android files use .sbrmesh3
and retain Iki JSON compatibility; .iki remains importable. No Hub or plugin deployment.
See docs/iki-remote-creator.md for the native workflow and current limits.
MIT upstream notices are kept in the core and helper source.

## Validate the exact source before transfer (owner-local)
After building and packaging the Android editor as in CI, install the proof dependencies
and Chromium in this folder. Run the same importer, geometry/atlas checks, and WebGL
readiness gate against the actual prepared bundle before queuing Android work:

```sh
npm run validate:source -- /absolute/path/to/source.sbrlayers --split --high
```

Omit the options for embedded storage, or use only `--split` for the normal split tier.
The report includes the hash and byte count of the unchanged bundle, import phase timings,
failure and render readiness. It does not upload artwork, publish a model, or claim physical
Android verification. Do not commit owner source artwork or private validation reports to
the public repository. The Android import trace uses the existing correlated diagnostic
log; Hub sanitizers need to recognize the additional fixed IKI_LAYER_/IKI_RIG_ and IKI_ATLAS
phase names to retain them remotely. No new polling or transport is introduced.

## Framed prepared layer bundle (RC6 candidate, local only)

The existing Android prepared-layer import accepts `sbrlayers/2` with exact top-level `format,canvas,layers,warnings`. Canvas is `{width,height}`; each layer is `{name,png,x,y,width,height}` where png is bare PNG Base64, dimensions match the PNG, x/y are integer top-left original-canvas offsets, and the complete frame must fit the canvas. Names are case-insensitively unique. The legacy /1 path remains unchanged. Actual PNG pixels retain the existing admission budget; virtual alignment is transient (one layer at a time) with a separate 64M normal / 256M high scan-work ceiling. Atlas reads the original cropped texture using local offsets. Existing GPU/model limits, required semantic roles, source retention and visual quality checks remain unchanged. No remote capability or wire format is changed by this candidate; `iki.prepare_layers` still takes aligned /1 assets until a negotiated Android+Hub follow-up. Browser proof exercises framed geometry parity and rejection without replacing an existing document. Physical device quality remains unverified.
