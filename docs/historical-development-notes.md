# Historical development notes

Archived from README at 90b626b54663982afdafe090bc609236c24ece48. Earlier milestones are not current capabilities or build instructions. Preserve provenance and license notices.

## Historical development notes
The following describes earlier milestones, not verified alpha release capabilities. Package IDs, version numbers and artifact availability in historical notes are not current build instructions.

- Gaming / Discord: original starter SVG avatars, local face tracking, floating overlay,
  lock / hide controls. Discord screen sharing and audio reception require remote-device verification.
- Recording: H.264 MP4, original microphone or silent output up to 5 minutes, offline
  AI microphone conversion with selectable 30/60/120-second duration and silent fallback.
- Voice Studio: compatible imported RVC FP32 ONNX packs only, display names, storage,
  shared model selection, CPU profiles, RAM / thermal guards, WAV preview, throughput benchmark.
- Experimental live AI voice: user-started local/background playback for up to 60 seconds
  with wired/USB headphones. Playback capture is opt-in, not an Android virtual microphone.
  Discord may not capture this stream; never claim direct mic replacement.
- No voice weights bundled. No .pth or .index import, no native Cubism/Inochi runtime.
- Commercial distribution rights and real-device tests are still pending. Keep this
  artifact inside the private project for owner testing, not public release.

Device test: install, deny/grant permissions, try original avatar demo without camera,
then face tracking and overlay lock, rotation, stop and permission revocation.
Confirm camera and microphone indicators end when stopped. Test 30-second silent and
mic recordings before AI; import a compatible authorized pack, benchmark, then try
30-second offline AI output, checking A/V sync and silent fallback. Only then try
60/120 seconds and live headphone playback. For Discord, use a second participant to
verify avatar visibility and AI playback capture independently. Monitor measured FPS,
RAM and thermal status on the target tablet; do not infer performance from CI.
Verify notification stop, sustained overload stop, and no leftover capture session.

# Unified Studio — AI audio postprocessing milestone

Three output modes: silent, original mic, AI-converted mic. AI mode limits capture to 30 seconds, uses existing local ONNX pack, reuses sessions across 3-second cores, overlapping crossfade and context, low-pass downsampling 48 to 16 kHz, timeline-preserving resampling to 48 kHz. AAC remux only replaces original silent video if validated. On AI failure never substitutes the real voice. No real-time conversion, Discord virtual microphone, or actual-weight/Android validation. Normal stop now releases camera, projection and microphone and keeps the existing foreground service alive for local file processing (dataSync type after capture ends). Forced stop or OS process death can still interrupt finalization. Explicit audio mode is validated in the service; missing AI pack cannot fall back to original mic. No APK artifact sent.

# Unified Studio — microphone recording milestone

Optional 48 kHz mono original mic, explicit runtime permission and microphone foreground service type. Independent PCM thread, gain with saturation, optional platform noise suppressor, monotonic alignment to first video frame; encode AAC-LC 96 kbps and remux after stop. No live microphone injection, game/system audio capture or RVC processing in Stream. If audio fails keep original valid silent MP4 and report fallback. Five-minute cap. Capture timing and actual mux playback require real Android tests. No intermediate APK upload.

# Unified Studio development — Local Voice milestone

Voice Studio is within the same app. One ZIP of contentvec.onnx, rmvpe.onnx, voice.onnx (compatible w-okada-style FP32 f0 synth) and optional LICENSE.txt; strict filenames/size/space, provenance, hash, session preflight, atomic import. No weights included, no PTH conversion or FAISS. 4-second microphone recording, batch conversion, playback and WAV export; actual real-weight inference remains unverified. No live voice or MP4 audio in this stage. ONNX Runtime MIT license notice included; CI inventories the actual resolved AAR and copies available embedded notices. Missing exact notices and all user weights/transitive rights must be reviewed before any public distribution.

# Unified Studio development — Model Editor milestone

Native Android editor: import owned PNG layers, edit bounds/grid/opacity/mask/physics, reorder and remove layers, drag vertices at ±1 parameter endpoints, undo last drag, clear channel, save validated V2 copy with explicit provenance. Existing V1/V2 models can be opened; built-in procedural test avatar is not editable. Editor preview shows selected endpoint offsets only, not full shader or mask simulation. Preview the saved model in Studio. No PSD parser or audio engine in this milestone. CI compiles and lints internally; no intermediate artifact upload.

# V1.6 Advanced Rig (engine milestone)

Adaptive grid 4/8/12 cells for legacy models; authored 2–12 cells for v2. 13 normalized tracking channels, additive per-vertex keyforms, ordered alpha-stencil masks, layer opacity, configurable springs, Rig Lab with preview-only controls and expression presets. V1 remains supported. No final character art. Full authoring UI/PSD import and direct alpha transport into Android video compositor are not implemented. Browser tests do not verify physical tablet FPS. See docs/sbr-mesh-v2.md.

# SBR Avatar Studio V1.5 — Original Mesh

Independent WebGL1 mesh engine, 4x4 cells per texture (32 triangles), face tracking mapped to eyes, mouth, eyebrows, head and spring hair. Includes a procedural rig-test character, not finished commercial artwork. Import/export .sbrmesh JSON v1: 5–24 layers, fixed logical 260x330 coordinates, PNG data URIs only, 4 MB total, existing PNG pixel/byte limits and user provenance. No arbitrary scripts. No Cubism/Inochi runtime, external AI voice or sample assets. V1.4 branch retained. Physical device testing, commercial rights review, original artwork, audio and signing remain pending.

# SBR Avatar Studio — V1.4 Core Foundation

Separate Android application ID: com.sbr.avatar.foundation. Personal V1.3 remains unchanged.

## Included
- Three primary tabs: Studio, model library, settings. Overlay and recording are modes inside Studio.
- Original SVG prototype and authorized user SVG/PNGT import with declaration and saved SHA-256. No third-party sample characters included.
- Shared lip gain 50–400%, neutral mouth calibration, inner-lip gap + jawOpen, faster mouth response, adjustable 15/22/30 FPS target during recording. Pure mapping and rig unit tests.
- Existing GPU composition, aspect-aware output, scene editor, thermals and MP4 export without audio.
- Build records dependency inventory, model hashes and component/license notes. APK audit rejects old runtime packs and AI voice dependencies.

## Pending before a commercial release
- Review exact MediaPipe task model and all transitive binary licenses/NOTICE files; code-level Apache 2.0 alone does not establish every model's rights.
- Original SVG is a prototype: document authorship and review final artwork. Self-declared import rights are not legal verification.
- Add audited Inochi2D runtime and original rig in next phase. No Live2D or Inochi runtime in this build.
- Add original or expressly licensed voice data and compatible local inference engine; no RVC or external MicMask shortcut in this build.
- Device tests, audio integration, Discord compatibility, owner-held production signing. No claim of commercial-ready certification.
