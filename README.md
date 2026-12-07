# SBR Avatar Studio — Open Source Alpha

Android VTuber and avatar creation studio, built around local rendering, rigging, tracking and streaming. Community is the canonical source for shared development.

**V4.8.0-alpha.7.2 source alpha — not a production release.** This is a clean Community source snapshot. Android/device validation is separate. Community is source-only; we do not distribute APKs.

## Current scope
- Cleanup: retired optional local image inference and download/model-center runtime, preserving v1 project metadata, imported PNG masks, manual editing, voice and tracking. Renamed the existing renderer resource guard without relaxing restrictions. See [cleanup](docs/code-cleanup-v480-alpha7.md).
- Replay stage 1: local retained Draft revisions, real neutral renderer snapshots, sequential playback and optional silent H.264 MP4 export. Only up to three retained revisions, not continuous recording. See [replay scope](docs/live-creator-v480-alpha6.md).
- Live Creator stage 3: revision-bound plan, structural quality, dry-run and real pose-render receipt tabs. AI interpretation of actual images is still separate. See [review monitor](docs/live-creator-v480-alpha5.md).
- Live Creator stage 2: read-only saved revision canvas and actual PNG layer thumbnails, requested-layer highlighting and three-panel tablet layout. No intermediate operation frames or video capture. See [revision monitor](docs/live-creator-v480-alpha4.md).
- Live Creator Monitor stage 1: dark local queue lifecycle workspace with existing real Pose Preview, bounded in-memory event history and no additional network calls. Retained-revision replay is now a separate local workspace. See [monitor scope](docs/live-creator-v480-alpha3.md).
- Native UI refresh stage 2: persistent canvas and zoom bar in Image Editor, optional wide layer list in Model Editor, Creator columns and Connect sections. Existing callbacks and security remain.
- Native UI refresh stage 1: responsive collapsible navigation rail, shared button styling, larger Studio preview and model library grid.
- Creator workflow: revision-bound plan, dry-run patch, adaptive pixel mesh, exact warp controls and bounded real-render preview suite; device readiness is separate.
- Creator Assist: local Connect contract for whole-draft quality, smart starter rig, shared physics edit and intermediate keys. Private Hub routing is not deployed by Community.
- Physics Lab: sampled analytic spring response, starter presets and validated shared-group coefficient editing without runtime changes.
- Graphical Warp controls on neutral reference art and Keyform Sheet with interpolated intermediate key insertion; existing renderer and numeric tools retained.
- Tablet Editor: responsive canvas/inspector layout, six task tabs and shared selection/parameter controls; existing tools retained.
- Keyform gesture Undo/Redo and named-draft foreground autosave recovery, separate from manual revisions.
- Model Quality Inspector: read-only whole-draft budget, mask, required-layer and sampled authored keyform report, with layer navigation.
- Smart Auto Rig: optional starter roll compensation and shared hair spring groups, based on layer bounds; requires a saved, complete, unrigged draft.
- Adaptive Auto Mesh: alpha-cell geometry with conservative one-pixel margin, preview and existing vertex budget for eligible unrigged layers.
- Advanced ZIP: explicit multi-part aligned PNG import, bounded grid planning and resource review before adopting a draft. Legacy ZIP and PSD unchanged.
- Image & Mask Creator: polygon selection, feather, import aligned grayscale/alpha PNG masks, layer export and versioned local projects.
- Avatar Studio: mesh, rig, physics, rendering, face/body/hand tracking, overlay and recording.
- Voice Studio: experimental local voice conversion; user-supplied compatible models only. No voice weights included.
- ChatGPT-first Creator: optional, independently configured Hub; no owner endpoint or credentials included. Legacy local image inference removed from the app; saved image results remain readable.
- Community is usable offline for manual creation and local engine features; real-device verification remains pending.

## Development
Community application ID: `com.sbr.avatar.community`. Java 17, Gradle 8.9, Android SDK 35. Build locally with `gradle :app:assembleDebug` after installing dependencies. Model assets are obtained during build; review their terms before redistribution. Pushes to main run Community CI (tests and Android lint) automatically; an optional manually requested internal APK build is not uploaded. CI uses the standard Linux runner with a 20-minute timeout and cancels superseded runs. No automatic cloud deployment or external AI service. See [build profiles](docs/open-source-preparation-v42.md), [architecture](docs/open-core-v43.md), [AI migration](docs/ai-migration-v43.md), [contributing](CONTRIBUTING.md) and [security](SECURITY.md).

## License
See [MIT license](LICENSE) and [third-party scope](NOTICE.md). Source rights, model/asset rights and APK distribution are distinct. The license applies to material the owner is entitled to license; no rights to user-supplied or third-party assets are granted. No public APK distribution is planned.

## Test avatars
The two starter assets are newly authored geometric robot fixtures (Test Bot A/B), not the earlier character art. Internal starter IDs and filenames are retained for compatibility. No external images or models are used.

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
