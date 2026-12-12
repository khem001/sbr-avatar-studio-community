# Iki remote creator integration — staged, not live

Local proof: the original editor's own runCommand, shared undo/redo and existing checked keyform/physics commands now have a bounded local-only command adapter. Session and revision prevent stale editor writes; no network endpoint, remote permission, durable receipt or installed APK capability is claimed.

Required next: authenticated Hub queue -> single native editor owner -> bounded adapter -> durable exact project/revision/hash receipt. Save editable .iki project with original aligned PNGs/PSD, source manifest, atlas metadata and immutable revisions. Reopen a saved project and apply changes without rerigging unchanged parts; verify asset replacement preserves unrelated texture references, keyforms and physics. Never overwrite published library version or activate it automatically. One Click and chat-guided edits must use the same editor. Preview at exact revision and inspect actual rendered PNGs, including pose and physics. Do not advertise unsupported operations.

Still missing: persistent reopen/edit and asset replacement, full part/mesh/rig/parameter APIs, image segmentation and reconstruction, native authenticated dispatcher, Hub Site validation/capability negotiation, publication and real device tests. Existing legacy Hub commands and FCM remain untouched. No new services or secrets.

## Local immutable library reopen

Saved .iki copies can now be opened from the selected model's library actions through the isolated native file route. Native verifies the saved rights SHA-256 before serving; the actual pinned editor validates, adopts and renders the same serialized model. A subsequent local save records parent ID and SHA only when the exported editor document has that lineage. Importing a different document does not claim that parent. Existing copies are not overwritten. This is local model lineage, not a remote project journal or durable asset-source archive. Original source PNG retention, safe texture replacement, partial re-rig and authenticated remote dispatch still require implementation.

## Exact-footprint texture edit (local proof only)

The local async command replaces a known SBR atlas source crop only with exact shared owners, unchanged dimensions and alpha footprint, no overlapping regions, and in-rect UVs. It commits through the editor undo stack. No geometry or bindings change. Arbitrary shape changes, source PNG archives, partial re-rig and native/Hub dispatch remain unimplemented. Tests compare the texture and full rig before/after, reject unsafe inputs, and undo the edit. No remote capability advertised.

## Source asset retention and staging (local)

The existing installation-scoped inbox can assemble a bounded aligned PNG bundle with exact hashes, names and dimensions. It is not registered as a remote operation yet. Native PSD/aligned handoff keeps up to four consumed bundles per editor session, associating a source token only with a successful import; saving retains that original converted bundle in a deduplicated private archive with its SHA in model revision metadata. Reopening a saved copy and saving a derived version carries its source reference forward. Source archives are capped at 256 MiB and are not automatically purged; direct browser PNG selection, original PSD bytes, source archive export/restore, and full remote lifecycle are still missing. Existing legacy operations remain unchanged.

## Native queue candidate

Added creator-scope-only `iki.list`, `iki.inspect` (exact saved SHA, paginated metadata, no pixels) and `iki.prepare_layers` (verified installation inbox -> private content-addressed source archive, no rig creation). Preparation is tracked by the existing mutation ledger. No new FCM, polling, endpoint, permission or active model change. The actual live Hub/Plugin allowlist and protocol negotiation have not been updated; no end-to-end remote capability is claimed. Editing/rig generation via an isolated service-owned Iki WebView, visual preview, revision save, and device validation remain required. Fixed Iki-specific model and source SHA limits (32/44 MiB); legacy mesh limit unchanged.

## Adaptive input / multiple atlas pages (candidate)

Native high-memory profile requires 8 GiB physical RAM, 3 GiB currently available, heap class >=256 MiB, no low-memory signal and thermal status below moderate at launch. PNG import allows 4096 side / 96M cumulative input pixels in this profile, otherwise 2048 / 32M. The pinned measurement loop decodes one file at a time. New-rig atlas creation tries the original packer, splitting into multiple pages only when one cannot fit; each page uses upstream UV assignment, with 8 pages / 32M total texels / 32 MiB serialized model still enforced. Source archive cap increases to 2 GiB with the same free-disk reserve, no silent eviction. PSD/Connect ingress, semantic roles, model-size caps and live runtime preview resolution are not expanded here. 4096 artwork or extra pages may still be rejected by crop, texture or serialized-size budgets. Real device high-resolution QA required.

## Adaptive native PSD input

The existing restricted PSD decoder now has an explicitly selected high-resource profile: 4096 canvas side, 48 MiB PSD input, up to 64 raster records grouped into at most 32 supported semantic roles, 96M cumulative input pixels and 8M pixels per individual crop. Default and legacy limits remain unchanged. Native checks RAM/thermal state again before conversion and between layer operations. The 44 MiB aligned JSON bundle and 32 MiB model limits remain in place. Runtime model rights hash now uses the existing Iki-specific 32 MiB hash limit rather than the legacy 4 MiB mesh hash. No change to the deployed Direct Transfer protocol.

## Connect-owned editor candidate

Native `iki.create` takes a verified prepared source SHA and `iki.edit` takes an exact saved model ID/SHA plus 1–16 typed local adapter edits. Both are gated on `avatar_iki_protocol=sbr-iki-editor/1` from authenticated Hub health and the existing creator + publish grants. The serial Connect worker owns a private own-content virtual display and a bundled Iki WebView; no activity launch, arbitrary remote JavaScript, microphone or screen capture. It waits for a new validated rendered revision, applies existing local commands sequentially, exports chunks to a temporary file and stores a new immutable library copy with lineage without changing active model. Mutation replay ledger remains authoritative. This is native candidate code, not live server support. Real Android renderer, cancellation/revocation, receipts, source ownership, image preview export, texture replacement and partial re-rig still need end-to-end verification. No new network polling.

## Actual pose preview in native app candidate

The existing Iki canvas provides a synchronous render-and-copy preview, bounded to 1024 pixels on the longest side and 2 MiB PNG. Parameters are checked against the actual model range and restored after capture. New Android queue candidate `iki.preview` / `iki.preview_read` reuse the bounded preview cache with a separate namespace tied to model ID and SHA. No screen capture or arbitrary script. This is static pose preview, not physics simulation or video. Shared reviewed edit wrapper is reused by UI and command adapter. No Hub or plugin changes in this batch; Android device validation is pending.

## SBR Creator source ownership (SBR Mesh V3 direction)

The modified editor application files are now checked in as editable source under `tools/iki-upstream/editor-source/` rather than rewritten by string patches. Core packages remain the exact pinned Iki MIT dependencies; no core fork, duplicate renderer or rewritten rig engine. The upstream license is retained beside the derived files and packaged with the application. The build copies the explicit source list into the clean pinned checkout. Existing `.iki`, `.sbrmesh` and `.sbrv2` formats and internal names remain unchanged; SBR Mesh V3 is the product direction, not a new serialization format yet. No Site/plugin changes.

Android displays the SBR Creator / SBR Mesh V3 product names; newly saved compatible files use SBR Avatar.iki. Existing model IDs, engine identifiers, backup format, serialization and protocol remain compatible. No extension migration yet.

## Local SBR Mesh V3 core

Production source for editor, engine and format plus the remaining base editor shell is committed in `tools/sbr-mesh-core`. Android asset build now assembles a disposable workspace from local files, not a GitHub Iki checkout. Vite proof and runtime resolve the same local core; published Iki npm packages are no longer required. The dependency lock and upstream MIT notices are retained. No format or protocol rename, core behavior rewrite, demo binary or Hub/plugin change. Upstream test sources are not included; existing SBR proof and Android CI are the gates. Existing files and engine names remain compatible.

## SBR Mesh V3 local file identity

New native saves use `.sbrmesh3` and the same validated Iki JSON payload, not a new incompatible serialization. The legacy `.iki` remains readable without migration or renaming. Model-library routing, model labels, restore, native command identity and picker accept both; original `.sbrmesh` and `.sbrv2` stay on their previous engines. Workspace backup uses header /4 only when new `.sbrmesh3` files are present, preserving /1–/3 verification for old backups. Restore now uses the correct 32 MiB streaming hash for both Iki-compatible suffixes. Editor browser export remains `.iki` for interchange. Hub and plugin are not updated; remote acceptance of the new suffix is not verified. Source bundle backup is not added here. No model bytes were migrated.

## Single authoring route and single editor source

All builds with SBR Creator enabled use the single new-model creation entry in Creator, and the image workspace hands aligned layers to the same editor. The previous editor overlay directory and separate local command source were removed after moving their exact blobs to the core editor tree. Shared layer tools remain single-sourced. Legacy editing is still accessible from the selected existing model and saved project routes; Foundation without Iki retains its existing workflow. The legacy renderer and archive formats are not deleted: authored warps, blend/mask semantics, physics and old drafts still require compatibility, and no lossless migration has been demonstrated. `.sbrmesh3` remains the sole new native mesh output in this profile; the old `.sbrmesh` suffix cannot safely be reused until format-based routing is implemented. No private Hub or plugin changes.

## Retire isolated Creator prototype

The duplicate proof HTML, main.ts, RigInspector and RigHandles were removed. The optional loopback GPU/PSD and .sbrlayers workflows now enter the one SBR Creator editor and its bounded import transaction; existing headless runtime assertions use the same packaged Android editor and retain motion/hold/render-cap/pause checks. Native offline UI does not expose the loopback server. The real GPU path is not claimed verified; synthetic browser proof only. Old .sbrmesh/.sbrv2 runtime and archived project readers still have live compatibility consumers and are not deleted here. No model or project data deleted.

## Remove stale sample loader and duplicate pixel helper

Removed the missing corpus sample-layer import, store action, UI and build-time stub; the generated sample model used for desktop schema proof is retained. The sequential layer pipeline now uses the single core bitmapRgba helper, which releases the canvas immediately. The Android inspector routes compatible atlas PNG replacement through the existing revision-bound command and undo transaction; unsafe committed-atlas replacement is refused instead of showing a non-working repack control. Shape-changing replacement and lossless legacy migration are not implemented here. No user data, old file readers, Hub or plugin were removed.

## One auto-rig transaction for every host

Desktop named PNG input, optional GPU/PSD layer bundles and Android native imports all use `createBoundedDocument` with shared atlas, pixel and pose gates. Removed the alternate all-bitmaps auto-rig implementation and its now-unused crop/measurement helpers. Browser raster PSD import produces aligned PNGs one at a time after bounded metadata preflight; native PSD uses its existing native decoder. Browser PSD now intentionally shares the conservative 2048px/32MP input budget and 24MiB file cap; unsupported input is rejected, not downscaled. Per-part authoring remains available; committed atlas replacements require compatible texture editing. Added synthetic desktop/native rig equality proof. No real Android or GPU inference proof in this commit. No Hub/plugin changes.

## Bounded local mesh point editing

The shared editor now provides `MoveMeshPoint` and local `mesh.point` for a bounded rest vertex adjustment. It never changes vertex order, indices, UVs, authored keyforms, texture or physics. Incident triangles are checked before mutation; the existing Reviewed transaction validates the model and sampled parameter endpoints plus authored part/ancestor keyform poses and rolls back rejected edits. Undo/redo uses the same editor history. Only a small movement (0.025 normalized units per operation) is allowed. This is topology-preserving geometry adjustment, not arbitrary shape replacement or complete partial re-rig; no remote Hub protocol or Android queue allowlist change. Synthetic browser proof exercises actual geometry and rejection; device proof pending.

## Quality-first input and pose review

On the high-resource native tier, the cumulative sequential input pixel budget is now 256 MP (previously 96 MP), with up to 128 raw PSD records before semantic grouping. No downscale: the same source resolution is retained. The generated rig still has the existing semantic-role count, 32 MiB serialized model and 32 MP resident atlas budgets. Raw PSD, JSON bundle, per-crop and GPU limits remain separate memory safety constraints. Creation now reviews the upstream combined-angle pose sweep plus all authored one-/two-dimensional stops, including warp deformers, in batches of eight with progress and event-loop yields; abnormal folds reject the candidate. This is not every continuous parameter combination, nor a thermal-aware scheduler. Existing incremental edit checks remain separate. Fixed duplicate test variable from prior commit. Actual high-resolution device and GPU proof pending; no Hub/plugin changes.

## Native PSD disk staging and thermal pause

The native PSD converter encodes one role into a size-bounded temporary PNG, then streams Base64 directly into the JSON bundle using a 32 KiB buffer. The temporary PNG is deleted on every exit; the storage reserve is checked before decode. This removes full encoded PNG and Base64 Java heap copies without reducing source quality. Native active PSD conversion now waits at work boundaries on severe thermal status and resumes at light or lower, with cancellation on activity destruction, a 15-minute maximum wait per pause, and hard stop for insufficient memory. The PSD parser itself and WebView rig work are not interruptible by this gate; it is not a process-restart checkpoint. Existing model and bundle ceilings are unchanged; no new network polling or Hub changes. Unit checks cover the resource decision, not device thermal behavior.

## Remove Creator thermal policy

Supersedes the thermal-pause behavior described above. Android handles thermal throttling; local PSD conversion, high-resource admission, private remote editor and legacy texture preview/load no longer use temperature to pause, reject or reduce creation quality. Removed the pause/resume loop and thermal test cases, keeping memory admission, cancellation, disk reserve, streamed PNG encoding and existing remote deadline. Live-stream optional adaptive FPS/tracking and emergency protection are separate runtime features and are unchanged. No Hub deployment or protocol changes. Device verification remains pending.

## Fix remaining legacy preview caller and live preference refresh

Removed the remaining thermal-only renderer/capture guards in LiveRevisionWorkspace and updated its memory admission signature. The active AvatarService monitor refreshes the existing opt-in adaptive FPS/tracking and mesh preferences, resets recovery state only when a value changes, and applies the resulting caps using the existing render update path (normally every two seconds when ready). No new polling task, no change to persisted defaults, no restart of camera/encoder, no changes to MP4 output frame rate, emergency thermal shutdown or Hub. Adaptive mesh still applies only to overlay. Physical live toggle verification pending.

## Delegate live thermal protection to Android

Removed the app-level unconditional critical-temperature stop from AvatarService at the owner's request. Android/device thermal protection is unchanged. The optional FPS/tracking and overlay mesh adaptation, local thermal telemetry, normal stop/finalization, renderer failure and camera watchdog remain intact. If the OS terminates the process, an in-progress recording may not finalize; no guarantee of uninterrupted recording under thermal pressure. No Hub, Creator quality or model format changes.

## Keep accessory/clothing source layers separate

Native PSD and the local See-through PSD converter preserve supplemental clothing, ears, beard and head/eye accessories as `extra_body_*`, `extra_ear_*`, `extra_face_*`, `extra_head_*`. Core role layers still use the original Iki generator. Supplemental art is measured separately, allocated its own grid mesh and atlas crop, and attached to the existing body warp or head matrix; body crops outside the grid use a rigid child with an in-grid pivot. Draw bands put ears behind face, face extras above face, clothing above body and head accessories above existing parts. Duplicate semantic roles reject rather than merge; a neck-only source can remain the legacy body anchor. This is an attached starter mesh, not automatic independent articulation or exact arbitrary PSD stacking. Explicit layer names are supported by the shared PNG parser and browser raster PSD import. Existing layer/model/atlas envelopes are unchanged. Synthetic PSD and browser tests added; real model/device proof pending. No Hub changes.

## Expand local independent source count

Local aligned PNG, native semantic PSD and local Python PSD preparation accept up to 256 source layers. The model part envelope is 320 in Creator, native backup validation and runtime to allow derived Iki parts, and local inspection paginates the expanded range. Remote prepare_layers/asset transport remains 32 pending Hub contract work. Input pixel budgets (32M normal, 256M high), PNG/PSD byte limits, 44 MiB source bundle, 32 MiB embedded model, eight atlas pages and 32M resident texture pixels are unchanged. This is a count increase, not permission to allocate 256 full-size textures. Added actual browser proof with 256 small source layers, texture ownership and high-offset inspection. Real device capacity and larger external-texture storage still need proof.

## Large model preparation: bounded streaming reads and shared envelope

Native save/restore validation now uses Android's strict JsonReader, bounded UTF-8 input and a depth-limited traversal rather than readAllBytes + whole JSONTokener object graph. It still materializes one embedded texture string at a time; full schema/visual checks remain in Iki. Creator and runtime share JS model byte/part/parameter/texture budgets and PNG-header validation. Runtime and native editor read UTF-8 incrementally with byte cap before accumulation; string validation counts UTF-8 bytes without allocating a second full byte array. Added Node tests for Unicode, streaming split/overflow, and envelope boundaries. Native model JSON remains embedded and capped at 32 MiB; external texture storage and 256 MiB support remain future work. No new dependency, Hub or thermal change. Device RAM measurements not yet available.

## Split texture runtime groundwork

The pinned Iki engine now decodes/uploads one texture at a time and closes each bitmap before decoding the next. Atomic model adoption and generation cancellation remain; superseded uploads are deleted. An explicit content-addressed `sbr-texture:<sha256>` parser/Blob resolver is opt-in only; ordinary Iki parsing still rejects external textures. Runtime recognizes a bounded `sbr-texture-model/1` descriptor, resolves only same-origin local-texture paths, verifies bytes, dimensions and SHA-256 before decode, and preserves the 32M GPU pixel/8-page limits. Browser proof supplies two PNG pages and checks max one decoded bitmap outstanding plus corruption refusal. Native disk archive/serving, editor save/open, backup and 256 MiB real-device support are not yet enabled. Embedded legacy models remain unchanged. This is a runtime transport groundwork, not a new production file extension.

## Split archive storage primitive

Added a JVM-testable Android-side ZIP container primitive for `model.json` plus `textures/<sha256>.png`. Writes and verifies one PNG at a time with bounded 64 KiB buffers, chunk CRC, exact length, SHA-256, dimensions, ZIP CRC, entry allowlist and no-overwrite atomic publication. Archive envelope 256 MiB including descriptor, descriptor 32 MiB, page 68 MiB, max eight pages and total 32M pixels. This is intentionally not registered as a production model file yet: the descriptor supplied to this primitive must be validated against the ordered references by a future native schema/host adapter. The test fixture is an archive transport fixture only, not a valid rig. Editor open/save, runtime interception, library metadata and backup integration remain pending. No old model removal or format migration yet.

## Native split descriptor/session reader

Added native strict descriptor validation for the runtime's ordered content-addressed texture references, shared native geometry envelope checks, and a ZIP session that verifies CRC/SHA and streams only declared PNG entries from the same open archive handle. Added an explicit staged `IkiRuntimeRenderer.loadSplit` path with rights hash verification, session-scoped routes and closure. The regular library still calls its embedded-model `load`; no format is published or migrated until Editor save/open and backup routing are ready. Native descriptor and WebView session paths compile in Android CI but are not yet exercised on a physical device. Archive limit remains 256 MiB; 32M resident GPU pixels and eight pages unchanged.

## Creator split export snapshot

The Android Editor bridge can now prepare a revision-bound split descriptor and PNG blobs directly from the validated Iki document, without serializing a full embedded JSON. The original PNG bytes, dimensions and SHA-256 are retained; no re-encoding or resizing. One bounded 24 KiB chunk can be requested and read at a time via an async status/result protocol suitable for evaluateJavascript. Legacy saves and local edits are blocked during the staged snapshot, stale revisions and cancellation invalidate it. Browser proof compares actual exported geometry and PNG bytes against the legacy export and verifies cancellation/token checks. Android has not yet been switched to the split save protocol; archive writer integration, editor reopen and backup remain pending. Current Editor still holds embedded source textures, so this does not establish 256 MiB authoring support.

## Native split export receiver and portable file export

Added worker-side `IkiSplitExport` to receive the actual Creator snapshot through bounded WebView callbacks, verify token/index/offset/length, stage each original PNG on disk, compare the native descriptor to the announced pages, assemble the ZIP and reopen it through `IkiSplitModel`. Active requests have cancellation and response deadlines; staging is cleaned up and failed archives are not retained. The existing save dialog offers a distinct portable ZIP export (not an installed library model) via Android's document picker; the normal library save is unchanged until split editing and backup are complete. User rights confirmation remains required; the portable archive does not yet carry library rights/source metadata. Increased Android local multi-file picker from 32 to 256 to match the already-tested editor count. No Hub changes. Native WebView-to-disk export still needs device QA; cancellation or a provider write failure can leave an incomplete user-selected destination, explicitly reported.
