# Avatar Android to new Hub — RC12 integration handoff
## Design
ChatGPT is the planner and image generator; Android is the local tool executor and model store. Local AI is manual offline only. FCM is a wake hint, not command or image transport. No OpenAI API in app. New Hub must use a new fixed trusted origin only after it exists; current APK source still targets the old origin. Keep NovelVault isolated and old Hub/data intact until migration is verified.
## Transport
Refer to hub-connect.md, avatar-queue-contract.md, avatar-fcm-contract.md, avatar-creator-contract.md (latest amendments supersede earlier ones). Health must advertise exact queue, FCM and creator protocols. Encrypted one-time bootstrap, both authenticated headers, installation-bound scope, HTTPS fixed origin, no redirects. User starts Connect and saves read/creator/publish grants locally. No automatic wake after stopped/force-stopped; normal FCM delivery not guaranteed. Preview requires visible Connect screen.
## Operations (21 top-level, plus patch operations)
Read scope: project.list, project.revisions, model.list, model.inspect.
Creator scope: asset.append, asset.status, asset.release, draft.create, draft.create_image, draft.create_asset, draft.get, draft.layer, draft.texture, draft.graph, draft.patch, draft.restore, draft.export, draft.preview, draft.preview_read, draft.validate, draft.publish (publish requires additional local grant and rights declaration). Total 21 top-level operations.
Patch: layer.set, layer.polygon, layer.add_asset, layer.brush, layer.replace_asset, layer.composite_asset, layer.copy, layer.move, layer.remove, layer.organization, parameter.set/remove, deformer.set/remove, mesh.indexed/refine, keyform.vertices/affine/clear. Explicit ChatGPT-authored parameters only; layer.inpaint rejected.
## Server obligations
- Strict owner/installation auth, revocable credentials, scope enforcement; server-side FCM HTTP v1 credentials only, never client/private key exposure.
- Persist immutable globally unique request_id, exact args and expiry (<=600s). Lease id, retries, idempotent completion, reject mismatched IDs/scopes/results; never create a new write ID on a lost reply. Device replay cache is only in-session and bounded.
- Assemble verified PNG/JSON chunks (24k raw result, <=4500 raw upload request); avoid forwarding every binary chunk as a separate model prompt; return actual image content to MCP when supported. Keep temporary payloads short-lived, isolated, user-controlled, no model library on server. Release staged copies after embedding. Upload is currently many sequential queue commands; optimize with a bounded authenticated binary transfer only after end-to-end profiling and explicit protocol negotiation.
- Validate revision and SHA-256 before publish; never claim ownership on behalf of user. Return actual device result or pending/error, not fabricated success.
## Gate before release
CI JVM + browser + Android lint must pass on same commit. Test physical Android pairing, FCM delivery/rotation/revocation, foreground service limits, no idle HTTP, PNG transfer and recovery, preview capture and cancellation, 24/128/320 layer models, publication duplicate and stale revision, resource usage and Studio coexistence. No real device/Hub test or APK in this commit. No claim all tools are deployed; new MCP server and new Hub still need implementation.

V4.1.0 adds keyform.translate to patch ops; see avatar-creator-contract.md. No protocol version change or new model fields. Retain backward compatibility; Hub has not been deployed.

## V4.1.0-r2 additions
Creator scope: draft.mesh_inspect; patch mesh.uv. Retains V4.1.0 keyform.translate; no duplicate selection engine.

## V4.1.0-r3
Patch additions: keyform.lasso_translate, mesh.insert, mesh.remove_interior. Bounded authoring operations; same renderer format.

## V4.1.0-r4
Creator scope draft.pose_inspect (bounded additive keyform sampling, explicit tracking poses or automatic effective channel grid). Does not substitute for actual renderer preview.

## V4.1.1
Existing deformer.set and draft.graph accept V14 extended Warp `size` (3/5/7/9), exact row-major offsets. Negotiate capability before sending dense cages to older app versions. Legacy 3×3 preserved. Hub preflight validates graph. No deployed Hub change.

## V4.1.2
Mesh V15, keyform.pair_set/clear; same transport. Negotiate V15 support before sending. Older app rejects V15. First bounded residual surface, not arbitrary full multidimensional keyframe grid.

## V4.1.3
Patch keyform.mirror and keyform.pair_mirror. Explicit source/target mapping, strict reflected UV coverage, explicit replace. No persistent pairing or automatic semantic inference.

## Image-to-Avatar integration module
See [image-to-avatar-pipeline.md](image-to-avatar-pipeline.md). Source-only Node orchestrator uses the existing Android commands, not legacy web project MCP tools. Actual private Hub transport, file resolver, MCP image response and device test remain required.


## Full26 preview failure isolation (2026-12-26)

Site65 report and owner local diagnostics: successful mouth_open -14 contains IKI_RENDERER and IKI_IMPORT; smile -15/-16 fails QUEUE_EXECUTE in 10/6 ms without either stage. This points to a pre-render failure, not proof of a malformed mouth rig. Preserve 26/26 source, exact model and seven verified captures; do not retry, regenerate or delete in this source-only batch. Add fixed phase spans for identity, capability, split archive open/budget, capture, readback, post-capture identity and cache. Existing renderer exposes a fixed local status for unknown parameter, range, invalid pose/view, not ready, empty, PNG or render; no raw exception, parameter names, paths or private data leave the bridge. Add exact local diagnostic categories and remote diagnostics allowlist. Preserve current numeric preview bridge and existing Hub receipt error contract (local_command_failed); Site must opt into detailed terminal codes separately, not assume these are already negotiated. No relaxed permission, hash, memory or archive limits. Browser smoke checks isolated smile and rejects unsupported input; JVM verifies category sanitization. Fixture is not Full26; installed RC18 lacks this patch. The precise Full26 error still requires a new build and one controlled request with diagnostics after owner approval. No device commands, APK, Site or Plugin changes.


## Direct ACK and local terminal notification (source follow-up)

Keep current Direct wire protocol and journal. After an actual ACK attempt times out at transport level, at most one authenticated status read on the same session may prove that exact ACK was committed (completed, exact binding, current permission and expiry). No repeat ACK, PUT/GET body, session extension or replacement command in this helper. Any non-completed state, invalid binding, timeout, revocation, or expired lease preserves failure/uncertainty; existing explicit recovery still applies. The normal ACK path adds zero requests. Durable verification precedes ACK in the existing dispatcher, and journal acknowledgement follows validated completion. If the existing network worker remains busy, readback can fail safely. Queue response authorization rechecked after HTTP status and body read. For a terminal local preview failure, timeout or interrupt, only the unchanged remote waiting_native preview snapshot is shown as last observed instead of an active native command; a new remote revision takes precedence. Does not change Hub state or assert job cancellation. Exact failure categories remain local diagnostics until a compatible Site receipt contract is negotiated. Tests cover ACK call counts, mismatch, expiry, revocation and stale notification. Full26 remains untouched; Site65 hosted interoperation and physical device ACK recovery not tested. No APK or deployment.


## Native batch Preview v1 — thin-gateway candidate

Source only; not enabled on Site65/installed RC18. New read-only operation iki.preview_batch uses existing Creator permission, Iki agent negotiation, model identity, one private renderer/import and exact pre/post rights+SHA checks. Health must offer avatar_iki_preview_batch_protocol=sbr-iki-preview-batch/1; Site must verify compatible installed native evidence and actual native_registry.preview_batch_protocol before queueing. The old single-preview operation remains unchanged. Exact args: {model_id,sha256,poses:[{name,pose}],view?}; 1–12 unique ASCII names <=64; same pose and optional shared review-view validators and existing request/TTL limits. No new engine, cache, storage, polling, grant or model mutation. Result body: {preview_batch_protocol,model_id,model_sha256,poses:[{name,status:"captured",preview:{project_id,revision,sha256,mime_type,width,height,total_bytes}}|{name,status:"error",error}|{name,status:"not_run"}],captured,total,complete,physics_simulated:false,active_model_changed:false,view?,review_view_protocol?}. Envelope ok means report delivered, not every pose passed. Only known pose validation failures permit continuing; renderer/PNG/cache/other failure stops remaining rows, cancellation/revocation aborts. Captured means actual PNG cached, not visually accepted nor delivered to Site. Existing byte budget and 300s idle retention remain; if expired before report, mark missing. Download using existing iki.preview_read after validating exact batch receipt row and original pose+model binding; Site must add that receipt-source compatibility before enabling; no implicit Direct PUT negotiation. Do not resend already delivered images, retry deterministic failures, or regenerate same batch after uncertain receipt without reconciliation. Current read-only queue has no durable batch receipt replay across restart; this is a remaining integration gap. Browser tests sequential actual PNGs and unchanged neutral/revision; JVM checks parser, partial result, cancellation and existing cache. Full26 retains seven verified frames; after signed build and Site contract acceptance request only five remaining poses, no automatic command. For 12 eligible poses the design uses one renderer/import instead of twelve; transfers still per image, savings not measured. No Site/Plugin/APK deployment.
