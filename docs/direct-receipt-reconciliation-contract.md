# Direct receipt reconciliation v1 — Android handoff for sign-off

Status: **specification for sign-off, NOT IMPLEMENTED / NOT LIVE**. No runtime source, tests, APK build, grants or deployment are part of this documentation change. Android acceptance and hosted/device validation are pending. Wire document revision 1.0, JSON SHA256 `2dd7112b04b43087728f3a586121da9a1c6bfa7ef965752f64251d41171cd7ab`.

## Existing systems stay authoritative

Keep sbr-avatar-direct-session/1 and its negotiate/status/ACK/GET/PUT shapes unchanged. Use the existing HubDirectControlHttp, HubDirectSession, HubDirectJournal and manual QA entry. Do not add a replacement session, journal, queue, FCM service or permission mechanism.

The new read-only operation addresses exactly one case: an existing PUT was durably stored, but Android retained intent because the PUT response was lost.

`POST /api/connect/avatar/transfers/{transfer_id}/receipt`

Request: the same 15-field evidence as the existing status request. Response: exactly four top-level fields: protocol=`sbr-avatar-direct-receipt/1`, binding=the unchanged 15-field evidence, state=`server_stored|completed`, receipt=the existing six-field persisted upload receipt. The JSON file is normative for closed schemas/types.

Send both existing bearer headers and the original transfer-session header. This is neither a new write command nor a new session. The server must enforce original owner/installation/creator scope, current epochs, current lease and all original expiry limits.

## Read proof, not invented success

The server reads its original stored receipt and revalidates the bound asset's actual PNG bytes/CRC/raw SHA/size. Do not reconstruct a receipt just because an asset with a similar hash exists. The Hub data-URI hash and raw PNG hash are different identities. Return no PNG/base64/session/asset URL. Do not mutate IDs, counters, expiry, grants, assets, ledger state or native ACK.

Android must verify the exact envelope, evidence and six-field receipt, then reuse verifiedUpload on its existing intent entry. If already verified/acknowledged, validate without repeating the state transition. After durable receipt persistence, send the existing server_stored_verified/android-local ACK; only the existing completed response permits acknowledged. Lost ACK is ACK-only recovery. A recovered receipt is genuine authenticated server proof, never a synthetic ACK.

If the local entry/binding is missing/corrupt, or permission/epoch/lease/session/credentials have expired, stop. Phase 1 does not renew/rebind or define after-expiry recovery. Keep the original Request ID and Transfer ID for owner review; never create a replacement write. Prepared/stream/error/cancelled, missing receipt or integrity conflict does not authorize another PUT.

## Hosted transport and release gates

Use an approved fixed bare HTTPS origin. Do not accept arbitrary URLs or ports. Control responses must have exact Content-Length <=4096, JSON UTF-8, identity/no encoding, no Transfer-Encoding/redirect/duplicate relevant headers. Binary PNG keeps existing <=2 MiB/2048 limits, CRC/raw SHA, exact full/range/ETag/If-Range contract.

Sites service-access documentation says dispatch validates and consumes its service header and provides no visitor identity. Current Worker-side assumptions about forwarding must be confirmed. Dual authorization can be enforced at the documented platform boundary plus existing installation authorization, but do not silently remove checks or trust an arbitrary request header. An authenticated small JSON error response is not proof of PNG/Range framing.

No isolated external QA deployment mechanism has been verified in the current Sites tool surface. Internal preview is not an Android endpoint. A same-Site logically scoped QA rollout needs an explicit deployment/isolation decision; it is not an unchanged production deployment or a physically separate database. Do not publish the standalone QA Worker over the normal Site application.

## Dedicated APK isolation

The reviewed personal build uses the normal personal application ID. A QA APK needs a distinct application ID/applicationIdSuffix (for example .directqa) and private QA build configuration so installation cannot replace the normal app or share its private models/credentials. Use existing encrypted pairing for a distinct QA installation; do not migrate/overwrite normal credentials. Keep Branding unchanged. Manual Direct QA does not need FCM enabled or a new Firebase application/project.

No build was triggered here. Do not call a dedicated APK ready until the QA origin, data/authorization boundary and this receipt contract are accepted, the minimal existing components are updated, and the server endpoint/capability are actually deployed to QA.

## Evidence required before release

Actual signed APK + designated QA installation: authenticated negotiate/status/receipt/ACK; PNG GET/PUT/range until2MiB; multiple files sequentially; real lost PUT response with server_stored/local intent; explicit receipt recovery; lost ACK without second body; revoke/expired lease must stop; wrong SHA/CRC; low storage/cancel; process restart; no idle requests. Record safe IDs/stages/bytes and raw response header metadata, never credentials. Local tests or synthetic ACKs do not satisfy these gates.

Approval required: Android and Hub maintainers explicitly accept the wire JSON hash; choose a supported hosted QA isolation/deployment path; then implement only the narrow receipt-read/client integration on existing components. A draft review does not imply runtime acceptance or authorize deployment.
