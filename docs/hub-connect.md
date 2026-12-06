# Avatar Hub integration — 2.1 beta 1
Based on HUB-ANDROID-INTEGRATION-CONTRACT.md (Contract 1, Site v1, source 50a39315). Fixed HTTPS origin supplied at build time via sbrHubOrigin (disabled if absent in V4.2), app avatar, protocol sbr-hub/1. No arbitrary network host; HTTPS redirects disabled; WebView offline restrictions unchanged. User opens Creator > Connect Hub. No background queue, no upload or Local AI commands.
## Setup bridge to verify with Site owner
The contract specifies POST /api/connect/bootstrap {app_id, public_key, challenge, wrap_hash}, RSA-OAEP and AES-GCM binding origin/challenge/app. It does not specify exact outer JSON fields, public key encoding, owner UI or callback. This build uses the existing NovelVault relay convention: base64url unpadded SPKI public key, SHA-256, wrapped_key, iv, ciphertext (AES-GCM tag appended), optional origin/challenge/app_id/wrap_hash. The file-based owner UI bridge must be implemented or verified against live source before claiming pairing interoperability. No plaintext service token export or copy. Browser owner should use same-origin authenticated POST with the exported public request JSON, then download the encrypted envelope JSON (or base64url encoded JSON) only. Do not log decrypted config. Do not publish a new Site or plugin.
The app generates temporary RSA-2048 keys in memory with SHA-256/MGF1-SHA256, 32 random challenge bytes, 10-minute local expiry. Decrypted JSON must contain origin, app_id, challenge, pairing_code, service_token, expires (Unix seconds), protocol. Pair endpoint sends app_id, code, name; reply must include app_id, installation_id, installation_token, expires_at (Unix seconds). Validate actual response field types and token lengths on Site before rollout. Android Keystore AES-GCM stores the two credentials encrypted. Only an explicit health action calls /api/connect/health with both independent headers; HTTP success alone isn't marked active unless response explicitly says active. Owner must confirm/revoke from Device Manager. Local forgetting doesn't revoke server-side. No retry of a consumed bootstrap. If process dies, generate a new request.
## Models
Open Creator Studio in external authenticated browser, Export .sbrmesh at selected revision, then use Creator > Import downloaded model. Existing MeshPack validation, bounded reader, local rights declaration, new file on import. No direct service-token project read API is assumed. No automatic sync or modification of existing models. No queue operation beyond future verified connection_check contract; no invented model download/AI operations.
## Verification
JVM crypto fixture checks RSA/AES round trip, wrong app/key, tamper, expiry, bounded base64url. CI runs previous tests and builds. Requires actual Site envelope and owner UI verification, Android Keystore/HTTPS/pair/confirm/health on physical device, and .sbrmesh import test. No automatic claim of connected state. Private debug build only.

## V3.8 stage 1 — reviewed local import
The Hub Creator and Android retain separate model versioning. Android now reviews a validated snapshot of any chosen .sbrmesh before importing. The confirmation shows format version, geometry, mask/parameter counts, texture and file budget, and SHA-256 of the normalized validated payload. The exact snapshot is saved via existing MeshPack revalidation and rights declaration, with a new filename. No source project is edited, no credential/network assumptions are introduced, and no automatic sync is enabled. Live Hub Cyber Witch revision 5 was inspected read-only: Mesh V2, 13 layers. This confirms metadata/geometry access only, not a physical Android import or V14 Hub support. Next step requires Hub source/API contract update for high layer-count authoring.

## V4.0 RC3 — local-first read-only command foundation
Android has a real local command executor and explicit JSON file request/result workflow. No new HTTPS routes, automatic upload, queue polling, remote write or background service. See docs/avatar-local-command-contract.md. The existing Hub workspace and plugin remain unchanged; do not misrepresent Hub project data as local device data.

## V4.0 RC4 — persistent scoped authorization
Replaces the RC3 manual request/result UI with saved read scope and explicit start/stop foreground queue session. See docs/avatar-queue-contract.md. No production Site change or confirmed interoperability.

## V4.0 RC5 — FCM wake-first queue
See docs/avatar-fcm-contract.md. Android uses actual Firebase client config and messaging SDK. Default queue idle mode has no polling. Optional 60s fallback. Site capability and token registration API required; not deployed. FCM only wakes an already user-started Connect service. Android 15 foreground dataSync limits still apply.

## V4.0 RC6 — Creator draft scope
Adds separate saved avatar.creator permission, capability negotiation, existing Rig Draft creation, reads, patching and restoration. See docs/avatar-creator-contract.md. No Hub deployment.

## V4.0 RC7 — local image layer extraction
Adds saved image project source access and polygon/feather layer extraction using existing ImageMaskEngine. Creator scope only. See avatar-creator-contract.md. No Hub deployment.

## V4.0 RC8 — incoming asset chunks and local brush/inpaint
See avatar-creator-contract.md. Actual local PNG staging, hard brush erase/restore and installed MI-GAN inference; no live Hub deployment or physical device validation.

## V4.0 RC8.1 — ChatGPT-first Creator
External generated-image replacement/composite; local MI-GAN stays in offline Image Creator only. No remote local inference. See avatar-creator-contract.md.

## V4.0 RC9 — explicit rig automation
Shared editor/Connect keyform and topology functions, sparse vertex/affine edits and graph reading. No Local AI invoked. See avatar-creator-contract.md.

## V4.0 RC10 — actual WebGL preview and pose test
See avatar-creator-contract.md. Foreground Connect page required for pose render. No external AI invocation, no camera/mic.

## V4.0 RC11 — local model publication
Separate saved user publication grant and rights declaration, final revision/hash validation, copy into existing playable library without changing active avatar. See avatar-creator-contract.md.

## V4.0 RC12 — queue and staging hardening
Bounded replay receipts, explicit staging release, storage reserve and pairing cleanup, compile fixes. See avatar-hub-handoff.md. No deployed Hub or device validation.
