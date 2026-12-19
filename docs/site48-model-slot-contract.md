# Site48 candidate: isolated durable model slots

Base: RC9 46bdbd2ca2a25994f08f6c12432b0fca7333964a; Site47 817e7e9e630e759cc1842fe9844ed3a9c9c944c2.

RC9 uses sequential SBR Avatar names selected after render. New negotiated remote creates/edits use a deterministic append-only filename, separated from legacy allocator. Existing local imports and legacy checkpoint receipts remain compatible. No new server route, database or scheduler. Existing native serial worker, library synchronization, exact mutation begin, durable candidate before atomic move, rights, revision metadata and readback remain required.

## Negotiation

Health field avatar_iki_model_slot_protocol = sbr-iki-model-slot/1 only for installed APK with verified capability and QA allowlist, alongside sbr-iki-mutation-begin/1. No advertising on RC9 or earlier. The exact native args for iki.create are source_sha256 and model_slot; for iki.edit are model_id, sha256, edits and model_slot. Derive model_slot exactly as:

"SBR Job " + lowercase_hex(SHA256(UTF8("sbr-iki-model-slot/1\n" + installation_id + "\n" + request_id))) + ".sbrmesh3"

No final newline. Test vector: device-qa / qa-iki -> SBR Job e294a2ccb80d725ac40e3ebca1747a9de9649eee229e3f02a95197d3633575c2.sbrmesh3.

The slot is in the native args fingerprint of the existing Begin/Checkpoint V2 protocol. Require matching fingerprint and exact slot in Native result.model_id; never rewrite a previously dispatched or begun envelope. Reject unsupported, missing or mismatched slot before starting any scoped mutation. Reject existing destination file (including dangling symlink) or metadata, never overwrite and never choose a different name. An edit creates a new immutable child slot and retains parent/source; no in-place edit. Legacy checkpoint parser still accepts old envelopes. The app verifies slot binding, permission, parent and source and retains existing commit proof. No new retry authority.

## Site resource policy

Persist exact resource set and namespace at intent admission, enforce it on reservation/lease/begin/completion, and audit existing uncertain commands before narrowing legacy lock. A proven old RC9 unscoped create/edit uses the legacy sequential allocator namespace only, not the reserved SBR Job namespace; if evidence is incomplete, fail closed. Fence all old execution leases and prevent reissuing an old uncertain command; do not infer it completed or failed. Do not remove its original mutation evidence. Old model names and their metadata remain protected. For a new scoped write, lock its exact output slot and protect read dependencies (source hash, parent id/hash, relevant assets); maintain the global capacity/storage reserve, permission/module epoch and owner isolation. Reject conflicts and any unknown/non-slot writer that can write into the reserved namespace. Shared prefs updates use per-model keys and the native library's serialized commit. Do not allow concurrent native writers, backup restore, destructive cleanup or unrelated permission changes during commit. No automatic cleanup or reuse of unresolved slot. Site should maintain a durable deny-replay record for unresolved/abandoned request IDs, even after native receipt TTL.

## Current QA

Job site41-rc8-newwitch-20261218-01 revision 146 observed blocked prior to create dispatch; verify exact queue/Begin evidence again. If never submitted/leased/begun, replace only the not-yet-dispatched planned envelope with slotted args atomically, preserving Job, source proof and images. Otherwise do not mutate original; admit a fresh scoped intent only if proved disjoint and safe, maintaining original uncertain evidence. RC9 cannot execute scoped writes. RC10 candidate requires signed APK and installed identity verification. Do not reopen abandoned jobs or re-upload assets.

Regression: same slot same request, cross-install/request isolation, collision incl metadata-only, no legacy overwrite, wrong slot/unsupported capability, exact fingerprint, old/new checkpoint, lost Begin/ACK, commit-before-receipt interruption, parent/source conflict, revocation, storage budget, duplicate dispatch, cancellation and legacy coexistence. Physical QA must demonstrate actual successful create, rig edit, motion preview and verified image, without replaying old uncertain mutation. Production disabled.
