# SBR Iki Creator proof (not an Android release)

Isolated browser integration from RC4 community commit 2608cf00. No change to native APK, Hub, FCM, production transfers, model library, or original artwork. No sample artwork is redistributed. No API calls or automatic uploads.

## Run
Node 22: `npm install`, `npm test`, `npm run dev`, then open localhost. Dependencies are exact direct versions from upstream source 8c27475ce235d71b89983daaef537e9bbd74ac64; npm availability and transitive lockfile have not yet been verified. Do not ship this proof as an Android asset until a reproducible lockfile, license review and WebView test exist.

1. Import a trusted local .iki model with embedded PNG textures (e.g. Bob, obtained separately from upstream).
2. Move the pose sliders. Check texture upload, eyes, mouth, turns, and reload.
3. Import aligned named transparent PNGs (face.png, eye_L.png, eye_R.png, mouth.png etc.) and click create rig. Role validation and alpha measurement use upstream Iki. Export and reopen the generated .iki.
4. Single flat image decomposition is intentionally NOT faked. The next stage is a verified provider that returns aligned semantically separated and inpainted layers; a flat image is not accepted as a rig-ready layer set.
5. Next gate: verify on desktop; then package locally for an isolated Android WebView, map actual SBR tracking signals, validate fold/pose metrics and model persistence. No APK build or release is authorized by this change.

## Rights
The two DOM helper modules under upstream/ are copied verbatim from Iki at 8c27475ce235d71b89983daaef537e9bbd74ac64 (MIT, license included). Package versions: editor 0.41.0, engine 0.15.0, format 0.15.0. Inspect resolved third-party notices before distribution. No model weights or upstream character images bundled.

## Current scope
Manual slider preview, real layer-to-Iki API call and export path, pre-decode PNG limits. Not full-image reconstruction, automated quality repair, tracking, native integration, or release. The browser renderer still needs verification with trusted fixtures.
