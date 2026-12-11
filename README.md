# SBR Avatar Studio — Open Source Alpha

Android VTuber and avatar creation studio, built around local rendering, rigging, tracking and streaming. Community is the canonical source for shared development.

**V4.8.0-rc.2 source release candidate — not a production release.** This is a clean Community source snapshot. Android/device validation is separate. Community is source-only; we do not distribute APKs.

## Current scope
- Android-first image-to-avatar integration module: verified asset staging, explicit layer placement, dry-run/commit, quality inspection and real PNG readback. [Integration contract and deployment gaps](docs/image-to-avatar-pipeline.md).
- RC.2: explicit real Mesh expression gallery with shared pose presets, one capture renderer at a time, main preview suspended, and selected-layer navigation to Model Editor. See [RC.2 notes](docs/rc-v480-expression-gallery.md).
- RC.1: release-candidate hardening of editor access during Connect, expression selection, library state restoration, visual capture cancellation and replay SAF copy. See [release checklist](docs/rc-v480-qa.md).
- Beta.6: native Studio inspector with actual Mesh layer details and thumbnails, live display zoom/frame/position controls, recent stored revision images, project-targeted Replay and actual PNGTuber source expression images. See [Studio inspector notes](docs/ui-refresh-v480-beta6.md).
- Beta.5: reference-aligned light Library and Studio, dark Live Creator; expanded real navigation, library tabs and overview/recent projects, working editor-mode shortcuts, neutral/blink/jaw/smile/turn test inputs, dark searchable grouped layer monitor. See [reference UI scope](docs/ui-refresh-v480-beta5.md).
- Beta.4: optional foreground Live Creator visual history (24 actual revision snapshots per rig project), separate from three editable revisions; Replay combines saved visual frames and retained archives, up to 24 seconds of snapshot-based MP4. See [visual history](docs/ui-refresh-v480-beta4.md).
- Beta.3: user-triggered actual neutral full-model Mesh thumbnail capture using one local renderer, bounded content-keyed cache, cancellation and stale model check; revision thumbnail disposal. See [thumbnail QA](docs/ui-refresh-v480-beta3.md).
- Beta.2: fixes retired-code guard collision, direct local project revision navigation, catalog filter preservation and resize, single mesh parse for thumbnails, compact Live Creator scrolling and stale revision rejection. See [Beta.2 QA notes](docs/ui-refresh-v480-beta2.md).
- Beta workspace: actual local model library search, format filters, favorites, grid/list, source PNG thumbnails, local draft summaries, Studio shortcuts and device RAM/storage snapshot, compact Live Creator panel switch. See [beta UI scope](docs/ui-refresh-v480-beta1.md).
- Consolidated cleanup: shared renderer host and embedded HTML assembly, editor layout extraction, responsive Live Creator shell, bounded tracking-model downloader and historical README archive. See [cleanup report](docs/code-cleanup-v480-final.md).
- Cleanup: retired optional local image inference and download/model-center runtime, preserving v1 project metadata, imported PNG masks, manual editing, voice and tracking. Renamed the existing renderer resource guard without relaxing restrictions. See [cleanup](docs/code-cleanup-v480-alpha7.md).
- Replay stage 1: local retained Draft revisions, real neutral renderer snapshots, sequential playback and optional silent H.264 MP4 export. Editable archives retain three revisions; optional visual history extends replay, not continuous recording. See [replay scope](docs/live-creator-v480-alpha6.md).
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
The redundant Test Bot A/B geometric SVG fixtures are retired. Original SVG variants and the SBR Mesh rig test remain as functional offline fallbacks and diagnostics; user models and legacy import formats remain unchanged.

## Historical development
See [archived development milestones](docs/historical-development-notes.md). These are historical records, not current release claims.
