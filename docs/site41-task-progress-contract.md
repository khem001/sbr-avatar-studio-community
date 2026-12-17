# Android Task & Transfer Progress — Site41 candidate

Existing JobScheduler, authenticated poll and FCM queue.changed only. No new service, recurring request or execution rights. RC7 remains compatible; native progress works without new Site capability. All UI progress is informational, not authorization or completion evidence.

Android observes actual native command stages, bytes read into the GET buffer / written to the PUT HTTP stream (not verified receipt), Inbox offset after successful append, and legacy patch step counts before commit. Unknown work is indeterminate. The same bounded latest-state projection feeds Connect, existing Live Monitor and one silent private Android notification. Native receipt completion is explicitly per-command, not whole-job completion. Notification permission/settings are independent of Connect rights. Process restart clears old notification; next authenticated wake can restore Site state.

## Optional authenticated Site41 projection

Health advertises avatar_task_progress_protocol = sbr-avatar-task-progress/1 **only** for capable verified installations. Include numeric permission_epoch and module_epoch. On existing authenticated avatar poll response, include task_progress object (one current/recent authorized Job per installation/scope), even for empty queue; omit until negotiated. No new request fields or endpoint. Send existing FCM queue.changed hint on coalesced meaningful Job stage/terminal transitions, including server-only stages; do not send per-byte or periodic idle FCM. FCM carries no state or credentials.

14 required fields and two optional fields:
- protocol: sbr-avatar-task-progress/1
- installation_id, scope: same validated outer poll binding
- permission_epoch, module_epoch: match current authenticated health
- job_id: ASCII [A-Za-z0-9_-]{1,80}
- revision: monotonic nonnegative projection revision derived from durable events; do not mutate the Job CAS solely for UI updates; never mutate terminal state of same Job
- updated_at: unix seconds, no future >60s, max age 600s
- stage: initial_capacity | preflight | transfer | prepare_layers | source_verify | create | rig | motion | preview | complete | waiting | cancelled
- state: queued | processing | transferring | waiting_native | waiting_user | blocked | completed | cancelled | failed
- completed_layers, total_layers: 0..32; count validated Inbox ACK only
- transferred_bytes, total_bytes: 0..268435456; done <= total; count validated transfer bytes (do not count reused bytes as network upload); unknown totals both 0.
- Optional file_name: safe basename up to 100 letters/digits/spaces/dot/underscore/hyphen, no path or "..". Use only the actual current manifest filename.
- Optional blocked_reason: network | capacity | permission | receipt | offline | waiting_user | unknown.
- task_progress:null on a correctly bound authenticated poll explicitly clears the previous projection when no current/recent job remains; omit if not negotiated.

Map internal phases to the explicit vocabulary, including source verification, rig review and terminal. No URLs, paths, payloads or arbitrary free text from server in notification. Only the validated optional basename is shown. Native operation and whole-job progress are distinguished. Client rejects invalid/mismatched/expired/older snapshots; a terminal snapshot must be sent, not silently omitted. Expiry bounds stale views and Android notification timeout; a new active snapshot requires actual event, no synthetic timers. Site may coalesce updates but must preserve current job state and terminal receipt. Progress after background/restart depends on Android delivering existing wake and permission.

Existing Site agent_cancel remains authoritative. Notification opens Connect / existing Hub UI for management; no new native cancellation endpoint or cancellation claim. Do not turn off Connect to cancel one Job. Future direct cancel from Android needs a scoped, authenticated contract with job_id/revision and idempotent receipt, not a local kill switch.

Physical QA: API 33+ notification permission, disabled notifications, notification tap, foreground/background, GET/PUT, Inbox reuse, indeterminate processing, local failure/ACK lost, job completion/cancel, disconnect, process restart, stale/invalid snapshots, RC7 and Site40 compatibility. Verify no extra idle network, no payload in notifications and no impact on execution. No live device proof claimed.
